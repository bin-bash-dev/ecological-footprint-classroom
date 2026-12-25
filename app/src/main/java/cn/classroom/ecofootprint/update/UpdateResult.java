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

    private UpdateResult(int code, String title, String message, String commit, int fileCount) {
        this.code = code;
        this.title = title;
        this.message = message;
        this.commit = commit;
        this.fileCount = fileCount;
    }

    public static UpdateResult updated(String commit, String message, int fileCount) {
        return new UpdateResult(UPDATED, "计算器已更新", message, commit, fileCount);
    }

    public static UpdateResult upToDate(String commit, String message) {
        return new UpdateResult(UP_TO_DATE, "已是最新版本", message, commit, 0);
    }

    public static UpdateResult error(String title, String message) {
        return new UpdateResult(ERROR, title, message, null, 0);
    }

    public static UpdateResult cancelled() {
        return new UpdateResult(CANCELLED, "已取消", "已取消本次更新，继续使用当前计算器版本。", null, 0);
    }
}
