package cn.classroom.ecofootprint;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import cn.classroom.ecofootprint.kiosk.KioskPrefs;

public final class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    private static boolean isWakeAction(String action) {
        return Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)
                || Intent.ACTION_USER_UNLOCKED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !isWakeAction(intent.getAction())) return;
        if (!KioskPrefs.shouldGuard(context)) return;
        Intent launch = new Intent(context, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            context.startActivity(launch);
        } catch (Exception e) {
            Log.w(TAG, "Unable to relaunch classroom app after boot", e);
        }
    }
}
