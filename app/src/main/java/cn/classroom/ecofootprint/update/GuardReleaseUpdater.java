package cn.classroom.ecofootprint.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import cn.classroom.ecofootprint.BuildConfig;
import cn.classroom.ecofootprint.kiosk.KioskController;

final class GuardReleaseUpdater {
    private static final String TAG = "GuardReleaseUpdater";
    private static final String APK_ASSET_NAME = "ecological-footprint-classroom.apk";
    private static final int MAX_RELEASE_JSON_BYTES = 2 * 1024 * 1024;
    private static final long MAX_APK_BYTES = 128L * 1024 * 1024;

    interface ProgressListener {
        void onProgress(String message, int percent, boolean indeterminate);
    }

    static final class Result {
        final boolean installStarted;
        final boolean error;
        final String summary;

        private Result(boolean installStarted, boolean error, String summary) {
            this.installStarted = installStarted;
            this.error = error;
            this.summary = summary;
        }

        static Result upToDate() {
            return new Result(false, false, "已是最新版本");
        }

        static Result installStarted() {
            return new Result(true, false, "发现新版本，正在后台安装，完成后会自动恢复课堂守护。");
        }

        static Result error(String message) {
            return new Result(false, true, message);
        }
    }

    private static final class GuardUpdateException extends IOException {
        final String userMessage;

        GuardUpdateException(String userMessage, String detail) {
            super(detail);
            this.userMessage = userMessage;
        }
    }

    private GuardReleaseUpdater() {
    }

    static Result update(Context context, ProgressListener listener, AtomicBoolean cancelled) throws UpdateCancelledException {
        try {
            return doUpdate(context, listener, cancelled);
        } catch (UpdateCancelledException e) {
            clearDownloadedUpdate(context);
            throw e;
        } catch (GuardUpdateException e) {
            Log.e(TAG, "Guard release update rejected: " + e.getMessage(), e);
            clearDownloadedUpdate(context);
            return Result.error(e.userMessage);
        } catch (Exception e) {
            Log.e(TAG, "Guard release update failed", e);
            clearDownloadedUpdate(context);
            return Result.error(friendlyNetworkMessage(e));
        }
    }

