package cn.classroom.ecofootprint;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import cn.classroom.ecofootprint.kiosk.KioskAccessibilityService;
import cn.classroom.ecofootprint.kiosk.KioskController;
import cn.classroom.ecofootprint.kiosk.KioskPrefs;
import cn.classroom.ecofootprint.update.UpdateResult;
import cn.classroom.ecofootprint.update.UpstreamUpdateManager;
import cn.classroom.ecofootprint.util.CalculatorRepository;
import cn.classroom.ecofootprint.util.SystemBars;

public final class MainActivity extends Activity {
    private static final int PASSWORD_CHANGE_TAPS = 6;
    private static final long STATUS_TAP_WINDOW_MS = 3000L;
    private static final long PASSWORD_CHANGE_WINDOW_MS = 30000L;
    private static final long SELF_CHECK_DELAY_MS = 900L;
    private static final int CHECK_PASS = 0;
    private static final int CHECK_WARN = 1;
    private static final int CHECK_FAIL = 2;

    private TextView guardStatus;
    private TextView commitView;
    private TextView guardTitle;
    private TextView guardDesc;
    private TextView guardAction;
    private View cardCalculator;
    private View cardUpdate;
    private View cardExit;
    private UpstreamUpdateManager updateManager;
    private AlertDialog setupDialog;
    private AlertDialog accessibilityDialog;
    private AlertDialog updateDialog;
    private AlertDialog exitDialog;
    private AlertDialog resultDialog;
    private AlertDialog changePasswordDialog;
    private AlertDialog selfCheckDialog;
    private Handler uiHandler;
    private Runnable pendingSelfCheck;
    private int guardStatusTapCount;
    private long lastGuardStatusTapAt;
    private long passwordChangeArmedAt;
    private boolean updateInProgress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        SystemBars.hide(this);
        setContentView(R.layout.activity_main);

        guardStatus = findViewById(R.id.tv_guard_status);
        commitView = findViewById(R.id.tv_commit);
        guardTitle = findViewById(R.id.tv_guard_title);
        guardDesc = findViewById(R.id.tv_guard_desc);
        guardAction = findViewById(R.id.tv_guard_action);
        cardCalculator = findViewById(R.id.card_calculator);
        cardUpdate = findViewById(R.id.card_update);
        cardExit = findViewById(R.id.card_exit);
        updateManager = new UpstreamUpdateManager(this);
        uiHandler = new Handler(Looper.getMainLooper());

