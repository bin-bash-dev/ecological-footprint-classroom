package cn.classroom.ecofootprint.kiosk;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import cn.classroom.ecofootprint.MainActivity;

public final class KioskAccessibilityService extends AccessibilityService {
    private static final String TAG = "KioskAccessibility";
    private static final long WATCHDOG_INTERVAL_MS = 500L;
    private static final long RELAUNCH_INTERVAL_MS = 800L;
    private static volatile boolean connected;
    private static volatile boolean gestureGuardActive;

    public static boolean isConnected() {
        return connected;
    }

    public static boolean isGestureGuardActive() {
        return gestureGuardActive;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private BlockingOverlayView overlayView;
    private WindowManager.LayoutParams overlayParams;
    private boolean overlayShown;
    private View gestureGuardView;
    private WindowManager.LayoutParams gestureGuardParams;
    private boolean gestureGuardShown;
    private boolean watchdogScheduled;
    private boolean receiverRegistered;
    private boolean ownAppVisible;
    private long lastRelaunchAt;

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            watchdogScheduled = false;
            if (!KioskPrefs.shouldGuard(KioskAccessibilityService.this)) {
                hideOverlay();
                hideGestureGuard();
                return;
            }
            String activePackage = activePackageName();
            if (activePackage != null) {
                if (getPackageName().equals(activePackage)) {
                    ownAppVisible = true;
                    hideOverlay();
                } else {
                    ownAppVisible = false;
                    blockAndReturn();
                }
            } else if (overlayShown) {
                maybeRelaunch();
            }
            startWatchdog();
        }
    };

    private final BroadcastReceiver guardReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (KioskPrefs.shouldGuard(KioskAccessibilityService.this)) {
                ownAppVisible = false;
                startWatchdog();
                handler.removeCallbacks(watchdog);
                watchdogScheduled = false;
                watchdog.run();
            } else {
                stopWatchdog();
                ownAppVisible = false;
                hideOverlay();
                hideGestureGuard();
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlayView = new BlockingOverlayView(this);
        overlayView.setReturnClickListener(v -> returnToClassroom());
        gestureGuardView = new View(this);
        gestureGuardView.setClickable(true);
        gestureGuardView.setOnClickListener(v -> { });
        gestureGuardView.setBackgroundColor(0x01000000);
        gestureGuardView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        IntentFilter filter = new IntentFilter(KioskController.ACTION_GUARD_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(guardReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(guardReceiver, filter);
        }
        receiverRegistered = true;
        if (KioskPrefs.shouldGuard(this)) {
            startWatchdog();
            handler.post(watchdog);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (!KioskPrefs.shouldGuard(this)) {
            hideOverlay();
            return;
        }
        CharSequence packageName = event.getPackageName();
        if (packageName == null) return;
        if (getPackageName().equals(packageName.toString())) {
            CharSequence className = event.getClassName();
            if (className != null && BlockingOverlayView.class.getName().equals(className.toString())) {
                return;
            }
            ownAppVisible = true;
            hideOverlay();
        } else {
            ownAppVisible = false;
            blockAndReturn();
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (!KioskPrefs.shouldGuard(this) || event == null) return false;
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_BACK && ownAppVisible) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_APP_SWITCH:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SEARCH:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_ALL_APPS:
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlayShown && windowManager != null && overlayView != null && overlayParams != null) {
            try {
                windowManager.updateViewLayout(overlayView, overlayParams);
            } catch (Exception e) {
                Log.w(TAG, "Unable to relayout blocking overlay", e);
            }
        }
        if (gestureGuardShown && windowManager != null && gestureGuardView != null && gestureGuardParams != null) {
            try {
                windowManager.updateViewLayout(gestureGuardView, gestureGuardParams);
            } catch (Exception e) {
                Log.w(TAG, "Unable to relayout gesture guard", e);
            }
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        connected = false;
        stopWatchdog();
        hideOverlay();
        hideGestureGuard();
        if (receiverRegistered) {
            try {
                unregisterReceiver(guardReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        overlayView = null;
        gestureGuardView = null;
        windowManager = null;
    }

    private void startWatchdog() {
        showGestureGuard();
        if (watchdogScheduled) return;
        watchdogScheduled = true;
        handler.postDelayed(watchdog, WATCHDOG_INTERVAL_MS);
    }

    private void stopWatchdog() {
        handler.removeCallbacks(watchdog);
        watchdogScheduled = false;
        hideGestureGuard();
    }

    private void showGestureGuard() {
        if (gestureGuardShown || windowManager == null || gestureGuardView == null) return;
        gestureGuardActive = false;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        int height = Math.max(1, Math.round(32 * getResources().getDisplayMetrics().density));
        gestureGuardParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        gestureGuardParams.gravity = Gravity.BOTTOM | Gravity.START;
        gestureGuardParams.x = 0;
        gestureGuardParams.y = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            gestureGuardParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        gestureGuardParams.setTitle("Classroom gesture guard");
        try {
            windowManager.addView(gestureGuardView, gestureGuardParams);
            gestureGuardShown = true;
            gestureGuardActive = true;
        } catch (Exception e) {
            Log.w(TAG, "Unable to show bottom gesture guard", e);
        }
    }

    private void hideGestureGuard() {
        if (!gestureGuardShown || windowManager == null || gestureGuardView == null) return;
        try {
            windowManager.removeViewImmediate(gestureGuardView);
        } catch (Exception e) {
            Log.w(TAG, "Unable to remove bottom gesture guard", e);
        } finally {
            gestureGuardShown = false;
            gestureGuardActive = false;
        }
    }

    private String activePackageName() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return null;
            return root.getPackageName().toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void blockAndReturn() {
        if (!KioskPrefs.shouldGuard(this)) {
            hideOverlay();
            return;
        }
        showOverlay();
        maybeRelaunch();
    }

    private void maybeRelaunch() {
        long now = SystemClock.uptimeMillis();
        if (now - lastRelaunchAt < RELAUNCH_INTERVAL_MS) return;
        lastRelaunchAt = now;
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "Unable to bring classroom app to front", e);
        }
    }

    private void returnToClassroom() {
        if (!KioskPrefs.shouldGuard(this)) {
            hideOverlay();
            return;
        }
        lastRelaunchAt = 0L;
        blockAndReturn();
    }

    private void showOverlay() {
        if (overlayShown || windowManager == null || overlayView == null) return;
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        overlayParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        overlayParams.x = 0;
        overlayParams.y = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            overlayParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        overlayParams.setTitle("Classroom guard");
        try {
            windowManager.addView(overlayView, overlayParams);
            overlayShown = true;
        } catch (Exception e) {
            Log.w(TAG, "Unable to show blocking overlay", e);
        }
    }

    private void hideOverlay() {
        if (!overlayShown || windowManager == null || overlayView == null) return;
        try {
            windowManager.removeViewImmediate(overlayView);
        } catch (Exception e) {
            Log.w(TAG, "Unable to remove blocking overlay", e);
        } finally {
            overlayShown = false;
        }
    }
}
