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
                result = runUpdates(listener);
                if (cancelled.get()) result = UpdateResult.cancelled();
            } catch (UpdateCancelledException e) {
                result = UpdateResult.cancelled();
            } catch (Exception e) {
                Log.e(TAG, "Update flow failed unexpectedly", e);
                result = UpdateResult.combined(
                        "更新未完成，请稍后重试。", false,
                        "更新未完成，请稍后重试。", false, true);
            }
            running = false;
            final UpdateResult finalResult = result;
            mainHandler.post(() -> listener.onFinished(finalResult));
        });
    }

    private UpdateResult runUpdates(Listener listener) throws Exception {
        String calculatorSummary;
        boolean calculatorUpdated = false;
        boolean calculatorError = false;
        try {
            UpdateResult calculator = UpstreamUpdater.update(appContext, (message, percent, indeterminate) -> {
                int mapped = indeterminate ? 0 : Math.min(64, Math.max(0, (int) Math.round(percent * 0.64)));
                postProgress(listener, message, mapped, indeterminate);
            }, cancelled);
            if (calculator.code == UpdateResult.UPDATED) {
                calculatorUpdated = true;
                calculatorSummary = "已更新到最新版本";
            } else {
                calculatorSummary = "已是最新版本";
            }
        } catch (UpdateCancelledException e) {
            throw e;
        } catch (Exception e) {
            Log.e(TAG, "Calculator update failed", e);
            calculatorError = true;
            calculatorSummary = friendlyMessage(e);
        }
        if (cancelled.get()) throw new UpdateCancelledException();

        GuardReleaseUpdater.Result guard;
        try {
            guard = GuardReleaseUpdater.update(appContext, (message, percent, indeterminate) -> {
                int mapped = 65 + Math.min(35, Math.max(0, (int) Math.round(percent * 0.35)));
                postProgress(listener, message, mapped, indeterminate);
            }, cancelled);
        } catch (UpdateCancelledException e) {
            throw e;
        } catch (Exception e) {
            Log.e(TAG, "Guard update failed unexpectedly", e);
            guard = GuardReleaseUpdater.Result.error("守护程序更新未完成，请稍后重试。");
        }
        if (cancelled.get()) throw new UpdateCancelledException();
        return UpdateResult.combined(calculatorSummary, calculatorUpdated, guard.summary,
                guard.installStarted, calculatorError || guard.error);
    }

    private void postProgress(Listener listener, String message, int percent, boolean indeterminate) {
        mainHandler.post(() -> {
            if (!cancelled.get()) listener.onProgress(message, percent, indeterminate);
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
        String message = e.getMessage() == null ? "" : e.getMessage();
        if (message.contains("HTTP 404")) return "未找到可用的计算器内容。";
        if (message.contains("HTTP 403") || message.contains("HTTP 429")) return "更新服务暂时繁忙，请稍后重试。";
        if (message.contains("timeout") || message.contains("timed out") || message.contains("ConnectException")
                || message.contains("HTTP") || message.contains("SSL")) {
            return "网络连接失败，请检查网络后重试。";
        }
        return "计算器更新未完成，请稍后重试。";
    }
}