        cardCalculator.setOnClickListener(v -> openCalculator());
        cardUpdate.setOnClickListener(v -> checkForUpdates());
        cardExit.setOnClickListener(v -> handleGuardSwitch());
        cardExit.setOnLongClickListener(v -> onGuardCardLongPressed());
        guardStatus.setOnClickListener(v -> onGuardStatusTapped());
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resetPasswordChangeGesture();
        if (!KioskPrefs.hasPassword(this)) {
            SystemBars.hide(this);
            showSetupDialog();
        } else if (KioskPrefs.isPendingEnable(this)) {
            if (KioskController.isAccessibilityEnabled(this)) {
                KioskPrefs.setAccessibilityBypass(this, false);
                armAndEnterGuard();
            } else {
                SystemBars.show(this);
                refreshStatus();
                showAccessibilityGateDialog();
            }
        } else if (KioskPrefs.shouldGuard(this)) {
            SystemBars.hide(this);
            ensureGuard();
        } else {
            SystemBars.show(this);
            KioskController.notifyGuardChanged(this);
        }
        refreshStatus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (KioskPrefs.shouldGuard(this) || !KioskPrefs.hasPassword(this) || KioskPrefs.isPendingEnable(this)) {
            SystemBars.hide(this);
        } else {
            SystemBars.show(this);
        }
    }

    @Override
    public void onBackPressed() {
        if (!KioskPrefs.hasPassword(this)) {
            showSetupDialog();
        } else if (KioskPrefs.shouldGuard(this)) {
            Toast.makeText(this, "课堂守护中，请输入教师密码关闭守护", Toast.LENGTH_SHORT).show();
        } else if (KioskPrefs.isPendingEnable(this)) {
            showAccessibilityGateDialog();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (uiHandler != null && pendingSelfCheck != null) uiHandler.removeCallbacks(pendingSelfCheck);
        if (updateManager != null) updateManager.shutdown();
        dismissQuietly(setupDialog);
        dismissQuietly(accessibilityDialog);
        dismissQuietly(updateDialog);
        dismissQuietly(exitDialog);
        dismissQuietly(resultDialog);
        dismissQuietly(changePasswordDialog);
        dismissQuietly(selfCheckDialog);
        super.onDestroy();
    }

    private void onGuardStatusTapped() {
        if (!KioskPrefs.hasPassword(this) || KioskPrefs.shouldGuard(this)) {
            resetPasswordChangeGesture();
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastGuardStatusTapAt > STATUS_TAP_WINDOW_MS) {
            guardStatusTapCount = 0;
            passwordChangeArmedAt = 0L;
        }
        lastGuardStatusTapAt = now;
        if (guardStatusTapCount < PASSWORD_CHANGE_TAPS) guardStatusTapCount++;
        if (guardStatusTapCount >= PASSWORD_CHANGE_TAPS) {
            passwordChangeArmedAt = now;
            if (guardStatusTapCount == PASSWORD_CHANGE_TAPS) {
                Toast.makeText(this, "教师密码修改入口已解锁，请长按守护开关", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean onGuardCardLongPressed() {
        long now = SystemClock.uptimeMillis();
        if (KioskPrefs.hasPassword(this) && !KioskPrefs.shouldGuard(this)
                && passwordChangeArmedAt > 0L && now - passwordChangeArmedAt <= PASSWORD_CHANGE_WINDOW_MS) {
            resetPasswordChangeGesture();
            showChangePasswordDialog();
        }
        return true;
    }

    private void resetPasswordChangeGesture() {
        guardStatusTapCount = 0;
        lastGuardStatusTapAt = 0L;
        passwordChangeArmedAt = 0L;
    }

    private void showChangePasswordDialog() {
        if (changePasswordDialog != null && changePasswordDialog.isShowing()) return;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);

        EditText current = passwordField("输入当前教师密码");
        EditText next = passwordField("输入新密码（6–12 位数字）");
        EditText confirm = passwordField("再次输入新密码");
        TextView error = errorLabel();
        container.addView(current, fieldParams(0));
        container.addView(next, fieldParams(10));
        container.addView(confirm, fieldParams(10));
        container.addView(error, fieldParams(10));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("修改教师密码")
                .setMessage("请验证当前教师密码，再设置新的 6–12 位数字密码。修改完成后守护保持关闭，请重新点击“开启守护”。")
                .setView(container)
                .setPositiveButton("保存新密码", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String oldPassword = current.getText().toString();
            if (!KioskPrefs.verifyPassword(this, oldPassword)) {
                error.setText("当前密码不正确");
                return;
            }
            String newPassword = next.getText().toString();
            if (!newPassword.matches("\\d{6,12}")) {
                error.setText("请输入 6–12 位数字新密码");
                return;
            }
            if (newPassword.equals(oldPassword)) {
                error.setText("新密码不能与当前密码相同");
                return;
            }
            if (!newPassword.equals(confirm.getText().toString())) {
                error.setText("两次输入的新密码不一致");
                return;
            }
            KioskPrefs.setPassword(this, newPassword);
            current.setText("");
            next.setText("");
            confirm.setText("");
            dialog.dismiss();
            changePasswordDialog = null;
            resetPasswordChangeGesture();
            refreshStatus();
            Toast.makeText(this, "教师密码已修改，请点击“开启守护”重新开始课堂", Toast.LENGTH_LONG).show();
        }));
        dialog.setOnDismissListener(ignored -> { if (changePasswordDialog == dialog) changePasswordDialog = null; });
        changePasswordDialog = dialog;
        dialog.show();
    }

    private void ensureGuard() {
        if (!KioskPrefs.shouldGuard(this)) {
            KioskController.notifyGuardChanged(this);
            refreshStatus();
            return;
        }
        boolean accessibilityEnabled = KioskController.isAccessibilityEnabled(this);
        if (!accessibilityEnabled && !KioskPrefs.isAccessibilityBypass(this)) {
            KioskController.exitKiosk(this);
            SystemBars.show(this);
            refreshStatus();
            showAccessibilityGateDialog();
            return;
        }
        if (accessibilityEnabled && KioskPrefs.isAccessibilityBypass(this)) {
            KioskPrefs.setAccessibilityBypass(this, false);
        }
        KioskController.enterKiosk(this);
        KioskController.notifyGuardChanged(this);
        refreshStatus();
    }

    private void refreshStatus() {
        if (KioskPrefs.shouldGuard(this)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String commit = CalculatorRepository.getInstalledCommit(this);
        commitView.setText("计算器 commit " + CalculatorRepository.shortCommit(commit));
        boolean guarding = KioskPrefs.shouldGuard(this);
        if (guarding || !KioskPrefs.hasPassword(this)) resetPasswordChangeGesture();
        boolean deviceOwner = KioskController.isDeviceOwner(this);
        boolean accessibility = KioskController.isAccessibilityEnabled(this);
        boolean lockTask = KioskController.isLockTaskActive(this);
        String text;
        int color;
        if (!guarding) {
            text = "● 课堂守护已关闭";
            color = Color.parseColor("#8A651C");
        } else if (deviceOwner && accessibility) {
            text = lockTask ? "● 系统级守护已开启" : "● 系统级守护已就绪";
            color = Color.parseColor("#1F7A55");
        } else if (deviceOwner && KioskPrefs.isAccessibilityBypass(this)) {
            text = lockTask ? "● 系统级守护中（无无障碍）" : "● 系统级守护已就绪（无无障碍）";
            color = Color.parseColor("#8A651C");
        } else if (accessibility) {
            text = "● 无障碍守护中";
            color = Color.parseColor("#8A651C");
        } else if (deviceOwner) {
            text = "● 系统级守护待开启";
            color = Color.parseColor("#8A651C");
        } else {
            text = "● 未设置 Device Owner";
            color = Color.parseColor("#9B3B2E");
        }
        guardTitle.setText("守护开关");
        if (guarding) {
            guardDesc.setText("当前已开启，输入教师密码可关闭。");
            guardAction.setText("关闭守护  →");
            cardExit.setContentDescription("关闭课堂守护，需要教师密码");
        } else {
            guardDesc.setText("当前已关闭，点击即可重新开启课堂守护。");
            guardAction.setText("开启守护  →");
            cardExit.setContentDescription("开启课堂守护");
        }
        guardStatus.setText(text);
        Drawable background = guardStatus.getBackground();
        if (background instanceof GradientDrawable) {
            GradientDrawable shape = (GradientDrawable) background.mutate();
            shape.setColor(color);
            guardStatus.setBackground(shape);
        }
    }

    private void openCalculator() {
        if (updateInProgress) {
            Toast.makeText(this, "正在同步更新，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(this, CalculatorActivity.class));
    }

    private void showSetupDialog() {
        if (setupDialog != null && setupDialog.isShowing()) return;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);

        EditText first = passwordField("输入 6–12 位数字密码");
        EditText second = passwordField("再次输入密码");
        TextView error = errorLabel();
        container.addView(first, fieldParams(0));
        container.addView(second, fieldParams(12));
        container.addView(error, fieldParams(10));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("设置教师密码")
                .setMessage("首次使用请设置教师专用密码。课堂开启后，学生无法退出、切换应用或卸载；只有输入该密码才能关闭守护。保存后请点击首页的“开启守护”开始课堂。")
                .setView(container)
                .setCancelable(false)
                .setPositiveButton("保存密码", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String password = first.getText().toString();
            String confirmation = second.getText().toString();
            if (!password.matches("\\d{6,12}")) {
                error.setText("请输入 6–12 位数字密码");
                return;
            }
            if (!password.equals(confirmation)) {
                error.setText("两次输入的密码不一致");
                return;
            }
            KioskPrefs.setPassword(this, password);
            first.setText("");
            second.setText("");
            dialog.dismiss();
            setupDialog = null;
            SystemBars.show(this);
            refreshStatus();
            Toast.makeText(this, "教师密码已设置，请点击“开启守护”开始课堂", Toast.LENGTH_LONG).show();
        }));
        dialog.setOnDismissListener(ignored -> { if (setupDialog == dialog) setupDialog = null; });
        setupDialog = dialog;
        dialog.show();
    }

    private void showAccessibilityGateDialog() {
        if (accessibilityDialog != null && accessibilityDialog.isShowing()) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("无障碍守护未开启")
                .setMessage("“生态足迹课堂守护”无障碍服务尚未开启。\n\n开启后可在学生切换到其他应用或系统界面时强制返回课堂；选择“忽略”则只使用系统级锁定。\n\n请选择：忽略、重新检测或去开启。")
                .setCancelable(false)
                .setNegativeButton("忽略", null)
                .setNeutralButton("重新检测", null)
                .setPositiveButton("去开启", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
                dialog.dismiss();
                KioskPrefs.setPendingEnable(this, false);
                KioskPrefs.setAccessibilityBypass(this, true);
                armAndEnterGuard();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (KioskController.isAccessibilityEnabled(this)) {
                    dialog.dismiss();
                    KioskPrefs.setPendingEnable(this, false);
                    KioskPrefs.setAccessibilityBypass(this, false);
                    armAndEnterGuard();
                } else {
                    Toast.makeText(this, "仍未检测到无障碍守护服务，请开启后再试", Toast.LENGTH_SHORT).show();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (KioskController.isAccessibilityEnabled(this)) {
                    dialog.dismiss();
                    KioskPrefs.setPendingEnable(this, false);
                    KioskPrefs.setAccessibilityBypass(this, false);
                    armAndEnterGuard();
                    return;
                }
                KioskPrefs.setArmed(this, true);
                KioskController.exitKiosk(this);
                SystemBars.show(this);
                dialog.dismiss();
                Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(this, "无法打开无障碍设置，请用 ADB 启用守护服务", Toast.LENGTH_LONG).show();
                }
            });
        });
        dialog.setOnDismissListener(ignored -> { if (accessibilityDialog == dialog) accessibilityDialog = null; });
        accessibilityDialog = dialog;
        dialog.show();
    }

    private void handleGuardSwitch() {
        if (updateInProgress || updateManager.isRunning()) {
            Toast.makeText(this, "正在同步更新，请稍候再切换守护", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!KioskPrefs.hasPassword(this)) {
            showSetupDialog();
            return;
        }
        if (!KioskPrefs.shouldGuard(this)) {
            beginEnableGuard();
            return;
        }
        showDisableGuardDialog();
    }

    private void beginEnableGuard() {
        KioskPrefs.setTeacherUnlocked(this, false);
        KioskPrefs.setPendingEnable(this, true);
        if (KioskController.isAccessibilityEnabled(this)) {
            KioskPrefs.setPendingEnable(this, false);
            KioskPrefs.setAccessibilityBypass(this, false);
            armAndEnterGuard();
        } else {
            SystemBars.show(this);
            refreshStatus();
            showAccessibilityGateDialog();
        }
    }

    private void armAndEnterGuard() {
        KioskPrefs.setTeacherUnlocked(this, false);
        KioskPrefs.setPendingEnable(this, false);
        KioskPrefs.setArmed(this, true);
        SystemBars.hide(this);
        refreshStatus();
        ensureGuard();
        scheduleGuardSelfCheck();
    }

    private static final class CheckLine {
        final String label;
        final int state;
        final String detail;

        CheckLine(String label, int state, String detail) {
            this.label = label;
            this.state = state;
            this.detail = detail;
        }
    }

    private void scheduleGuardSelfCheck() {
        if (uiHandler == null) uiHandler = new Handler(Looper.getMainLooper());
        if (pendingSelfCheck != null) uiHandler.removeCallbacks(pendingSelfCheck);
        Toast.makeText(this, "正在执行守护自检…", Toast.LENGTH_SHORT).show();
        pendingSelfCheck = () -> {
            pendingSelfCheck = null;
            if (!isFinishing()) runGuardSelfCheck();
        };
        uiHandler.postDelayed(pendingSelfCheck, SELF_CHECK_DELAY_MS);
    }

    private boolean isBootReceiverReady() {
        if (checkSelfPermission(Manifest.permission.RECEIVE_BOOT_COMPLETED) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        ComponentName component = new ComponentName(this, BootReceiver.class);
        try {
            if (!getPackageManager().getReceiverInfo(component, 0).enabled) return false;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        int state = getPackageManager().getComponentEnabledSetting(component);
        return state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                && state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
    }

    private void runGuardSelfCheck() {
        List<CheckLine> checks = new ArrayList<>();
        boolean hasPassword = KioskPrefs.hasPassword(this);
        boolean deviceOwner = KioskController.isDeviceOwner(this);
        boolean accessibility = KioskController.isAccessibilityEnabled(this);
        boolean bypass = KioskPrefs.isAccessibilityBypass(this);
        boolean connected = KioskAccessibilityService.isConnected();
        boolean gestureGuard = KioskAccessibilityService.isGestureGuardActive();
        boolean lockTask = KioskController.isLockTaskActive(this);
        boolean bootReady = isBootReceiverReady();
        boolean internet = checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED;

        checks.add(new CheckLine("教师密码", hasPassword ? CHECK_PASS : CHECK_FAIL,
                hasPassword ? "已设置" : "未设置"));
        checks.add(new CheckLine("Device Owner", deviceOwner ? CHECK_PASS : CHECK_WARN,
                deviceOwner ? "已设置" : "未设置，仅能使用无障碍守护"));
        if (accessibility) {
            checks.add(new CheckLine("无障碍服务", CHECK_PASS, "已启用"));
        } else if (bypass) {
            checks.add(new CheckLine("无障碍服务", CHECK_WARN, "已忽略，仅使用系统级锁定"));
        } else {
            checks.add(new CheckLine("无障碍服务", CHECK_FAIL, "未启用"));
        }
        if (!deviceOwner) {
            checks.add(new CheckLine("Lock Task 系统级锁定", CHECK_WARN, "未设置 Device Owner，无法使用"));
        } else if (lockTask) {
            checks.add(new CheckLine("Lock Task 系统级锁定", CHECK_PASS, "已进入 LOCKED 状态"));
        } else {
            checks.add(new CheckLine("Lock Task 系统级锁定", CHECK_FAIL, "未进入锁定，请检查设备策略"));
        }
        boolean captureBlocked = KioskController.isScreenCaptureDisabled(this)
                || (getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0;
        checks.add(new CheckLine("防截图保护", captureBlocked ? CHECK_PASS : CHECK_WARN,
                captureBlocked ? "已禁止截图与录屏" : "未生效"));
        if (accessibility && !bypass) {
            checks.add(new CheckLine("无障碍守护连接", connected ? CHECK_PASS : CHECK_FAIL,
                    connected ? "服务已连接" : "服务未连接"));
            checks.add(new CheckLine("底部手势拦截", gestureGuard ? CHECK_PASS : CHECK_FAIL,
                    gestureGuard ? "已生效" : "未生效"));
        } else {
            checks.add(new CheckLine("无障碍守护连接", CHECK_WARN, "无障碍已忽略，仅系统级锁定"));
            checks.add(new CheckLine("底部手势拦截", CHECK_WARN, "无障碍已忽略，未启用手势拦截"));
        }
        checks.add(new CheckLine("开机自启动", bootReady ? CHECK_PASS : CHECK_WARN,
                bootReady ? "接收器已启用" : "接收器未启用或缺少权限"));
        checks.add(new CheckLine("更新网络权限", internet ? CHECK_PASS : CHECK_WARN,
                internet ? "INTERNET 已授予" : "缺少 INTERNET 权限，无法检查更新"));

        boolean criticalFail = false;
        int warnings = 0;
        StringBuilder message = new StringBuilder();
        for (CheckLine check : checks) {
            if (check.state == CHECK_FAIL) criticalFail = true;
            if (check.state == CHECK_WARN) warnings++;
            String icon = check.state == CHECK_PASS ? "✓" : (check.state == CHECK_WARN ? "⚠" : "✗");
            message.append(icon).append(' ').append(check.label).append("：").append(check.detail).append('\n');
        }
        if (criticalFail) {
            KioskController.exitKiosk(this);
            KioskPrefs.setArmed(this, false);
            KioskPrefs.setPendingEnable(this, false);
            KioskPrefs.setAccessibilityBypass(this, false);
            KioskController.notifyGuardChanged(this);
            SystemBars.show(this);
            refreshStatus();
            message.insert(0, "关键项未通过，已自动关闭守护并恢复系统栏：\n\n");
            message.append("\n请处理上述问题后再点击“开启守护”。");
        } else {
            message.insert(0, "守护已开启，本次自检结果：\n\n");
            message.append(warnings > 0 ? "\n存在降级项，建议处理后再用于课堂。" : "\n所有检查项正常。");
        }
        dismissQuietly(selfCheckDialog);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(criticalFail ? "守护自检未通过" : (warnings > 0 ? "守护自检通过（降级运行）" : "守护自检通过"))
                .setMessage(message.toString())
                .setCancelable(false);
        if (criticalFail) {
            builder.setPositiveButton("重新自检", (dialog, which) -> {
                if (!KioskPrefs.hasPassword(this)) showSetupDialog();
                else beginEnableGuard();
            });
            builder.setNegativeButton("关闭", null);
        } else {
            builder.setPositiveButton("好的", null);
        }
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(ignored -> { if (selfCheckDialog == dialog) selfCheckDialog = null; });
        selfCheckDialog = dialog;
        dialog.show();
    }

    private void showDisableGuardDialog() {
        if (exitDialog != null && exitDialog.isShowing()) return;
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        EditText password = passwordField("输入教师密码");
        TextView error = errorLabel();
        container.addView(password, fieldParams(0));
        container.addView(error, fieldParams(10));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("关闭课堂守护")
                .setMessage("请输入教师密码以关闭课堂守护。关闭后平板可正常使用，本应用仍保持打开；点击“开启守护”即可恢复锁定。")
                .setView(container)
                .setPositiveButton("验证并关闭", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String candidate = password.getText().toString();
            if (candidate.isEmpty()) {
                error.setText("请输入教师密码");
                return;
            }
            if (KioskPrefs.verifyPassword(this, candidate)) {
                password.setText("");
                dialog.dismiss();
                exitDialog = null;
                disableGuard();
            } else {
                error.setText("密码不正确，请重试");
                password.setText("");
            }
        }));
        dialog.setOnDismissListener(ignored -> { if (exitDialog == dialog) exitDialog = null; });
        exitDialog = dialog;
        dialog.show();
    }

    private void disableGuard() {
        resetPasswordChangeGesture();
        KioskPrefs.setArmed(this, false);
        KioskPrefs.setPendingEnable(this, false);
        KioskPrefs.setAccessibilityBypass(this, false);
        KioskPrefs.setTeacherUnlocked(this, true);
        KioskController.exitKiosk(this);
        KioskController.notifyGuardChanged(this);
        SystemBars.show(this);
        refreshStatus();
        Toast.makeText(this, "课堂守护已关闭，可正常使用平板；点击“开启守护”可恢复锁定", Toast.LENGTH_LONG).show();
    }

    private void checkForUpdates() {
        if (updateInProgress || updateManager.isRunning()) return;
        updateInProgress = true;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(24), dp(20), dp(24), dp(4));
        TextView message = new TextView(this);
        message.setText("正在连接 gh-proxy.com 检查上游最新 commit…");
        message.setTextColor(Color.parseColor("#E8F5EC"));
        message.setTextSize(15);
        message.setLineSpacing(dp(4), 1f);
        container.addView(message, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setIndeterminate(true);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        progressParams.topMargin = dp(18);
        container.addView(progress, progressParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("同步上游计算器")
                .setView(container)
                .setCancelable(false)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            cancel.setOnClickListener(v -> {
                cancel.setEnabled(false);
                cancel.setText("正在取消…");
                message.setText("正在停止更新，请稍候…");
                updateManager.cancel();
            });
        });
        dialog.setOnDismissListener(ignored -> { if (updateDialog == dialog) updateDialog = null; });
        updateDialog = dialog;
        dialog.show();

        updateManager.start(new UpstreamUpdateManager.Listener() {
            @Override
            public void onProgress(String stage, int percent, boolean indeterminate) {
                if (updateDialog == null || !updateDialog.isShowing()) return;
                message.setText(stage);
                progress.setIndeterminate(indeterminate);
                if (!indeterminate) progress.setProgress(percent);
            }

            @Override
            public void onFinished(UpdateResult result) {
                updateInProgress = false;
                if (updateDialog != null && updateDialog.isShowing()) updateDialog.dismiss();
                updateDialog = null;
                refreshStatus();
                handleUpdateResult(result);
            }
        });
    }

    private void handleUpdateResult(UpdateResult result) {
        if (result.code == UpdateResult.CANCELLED) {
            Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show();
            return;
        }
        if (result.code == UpdateResult.ERROR) {
            showResultDialog(result.title, result.message, false);
            return;
        }
        String shortSha = CalculatorRepository.shortCommit(result.commit);
        if (result.code == UpdateResult.UP_TO_DATE) {
            String detail = "当前已与上游最新 commit 一致。\n\ncommit：" + shortSha
                    + (result.message == null || result.message.isEmpty() ? "" : "\n" + result.message);
            showResultDialog(result.title, detail, false);
        } else {
            String detail = "已切换到上游 commit " + shortSha
                    + (result.message == null || result.message.isEmpty() ? "" : "\n" + result.message)
                    + "\n\n已下载并通过 Git blob 校验 " + result.fileCount + " 个文件；下次打开计算器即使用新快照。";
            showResultDialog(result.title, detail, true);
        }
    }

    private void showResultDialog(String title, String message, boolean updated) {
        dismissQuietly(resultDialog);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(updated ? "打开计算器" : "好的", (ignored, which) -> {
                    if (updated) openCalculator();
                })
                .create();
        dialog.setOnDismissListener(ignored -> { if (resultDialog == dialog) resultDialog = null; });
        resultDialog = dialog;
        dialog.show();
    }

    private EditText passwordField(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setHintTextColor(Color.parseColor("#8FAEA0"));
        field.setTextColor(Color.WHITE);
        field.setTextSize(18);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        return field;
    }

    private TextView errorLabel() {
        TextView error = new TextView(this);
        error.setTextColor(Color.parseColor("#FF9E8F"));
        error.setTextSize(14);
        return error;
    }

    private LinearLayout.LayoutParams fieldParams(int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        return params;
    }

    private void dismissQuietly(AlertDialog dialog) {
        if (dialog != null) {
            try {
                if (dialog.isShowing()) dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
