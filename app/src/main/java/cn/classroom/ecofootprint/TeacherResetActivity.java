package cn.classroom.ecofootprint;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

import cn.classroom.ecofootprint.kiosk.KioskController;
import cn.classroom.ecofootprint.kiosk.KioskPrefs;

/** ADB-only recovery entry point: non-exported, cannot be started by ordinary apps. */
public final class TeacherResetActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        KioskPrefs.clearPassword(this);
        KioskPrefs.setTeacherUnlocked(this, true);
        KioskPrefs.setArmed(this, false);
        KioskController.exitKiosk(this);
        KioskController.notifyGuardChanged(this);
        Toast.makeText(this, "教师密码已重置，课堂守护已解除", Toast.LENGTH_LONG).show();
        finishAndRemoveTask();
    }
}
