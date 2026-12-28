package cn.classroom.ecofootprint.update;

public final class UpdateResult {
    public static final int UPDATED = 0;
    public static final int UP_TO_DATE = 1;
    public static final int ERROR = 2;
    public static final int CANCELLED = 3;

    public final int code;
    public final String title;
    public final String message;
    public final String commit;
    public final int fileCount;
    public final boolean calculatorUpdated;
    public final boolean guardInstallStarted;
    public final boolean hasError;

    private UpdateResult(int code, String title, String message, String commit, int fileCount,
                        boolean calculatorUpdated, boolean guardInstallStarted, boolean hasError) {
        this.code = code;
        this.title = title;
        this.message = message;
        this.commit = commit;
        this.fileCount = fileCount;
        this.calculatorUpdated = calculatorUpdated;
        this.guardInstallStarted = guardInstallStarted;
        this.hasError = hasError;
    }

    public static UpdateResult updated(String commit, String message, int fileCount) {
        return new UpdateResult(UPDATED, "计算器已更新", message, commit, fileCount, true, false, false);
    }

    public static UpdateResult upToDate(String commit, String message) {
        return new UpdateResult(UP_TO_DATE, "已是最新版本", message, commit, 0, false, false, false);
    }

    public static UpdateResult error(String title, String message) {
        return new UpdateResult(ERROR, title, message, null, 0, false, false, true);
    }

    public static UpdateResult cancelled() {
        return new UpdateResult(CANCELLED, "已取消", "已取消本次更新，当前内容保持不变。", null, 0, false, false, false);
    }

    public static UpdateResult combined(String calculatorSummary, boolean calculatorUpdated,
                                        String guardSummary, boolean guardInstallStarted, boolean hasError) {
        int code = hasError ? ERROR : (calculatorUpdated || guardInstallStarted ? UPDATED : UP_TO_DATE);
        String title = hasError ? "部分更新未完成" : (code == UPDATED ? "更新完成" : "已是最新版本");
        String message = "计算器：" + calculatorSummary + "\n\n守护程序：" + guardSummary;
        return new UpdateResult(code, title, message, null, 0, calculatorUpdated, guardInstallStarted, hasError);
    }
}
