package cn.classroom.ecofootprint.update;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.classroom.ecofootprint.BuildConfig;
import cn.classroom.ecofootprint.kiosk.KioskPrefs;
import cn.classroom.ecofootprint.util.CalculatorRepository;

final class UpstreamUpdater {
    private static final String TAG = "UpstreamUpdater";
    private static final String CALCULATOR_PREFIX = "calculator/";
    private static final int MAX_TREE_BYTES = 8 * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 96L * 1024 * 1024;
    private static final Pattern SCRIPT_SRC = Pattern.compile("<script[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    interface ProgressListener {
        void onProgress(String message, int percent, boolean indeterminate);
    }

    private static final class RemoteFile {
        final String path;
        final String sha;
        final long size;

        RemoteFile(String path, String sha, long size) {
            this.path = path;
            this.sha = sha;
            this.size = size;
        }
    }

    private UpstreamUpdater() {
    }

    static UpdateResult update(Context context, ProgressListener listener, AtomicBoolean cancelled) throws Exception {
        listener.onProgress("正在检查上游最新 commit…", 0, true);
        String apiBase = BuildConfig.GH_PROXY + "https://api.github.com/repos/" + BuildConfig.UPSTREAM_REPO;
        String commitsUrl = apiBase + "/commits?sha=" + encodeSegment(BuildConfig.UPSTREAM_BRANCH)
                + "&per_page=1&_=" + System.currentTimeMillis();
        String commitsJson = HttpClient.getString(commitsUrl, 2 * 1024 * 1024, cancelled);
        JSONArray commits;
        try {
            commits = new JSONArray(commitsJson);
        } catch (Exception e) {
            throw new IOException("上游 commit 接口返回了无法解析的内容", e);
        }
        if (commits.length() == 0) throw new IOException("上游仓库没有 commit");
        JSONObject latest = commits.getJSONObject(0);
        String sha = latest.getString("sha");
        JSONObject commitObject = latest.optJSONObject("commit");
        String fullMessage = commitObject == null ? "" : commitObject.optString("message", "");
        String firstLine = firstLine(fullMessage);
        String installed = CalculatorRepository.getInstalledCommit(context);
        if (sha.equals(installed)) {
            return UpdateResult.upToDate(sha, firstLine);
        }
        if (!sha.matches("[0-9a-f]{40}")) throw new IOException("上游 commit SHA 格式异常");

        listener.onProgress("发现上游 commit " + shortSha(sha) + "，读取文件树…", 3, true);
        String treeJson = HttpClient.getString(apiBase + "/git/trees/" + sha + "?recursive=1", MAX_TREE_BYTES, cancelled);
        JSONObject treeObject = new JSONObject(treeJson);
        if (treeObject.optBoolean("truncated", false)) {
            throw new IOException("上游文件树过大，无法完整校验，已拒绝更新");
        }
        JSONArray tree = treeObject.getJSONArray("tree");
        List<RemoteFile> files = new ArrayList<>();
        long totalBytes = 0;
        for (int i = 0; i < tree.length(); i++) {
            JSONObject entry = tree.getJSONObject(i);
            if (!"blob".equals(entry.optString("type"))) continue;
            String path = entry.optString("path");
            if (!isRuntimePath(path)) continue;
            String blobSha = entry.optString("sha");
            long size = entry.optLong("size", -1);
            if (size < 0 || !blobSha.matches("[0-9a-f]{40}")) {
                throw new IOException("上游文件条目缺少可校验的大小或 SHA: " + path);
            }
            totalBytes += size;
            if (totalBytes > MAX_TOTAL_BYTES) throw new IOException("上游计算器快照超过允许大小，已拒绝更新");
            files.add(new RemoteFile(path, blobSha, size));
        }
        for (String required : new String[]{"calculator/index.html", "calculator/styles.css", "calculator/src/app.js", "calculator/src/version.js"}) {
            if (!containsPath(files, required)) throw new IOException("上游快照缺少必要文件: " + required);
        }

        File versionsDir = CalculatorRepository.versionsDirectory(context);
        if (!versionsDir.isDirectory() && !versionsDir.mkdirs()) throw new IOException("无法创建计算器版本目录");
        File staging = new File(versionsDir, sha + ".staging-" + System.nanoTime());
        if (!staging.mkdirs()) throw new IOException("无法创建更新暂存目录");
        File finalDir = new File(versionsDir, sha);
        int count = files.size();
        listener.onProgress("下载并校验计算器文件 0/" + count + "…", 5, false);
        AtomicInteger completed = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Void>> futures = new ArrayList<>();
        try {
            for (RemoteFile remote : files) {
                futures.add(pool.submit((Callable<Void>) () -> {
                    if (cancelled.get()) throw new UpdateCancelledException();
                    String relative = remote.path.substring(CALCULATOR_PREFIX.length());
                    File target = safeChild(staging, relative);
                    String rawUrl = BuildConfig.GH_PROXY + "https://raw.githubusercontent.com/" + BuildConfig.UPSTREAM_REPO
                            + "/" + sha + "/" + encodePath(remote.path);
                    IOException lastError = null;
                    for (int attempt = 1; attempt <= 2; attempt++) {
                        try {
                            HttpClient.download(rawUrl, target, remote.size, remote.sha, cancelled);
                            lastError = null;
                            break;
                        } catch (UpdateCancelledException e) {
                            throw e;
                        } catch (IOException e) {
                            lastError = e;
                            if (attempt < 2) Thread.sleep(450);
                        }
                    }
                    if (lastError != null) throw lastError;
                    int done = completed.incrementAndGet();
                    int percent = 5 + (int) Math.round(90.0 * done / count);
                    listener.onProgress("下载并校验计算器文件 " + done + "/" + count + "…", percent, false);
                    return null;
                }));
            }
            for (Future<Void> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new UpdateCancelledException();
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof UpdateCancelledException) throw (UpdateCancelledException) cause;
                    if (cause instanceof IOException) throw (IOException) cause;
                    throw new IOException("下载计算器文件失败", cause);
                }
            }
        } catch (Exception e) {
            for (Future<Void> future : futures) future.cancel(true);
            deleteTree(versionsDir, staging);
            throw e;
        } finally {
            pool.shutdownNow();
        }
        if (cancelled.get()) {
            deleteTree(versionsDir, staging);
            throw new UpdateCancelledException();
        }
        try {
            validateIndex(staging);
            writeManifest(staging, sha, firstLine, files);
        } catch (Exception e) {
            deleteTree(versionsDir, staging);
            throw e;
        }
        listener.onProgress("校验通过，切换到上游 commit " + shortSha(sha) + "…", 98, false);
        if (finalDir.exists()) deleteTree(versionsDir, finalDir);
        if (!staging.renameTo(finalDir)) {
            deleteTree(versionsDir, staging);
            throw new IOException("无法启用新的计算器快照");
        }
        KioskPrefs.setCalculatorCommit(context, sha, firstLine);
        if (!sha.equals(KioskPrefs.getCalculatorCommit(context))) {
            throw new IOException("无法保存当前计算器 commit");
        }
        cleanupOldSnapshots(versionsDir, finalDir);
        return UpdateResult.updated(sha, firstLine, count);
    }

    private static void validateIndex(File staging) throws IOException {
        File index = new File(staging, "index.html");
        if (!index.isFile() || index.length() > 2L * 1024 * 1024) throw new IOException("上游 index.html 缺失或过大");
        String html = new String(java.nio.file.Files.readAllBytes(index.toPath()), StandardCharsets.UTF_8);
        Matcher matcher = SCRIPT_SRC.matcher(html);
        while (matcher.find()) {
            String src = matcher.group(1).trim();
            if (src.startsWith("http://") || src.startsWith("https://") || src.startsWith("//") || src.startsWith("data:") || src.contains("..")) {
                throw new IOException("上游 index.html 引用了不允许的脚本: " + src);
            }
            String clean = src.startsWith("./") ? src.substring(2) : src;
            int cut = clean.indexOf('?');
            if (cut >= 0) clean = clean.substring(0, cut);
            cut = clean.indexOf('#');
            if (cut >= 0) clean = clean.substring(0, cut);
            if (clean.isEmpty() || !new File(staging, clean).isFile()) {
                throw new IOException("上游 index.html 引用了缺失的脚本: " + src);
            }
        }
    }

    private static void writeManifest(File staging, String sha, String message, List<RemoteFile> files) throws Exception {
        JSONObject manifest = new JSONObject();
        manifest.put("repo", BuildConfig.UPSTREAM_REPO);
        manifest.put("branch", BuildConfig.UPSTREAM_BRANCH);
        manifest.put("commit", sha);
        manifest.put("message", message);
        manifest.put("source", "https://github.com/" + BuildConfig.UPSTREAM_REPO + "/tree/" + sha + "/calculator");
        manifest.put("installedAt", System.currentTimeMillis());
        JSONObject fileMap = new JSONObject();
        for (RemoteFile remote : files) {
            JSONObject entry = new JSONObject();
            entry.put("sha", remote.sha);
            entry.put("size", remote.size);
            fileMap.put(remote.path.substring(CALCULATOR_PREFIX.length()), entry);
        }
        manifest.put("files", fileMap);
        try (FileOutputStream output = new FileOutputStream(new File(staging, "upstream.json"))) {
            output.write((manifest.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void cleanupOldSnapshots(File versionsDir, File keep) {
        File[] children = versionsDir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.equals(keep)) continue;
            try {
                deleteTree(versionsDir, child);
            } catch (Exception e) {
                Log.w(TAG, "Unable to clean old calculator snapshot", e);
            }
        }
    }

    private static void deleteTree(File root, File target) {
        try {
            String rootPath = root.getCanonicalPath() + File.separator;
            String targetPath = target.getCanonicalPath();
            if (!targetPath.startsWith(rootPath)) return;
            deleteRecursively(target);
        } catch (IOException ignored) {
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private static File safeChild(File root, String relative) throws IOException {
        if (relative == null || relative.isEmpty() || relative.startsWith("/") || relative.contains("\\") || relative.contains("..")) {
            throw new IOException("上游文件路径不安全: " + relative);
        }
        File canonicalRoot = root.getCanonicalFile();
        File target = new File(canonicalRoot, relative).getCanonicalFile();
        if (!target.getPath().startsWith(canonicalRoot.getPath() + File.separator)) {
            throw new IOException("上游文件路径越界: " + relative);
        }
        return target;
    }

    private static boolean isRuntimePath(String path) {
        if (path == null || !path.startsWith(CALCULATOR_PREFIX)) return false;
        String relative = path.substring(CALCULATOR_PREFIX.length());
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains("\\") || relative.contains("..")) return false;
        if ("index.html".equals(relative) || "styles.css".equals(relative)) return true;
        if (relative.startsWith("src/") || relative.startsWith("assets/")) return true;
        return !relative.contains("/") && (relative.endsWith(".css") || relative.endsWith(".js") || relative.endsWith(".html"));
    }

    private static boolean containsPath(List<RemoteFile> files, String path) {
        for (RemoteFile file : files) if (path.equals(file.path)) return true;
        return false;
    }

    private static String encodePath(String path) {
        String[] segments = path.split("/");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) builder.append('/');
            builder.append(encodeSegment(segments[i]));
        }
        return builder.toString();
    }

    private static String encodeSegment(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return segment;
        }
    }

    private static String firstLine(String message) {
        if (message == null) return "";
        int newline = message.indexOf('\n');
        return (newline >= 0 ? message.substring(0, newline) : message).trim();
    }

    private static String shortSha(String sha) {
        return sha.length() > 7 ? sha.substring(0, 7) : sha;
    }
}
