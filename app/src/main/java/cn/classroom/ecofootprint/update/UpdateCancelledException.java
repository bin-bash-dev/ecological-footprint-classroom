package cn.classroom.ecofootprint.update;

import java.io.IOException;

public final class UpdateCancelledException extends IOException {
    public UpdateCancelledException() {
        super("Update cancelled");
    }
}
