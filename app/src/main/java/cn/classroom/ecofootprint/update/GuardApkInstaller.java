package cn.classroom.ecofootprint.update;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class GuardApkInstaller {
    static final String ACTION_INSTALL_STATUS = "cn.classroom.ecofootprint.action.INSTALL_STATUS";
    static final String APK_CACHE_NAME = "guard-update.apk";
    private static final String TAG = "GuardApkInstaller";
    private static final int INSTALL_REQUEST_CODE = 4101;

    private GuardApkInstaller() {
    }

    static void install(Context context, File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apk.length());
        params.setInstallReason(PackageManager.INSTALL_REASON_POLICY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId;
        try {
            sessionId = installer.createSession(params);
        } catch (Exception e) {
            throw new IOException("Unable to create install session", e);
        }
        PackageInstaller.Session session = null;
        boolean committed = false;
        try {
            session = installer.openSession(sessionId);
            try (InputStream input = new FileInputStream(apk);
                 OutputStream output = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buffer = new byte[32 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }
                session.fsync(output);
            }
            Intent status = new Intent(context, UpdateInstallReceiver.class)
                    .setAction(ACTION_INSTALL_STATUS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pendingIntent = PendingIntent.getBroadcast(
                    context, INSTALL_REQUEST_CODE, status, flags);
            session.commit(pendingIntent.getIntentSender());
            committed = true;
        } catch (Exception e) {
            throw new IOException("Unable to write or commit update", e);
        } finally {
            if (session != null) {
                try {
                    if (!committed) session.abandon();
                } catch (Exception e) {
                    Log.w(TAG, "Unable to abandon install session", e);
                }
                try {
                    session.close();
                } catch (Exception e) {
                    Log.w(TAG, "Unable to close install session", e);
                }
            }
        }
    }
}
