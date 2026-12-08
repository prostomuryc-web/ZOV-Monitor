package org.example.zovmonitor;

import android.content.Context;
import android.content.SharedPreferences;

public final class AppPrefs {
    private static final String PREFS = "zov_monitor_prefs";
    private static final String KEY_MAC = "mac";
    private static final String KEY_THRESHOLD = "threshold";
    private static final String KEY_VOICE = "voice";
    private static final String KEY_TONE = "tone";

    public static final String DEFAULT_MAC = "48:CA:43:BB:68:06";
    public static final int DEFAULT_THRESHOLD = 1;

    private AppPrefs() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getMac(Context c) {
        return prefs(c).getString(KEY_MAC, DEFAULT_MAC);
    }

    public static void setMac(Context c, String value) {
        prefs(c).edit().putString(KEY_MAC, value).apply();
    }

    public static int getThreshold(Context c) {
        int value = prefs(c).getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD);
        if (value < 1 || value > 31) return DEFAULT_THRESHOLD;
        return value;
    }

    public static void setThreshold(Context c, int value) {
        prefs(c).edit().putInt(KEY_THRESHOLD, Math.max(1, Math.min(31, value))).apply();
    }

    public static boolean isVoiceEnabled(Context c) {
        return prefs(c).getBoolean(KEY_VOICE, true);
    }

    public static void setVoiceEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean(KEY_VOICE, value).apply();
    }

    public static boolean isToneEnabled(Context c) {
        return prefs(c).getBoolean(KEY_TONE, true);
    }

    public static void setToneEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean(KEY_TONE, value).apply();
    }

    public static void reset(Context c) {
        prefs(c).edit().clear().apply();
    }
}