    private static Result doUpdate(Context context, ProgressListener listener, AtomicBoolean cancelled) throws Exception {
        listener.onProgress("正在检查守护程序更新…", 0, true);
        checkCancelled(cancelled);
        String releaseUrl = BuildConfig.GH_PROXY + "https://api.github.com/repos/" + BuildConfig.GUARD_REPO
                + "/releases/latest?_=" + System.currentTimeMillis();
        String releaseJson = HttpClient.getString(releaseUrl, MAX_RELEASE_JSON_BYTES, cancelled);
        JSONObject release = new JSONObject(releaseJson);
        String tag = release.optString("tag_name", "").trim();
        if (normalizeTag(tag).equals(BuildConfig.VERSION_NAME)) {
            return Result.upToDate();
        }

        JSONArray assets = release.optJSONArray("assets");
        JSONObject apkAsset = null;
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset != null && APK_ASSET_NAME.equals(asset.optString("name"))) {
                    apkAsset = asset;
                    break;
                }
            }
        }
        if (apkAsset == null) {
            throw new GuardUpdateException("更新包不完整，请稍后重试。", "Release has no asset named " + APK_ASSET_NAME);
        }
        long size = apkAsset.optLong("size", -1);
        if (size <= 0 || size > MAX_APK_BYTES) {
            throw new GuardUpdateException("更新包大小异常，已停止更新。", "Invalid APK asset size: " + size);
        }
        String downloadUrl = apkAsset.optString("browser_download_url", "").trim();
        if (!downloadUrl.startsWith("https://github.com/")) {
            throw new GuardUpdateException("更新包地址异常，已停止更新。", "Unexpected download URL: " + downloadUrl);
        }
        String expectedSha256 = parseDigest(apkAsset.optString("digest", ""));
        checkCancelled(cancelled);

        if (!KioskController.isDeviceOwner(context)) {
            throw new GuardUpdateException("发现新版本，请连接电脑安装更新。", "Device owner is required for silent self-update");
        }

        File target = new File(context.getCacheDir(), GuardApkInstaller.APK_CACHE_NAME);
        listener.onProgress("正在下载守护程序…", 0, false);
        HttpClient.downloadFile(BuildConfig.GH_PROXY + downloadUrl, target, size, expectedSha256,
                MAX_APK_BYTES, cancelled, (transferred, total) -> {
                    int percent = total > 0 ? (int) Math.min(99, transferred * 100 / total) : 0;
                    listener.onProgress("正在下载守护程序…", percent, false);
                });
        listener.onProgress("正在校验守护程序…", 100, false);
        checkCancelled(cancelled);
        if (!validateArchive(context, target)) {
            clearDownloadedUpdate(context);
            return Result.upToDate();
        }
        checkCancelled(cancelled);
        listener.onProgress("正在安装守护程序…", 100, false);
        GuardApkInstaller.install(context, target);
        return Result.installStarted();
    }

    @SuppressWarnings("deprecation")
    private static boolean validateArchive(Context context, File apk) throws Exception {
        PackageManager pm = context.getPackageManager();
        int flags = PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (archive == null) {
            throw new GuardUpdateException("更新包校验未通过，已停止更新。", "Unable to parse downloaded APK");
        }
        if (!context.getPackageName().equals(archive.packageName)) {
            throw new GuardUpdateException("更新包校验未通过，已停止更新。", "Package name mismatch: " + archive.packageName);
        }
        PackageInfo current = pm.getPackageInfo(context.getPackageName(), flags);
        if (archive.getLongVersionCode() <= current.getLongVersionCode()) {
            Log.i(TAG, "Release APK is not newer than installed version");
            return false;
        }
        Set<String> archiveSigners = signerDigests(archive);
        Set<String> currentSigners = signerDigests(current);
        Log.i(TAG, "Installed signers=" + currentSigners + " update signers=" + archiveSigners);
        if (archiveSigners.isEmpty() || !archiveSigners.equals(currentSigners)) {
            throw new GuardUpdateException("更新包签名校验未通过，已停止更新。", "Signing certificate mismatch");
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private static Set<String> signerDigests(PackageInfo info) throws Exception {
        Set<String> result = new HashSet<>();
        Signature[] signers = info.signatures;
        if (signers == null || signers.length == 0) {
            SigningInfo signingInfo = info.signingInfo;
            if (signingInfo != null) signers = signingInfo.getApkContentsSigners();
        }
        if (signers == null) return result;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Signature signer : signers) {
            result.add(toHex(digest.digest(signer.toByteArray())));
        }
        return result;
    }

    private static String parseDigest(String value) throws GuardUpdateException {
        String digest = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (digest.isEmpty() || "null".equals(digest)) return null;
        if (!digest.startsWith("sha256:")) {
            throw new GuardUpdateException("更新包校验信息异常，已停止更新。", "Unsupported release digest: " + value);
        }
        String hex = digest.substring("sha256:".length());
        if (!hex.matches("[0-9a-f]{64}")) {
            throw new GuardUpdateException("更新包校验信息异常，已停止更新。", "Invalid release digest: " + value);
        }
        return hex;
    }

    private static String normalizeTag(String tag) {
        if (tag == null) return "";
        String normalized = tag.trim();
        if (normalized.startsWith("v") || normalized.startsWith("V")) normalized = normalized.substring(1);
        return normalized;
    }

    private static String friendlyNetworkMessage(Exception e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("HTTP 404")) return "暂未找到可用的守护程序版本，请稍后重试。";
        if (message.contains("HTTP 403") || message.contains("HTTP 429")) return "更新服务暂时繁忙，请稍后重试。";
        return "网络连接失败，请检查网络后重试。";
    }

    private static void checkCancelled(AtomicBoolean cancelled) throws UpdateCancelledException {
        if (cancelled != null && cancelled.get()) throw new UpdateCancelledException();
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append(String.format(Locale.ROOT, "%02x", value));
        return builder.toString();
    }

    static void clearDownloadedUpdate(Context context) {
        File target = new File(context.getCacheDir(), GuardApkInstaller.APK_CACHE_NAME);
        if (target.exists() && !target.delete()) Log.w(TAG, "Unable to delete cached guard update");
        File partial = new File(target.getParentFile(), target.getName() + ".part");
        if (partial.exists() && !partial.delete()) Log.w(TAG, "Unable to delete partial guard update");
    }
}
