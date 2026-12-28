package cn.classroom.ecofootprint.update;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.widget.Toast;

public final class UpdateInstallReceiver extends BroadcastReceiver {
    private static final String TAG = "UpdateInstallReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !GuardApkInstaller.ACTION_INSTALL_STATUS.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
        String statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = confirmIntent(intent);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(confirm);
                } catch (Exception e) {
                    Log.w(TAG, "Unable to show install confirmation", e);
                    Toast.makeText(context, "请在系统设置中确认更新。", Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Log.i(TAG, "Guard update installed successfully");
            GuardReleaseUpdater.clearDownloadedUpdate(context);
            Toast.makeText(context, "守护程序已更新", Toast.LENGTH_LONG).show();
            return;
        }
        if (status == PackageInstaller.STATUS_FAILURE
                || status == PackageInstaller.STATUS_FAILURE_ABORTED
                || status == PackageInstaller.STATUS_FAILURE_BLOCKED
                || status == PackageInstaller.STATUS_FAILURE_CONFLICT
                || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE
                || status == PackageInstaller.STATUS_FAILURE_INVALID
                || status == PackageInstaller.STATUS_FAILURE_STORAGE) {
            Log.e(TAG, "Guard update install failed: status=" + status + " message=" + statusMessage);
            GuardReleaseUpdater.clearDownloadedUpdate(context);
            Toast.makeText(context, "守护程序更新未完成，请稍后重试。", Toast.LENGTH_LONG).show();
        }
    }

    @SuppressWarnings("deprecation")
    private static Intent confirmIntent(Intent intent) {
        return intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }
}
