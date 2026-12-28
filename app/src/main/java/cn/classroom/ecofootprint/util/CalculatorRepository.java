package cn.classroom.ecofootprint.util;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import cn.classroom.ecofootprint.kiosk.KioskPrefs;

public final class CalculatorRepository {
    private CalculatorRepository() {
    }

    public static File versionsDirectory(Context context) {
        return new File(context.getFilesDir(), "calculator_versions");
    }

    public static boolean isUsableSnapshot(File directory) {
        return directory != null && directory.isDirectory()
                && new File(directory, "index.html").isFile()
                && new File(directory, "styles.css").isFile()
                && new File(directory, "src/app.js").isFile();
    }

    public static File getActiveRoot(Context context) {
        String commit = KioskPrefs.getCalculatorCommit(context);
        if (commit == null || commit.isEmpty()) return null;
        long installedAt = KioskPrefs.getCalculatorInstalledAt(context);
        long apkUpdatedAt;
        try {
            apkUpdatedAt = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            apkUpdatedAt = 0L;
        }
        if (installedAt <= apkUpdatedAt) return null;
        File root = new File(versionsDirectory(context), commit);
        return isUsableSnapshot(root) ? root : null;
    }

    public static String getInstalledCommit(Context context) {
        if (getActiveRoot(context) != null) {
            return KioskPrefs.getCalculatorCommit(context);
        }
        return getBundledCommit(context);
    }

    public static String getBundledCommit(Context context) {
        try (InputStream in = context.getAssets().open("calculator/upstream.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            JSONObject manifest = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            return manifest.optString("commit", "unknown");
        } catch (Exception e) {
            return "unknown";
        }
    }

    public static String shortCommit(String commit) {
        if (commit == null || commit.isEmpty() || "unknown".equals(commit)) return "—";
        return commit.substring(0, Math.min(7, commit.length()));
    }
}
