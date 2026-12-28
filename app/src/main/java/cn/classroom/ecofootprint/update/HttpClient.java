package cn.classroom.ecofootprint.update;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

final class HttpClient {
    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 35_000;
    private static final int MAX_REDIRECTS = 6;
    private static final String USER_AGENT = "EcologicalFootprintClassroom/" + cn.classroom.ecofootprint.BuildConfig.VERSION_NAME + " (Android)";

    interface TransferListener {
        void onProgress(long transferred, long total);
    }

    private HttpClient() {
    }

    static String getString(String url, int maxBytes, AtomicBoolean cancelled) throws IOException {
        checkCancelled(cancelled);
        HttpURLConnection connection = open(url, cancelled);
        try (InputStream input = connection.getInputStream()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                checkCancelled(cancelled);
                if (output.size() + read > maxBytes) {
                    throw new IOException("上游响应过大，已中止（上限 " + maxBytes + " 字节）");
                }
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    static void download(String url, File target, long expectedSize, String expectedBlobSha, AtomicBoolean cancelled) throws IOException {
        checkCancelled(cancelled);
        if (expectedSize < 0 || expectedSize > 24L * 1024 * 1024) {
            throw new IOException("文件大小超出允许范围: " + expectedSize);
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建更新目录");
        }
        File partial = new File(target.getParentFile(), target.getName() + ".part");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 unavailable", e);
        }
        digest.update(("blob " + expectedSize + "\0").getBytes(StandardCharsets.UTF_8));
        HttpURLConnection connection = open(url, cancelled);
        long total = 0;
        try (InputStream input = connection.getInputStream();
             BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(partial))) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                checkCancelled(cancelled);
                total += read;
                if (total > expectedSize) {
                    throw new IOException("下载内容超出声明大小: " + target.getName());
                }
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
        } catch (IOException e) {
            if (partial.exists()) partial.delete();
            throw e;
        } finally {
            connection.disconnect();
        }
        if (total != expectedSize) {
            partial.delete();
            throw new IOException("下载大小不一致: " + target.getName() + " (" + total + " != " + expectedSize + ")");
        }
        String actualSha = toHex(digest.digest());
        if (!actualSha.equalsIgnoreCase(expectedBlobSha)) {
            partial.delete();
            throw new IOException("Git blob 校验失败: " + target.getName());
        }
        if (target.exists() && !target.delete()) {
            partial.delete();
            throw new IOException("无法替换目标文件: " + target.getName());
        }
        if (!partial.renameTo(target)) {
            partial.delete();
            throw new IOException("无法写入目标文件: " + target.getName());
        }
    }

    static void downloadFile(String url, File target, long expectedSize, String expectedSha256,
                            long maxBytes, AtomicBoolean cancelled, TransferListener listener) throws IOException {
        checkCancelled(cancelled);
        if (expectedSize < 0 || expectedSize > maxBytes) {
            throw new IOException("文件大小超出允许范围: " + expectedSize);
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建更新目录");
        }
        File partial = new File(parent, target.getName() + ".part");
        MessageDigest digest = null;
        if (expectedSha256 != null && !expectedSha256.isEmpty()) {
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException e) {
                throw new IOException("SHA-256 unavailable", e);
            }
        }
        HttpURLConnection connection = open(url, cancelled);
        long total = 0;
        try (InputStream input = connection.getInputStream();
             BufferedOutputStream output = new BufferedOutputStream(new FileOutputStream(partial))) {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                checkCancelled(cancelled);
                total += read;
                if (total > maxBytes || total > expectedSize) {
                    throw new IOException("下载内容超出声明大小: " + target.getName());
                }
                if (digest != null) digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
                if (listener != null) listener.onProgress(total, expectedSize);
            }
        } catch (IOException e) {
            if (partial.exists()) partial.delete();
            throw e;
        } finally {
            connection.disconnect();
        }
        if (total != expectedSize) {
            partial.delete();
            throw new IOException("下载大小不一致: " + target.getName() + " (" + total + " != " + expectedSize + ")");
        }
        if (digest != null && !toHex(digest.digest()).equalsIgnoreCase(expectedSha256)) {
            partial.delete();
            throw new IOException("文件内容校验失败: " + target.getName());
        }
        if (target.exists() && !target.delete()) {
            partial.delete();
            throw new IOException("无法替换目标文件: " + target.getName());
        }
        if (!partial.renameTo(target)) {
            partial.delete();
            throw new IOException("无法写入目标文件: " + target.getName());
        }
    }

    private static HttpURLConnection open(String url, AtomicBoolean cancelled) throws IOException {
        URL current = new URL(url);
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            checkCancelled(cancelled);
            if (!"https".equalsIgnoreCase(current.getProtocol())) {
                throw new IOException("仅允许 HTTPS 更新连接");
            }
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream;q=0.9, */*;q=0.8");
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setRequestProperty("Pragma", "no-cache");
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_PERM || status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_SEE_OTHER || status == 307 || status == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.isEmpty()) throw new IOException("上游重定向缺少 Location");
                current = new URL(current, location);
                continue;
            }
            if (status < 200 || status >= 300) {
                String detail = readError(connection);
                connection.disconnect();
                throw new IOException("HTTP " + status + (detail.isEmpty() ? "" : ": " + detail));
            }
            return connection;
        }
        throw new IOException("上游重定向次数过多");
    }

    private static String readError(HttpURLConnection connection) {
        InputStream stream = connection.getErrorStream();
        if (stream == null) return "";
        try (InputStream input = stream) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[512];
            int read = input.read(buffer);
            if (read > 0) output.write(buffer, 0, Math.min(read, 300));
            return new String(output.toByteArray(), StandardCharsets.UTF_8).replace('\n', ' ').trim();
        } catch (IOException e) {
            return "";
        }
    }

    private static void checkCancelled(AtomicBoolean cancelled) throws UpdateCancelledException {
        if (cancelled != null && cancelled.get()) throw new UpdateCancelledException();
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append(String.format(Locale.ROOT, "%02x", value));
        return builder.toString();
    }
}
