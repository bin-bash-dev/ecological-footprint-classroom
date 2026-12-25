package cn.classroom.ecofootprint.update;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UpstreamUpdateManager {
    public interface Listener {
        void onProgress(String message, int percent, boolean indeterminate);
        void onFinished(UpdateResult result);
    }

    private static final String TAG = "UpstreamUpdateManager";
    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile boolean running;

    public UpstreamUpdateManager(Context context) {
        appContext = context.getApplicationContext();
    }

    public boolean isRunning() {
        return running;
    }

    public void start(Listener listener) {
        if (running) return;
        running = true;
        cancelled.set(false);
        executor.execute(() -> {
            UpdateResult result;
            try {
                result = UpstreamUpdater.update(appContext, new UpstreamUpdater.ProgressListener() {
                    @Override
                    public void onProgress(String message, int percent, boolean indeterminate) {
                        mainHandler.post(() -> {
                            if (!cancelled.get()) listener.onProgress(message, percent, indeterminate);
                        });
                    }
                }, cancelled);
                if (cancelled.get()) result = UpdateResult.cancelled();
            } catch (UpdateCancelledException e) {
                result = UpdateResult.cancelled();
            } catch (Exception e) {
                Log.e(TAG, "Upstream calculator update failed", e);
                result = UpdateResult.error("更新失败", friendlyMessage(e));
            }
            running = false;
            final UpdateResult finalResult = result;
            mainHandler.post(() -> listener.onFinished(finalResult));
        });
    }

    public void cancel() {
        cancelled.set(true);
    }

    public void shutdown() {
        cancelled.set(true);
        executor.shutdownNow();
    }

    private static String friendlyMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) message = e.getClass().getSimpleName();
        if (message.contains("HTTP 404")) return "上游资源不存在（HTTP 404）。请确认上游仓库仍可访问，且发布内容完整。";
        if (message.contains("HTTP 403") || message.contains("HTTP 429")) return "GitHub 接口暂时限制了访问（" + message + "），请稍后重试。";
        if (message.contains("timeout") || message.contains("timed out") || message.contains("ConnectException")) return "网络连接失败或超时，请检查 Wi-Fi 后重试。";
        return message;
    }
}
