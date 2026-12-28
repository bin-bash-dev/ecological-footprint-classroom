package cn.classroom.ecofootprint.kiosk;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class KioskPrefs {
    private static final String PREFS_NAME = "kiosk_state";
    private static final String KEY_HASH = "teacher_password_hash";
    private static final String KEY_SALT = "teacher_password_salt";
    private static final String KEY_ITERATIONS = "teacher_password_iterations";
    private static final String KEY_UNLOCKED = "teacher_unlocked";
    private static final String KEY_ARMED = "guard_armed";
    private static final String KEY_PENDING_ENABLE = "guard_pending_enable";
    private static final String KEY_ACCESSIBILITY_BYPASS = "accessibility_bypass";
    private static final String KEY_CALCULATOR_COMMIT = "calculator_commit";
    private static final String KEY_CALCULATOR_MESSAGE = "calculator_commit_message";
    private static final String KEY_CALCULATOR_INSTALLED_AT = "calculator_installed_at";
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;

    private KioskPrefs() {
    }

    public static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean hasPassword(Context context) {
        SharedPreferences p = prefs(context);
        return p.contains(KEY_HASH) && p.contains(KEY_SALT);
    }

    public static void setPassword(Context context, String password) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = derive(password, salt, ITERATIONS, KEY_BITS);
        prefs(context).edit()
                .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                .putInt(KEY_ITERATIONS, ITERATIONS)
                .putBoolean(KEY_UNLOCKED, false)
                .putBoolean(KEY_ARMED, false)
                .putBoolean(KEY_PENDING_ENABLE, false)
                .putBoolean(KEY_ACCESSIBILITY_BYPASS, false)
                .commit();
    }

    public static boolean verifyPassword(Context context, String candidate) {
        if (candidate == null || candidate.isEmpty() || !hasPassword(context)) return false;
        SharedPreferences p = prefs(context);
        try {
            byte[] salt = Base64.decode(p.getString(KEY_SALT, ""), Base64.NO_WRAP);
            byte[] expected = Base64.decode(p.getString(KEY_HASH, ""), Base64.NO_WRAP);
            int iterations = p.getInt(KEY_ITERATIONS, ITERATIONS);
            byte[] actual = derive(candidate, salt, iterations, expected.length * 8);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return false;
        }
    }

    public static void clearPassword(Context context) {
        prefs(context).edit()
                .remove(KEY_HASH)
                .remove(KEY_SALT)
                .remove(KEY_ITERATIONS)
                .putBoolean(KEY_UNLOCKED, false)
                .putBoolean(KEY_ARMED, false)
                .putBoolean(KEY_PENDING_ENABLE, false)
                .putBoolean(KEY_ACCESSIBILITY_BYPASS, false)
                .commit();
    }

    public static boolean isTeacherUnlocked(Context context) {
        return prefs(context).getBoolean(KEY_UNLOCKED, false);
    }

    public static void setTeacherUnlocked(Context context, boolean unlocked) {
        prefs(context).edit().putBoolean(KEY_UNLOCKED, unlocked).apply();
    }

    public static boolean isArmed(Context context) {
        return prefs(context).getBoolean(KEY_ARMED, false);
    }

    public static void setArmed(Context context, boolean armed) {
        prefs(context).edit().putBoolean(KEY_ARMED, armed).apply();
    }

    public static boolean isPendingEnable(Context context) {
        return prefs(context).getBoolean(KEY_PENDING_ENABLE, false);
    }

    public static void setPendingEnable(Context context, boolean pending) {
        prefs(context).edit().putBoolean(KEY_PENDING_ENABLE, pending).apply();
    }

    public static boolean isAccessibilityBypass(Context context) {
        return prefs(context).getBoolean(KEY_ACCESSIBILITY_BYPASS, false);
    }

    public static void setAccessibilityBypass(Context context, boolean bypass) {
        prefs(context).edit().putBoolean(KEY_ACCESSIBILITY_BYPASS, bypass).apply();
    }

    public static boolean shouldGuard(Context context) {
        return hasPassword(context) && isArmed(context);
    }

    public static String getCalculatorCommit(Context context) {
        return prefs(context).getString(KEY_CALCULATOR_COMMIT, null);
    }

    public static String getCalculatorMessage(Context context) {
        return prefs(context).getString(KEY_CALCULATOR_MESSAGE, "");
    }

    public static long getCalculatorInstalledAt(Context context) {
        return prefs(context).getLong(KEY_CALCULATOR_INSTALLED_AT, 0L);
    }

    public static void setCalculatorCommit(Context context, String commit, String message) {
        prefs(context).edit()
                .putString(KEY_CALCULATOR_COMMIT, commit)
                .putString(KEY_CALCULATOR_MESSAGE, message == null ? "" : message)
                .putLong(KEY_CALCULATOR_INSTALLED_AT, System.currentTimeMillis())
                .commit();
    }

    private static byte[] derive(String password, byte[] salt, int iterations, int bits) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, bits);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }
}
