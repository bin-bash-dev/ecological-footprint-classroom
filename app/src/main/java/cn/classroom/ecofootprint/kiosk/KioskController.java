package cn.classroom.ecofootprint.kiosk;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;

import cn.classroom.ecofootprint.MainActivity;
import cn.classroom.ecofootprint.admin.KioskDeviceAdminReceiver;

public final class KioskController {
    public static final String ACTION_GUARD_CHANGED = "cn.classroom.ecofootprint.action.GUARD_CHANGED";
    private static final String TAG = "KioskController";

    private KioskController() {
    }

    public static DevicePolicyManager devicePolicy(Context context) {
        return (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
    }

    public static ComponentName admin(Context context) {
        return new ComponentName(context, KioskDeviceAdminReceiver.class);
    }

    public static boolean isDeviceOwner(Context context) {
        try {
            DevicePolicyManager dpm = devicePolicy(context);
            return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isAccessibilityEnabled(Context context) {
        if (KioskAccessibilityService.isConnected()) return true;
        String enabled = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED);
        if (!"1".equals(enabled)) return false;
        String services = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (services == null) return false;
        ComponentName expected = new ComponentName(context, KioskAccessibilityService.class);
        for (String item : services.split(":")) {
            ComponentName component = ComponentName.unflattenFromString(item);
            if (expected.equals(component)) return true;
        }
        return false;
    }

    public static boolean isLockTaskActive(Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
    }

    public static void enterKiosk(Activity activity) {
        if (!KioskPrefs.shouldGuard(activity) || !isDeviceOwner(activity)) return;
        try {
            DevicePolicyManager dpm = devicePolicy(activity);
            ComponentName admin = admin(activity);
            String packageName = activity.getPackageName();
            dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE);
            dpm.setLockTaskPackages(admin, new String[]{packageName});
            dpm.setStatusBarDisabled(admin, true);
            dpm.setKeyguardDisabled(admin, true);
            dpm.setScreenCaptureDisabled(admin, true);
            dpm.setUninstallBlocked(admin, packageName, true);
            dpm.addUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT);
            dpm.addUserRestriction(admin, UserManager.DISALLOW_ADD_USER);
            dpm.clearPackagePersistentPreferredActivities(admin, packageName);
            IntentFilter homeFilter = new IntentFilter(Intent.ACTION_MAIN);
            homeFilter.addCategory(Intent.CATEGORY_HOME);
            homeFilter.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(admin, homeFilter, new ComponentName(activity, MainActivity.class));
            if (!isLockTaskActive(activity)) {
                activity.startLockTask();
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to enter lock task mode", e);
        }
    }

    public static void exitKiosk(Activity activity) {
        if (!isDeviceOwner(activity)) return;
        DevicePolicyManager dpm = devicePolicy(activity);
        ComponentName admin = admin(activity);
        String packageName = activity.getPackageName();
        try {
            if (isLockTaskActive(activity)) {
                activity.stopLockTask();
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to stop lock task mode", e);
        }
        try {
            dpm.setStatusBarDisabled(admin, false);
            dpm.setKeyguardDisabled(admin, false);
            dpm.setScreenCaptureDisabled(admin, false);
            dpm.setUninstallBlocked(admin, packageName, false);
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_SAFE_BOOT);
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADD_USER);
            dpm.clearPackagePersistentPreferredActivities(admin, packageName);
            dpm.setLockTaskPackages(admin, new String[0]);
        } catch (Exception e) {
            Log.w(TAG, "Unable to restore device policy", e);
        }
    }

    public static boolean isScreenCaptureDisabled(Context context) {
        if (!isDeviceOwner(context)) return false;
        try {
            return devicePolicy(context).getScreenCaptureDisabled(admin(context));
        } catch (Exception e) {
            return false;
        }
    }

    public static void notifyGuardChanged(Context context) {
        Intent intent = new Intent(ACTION_GUARD_CHANGED).setPackage(context.getPackageName());
        context.sendBroadcast(intent);
    }

    public static boolean isRunningOnAndroid10OrNewer() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }
}