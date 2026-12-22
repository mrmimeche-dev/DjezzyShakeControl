package com.djezzy.shakecontrol;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String PREFS_NAME = "djezzy_shake_prefs";

    public static final String KEY_TRIGGER_PATH = "trigger_path";
    public static final String KEY_LOG_PATH = "log_path";
    public static final String KEY_OFFER_KEYWORD = "offer_keyword";
    public static final String KEY_DONE_KEYWORD = "done_keyword";
    public static final String KEY_TARGET_PACKAGE = "target_package";
    public static final String KEY_AUTO_START_ON_BOOT = "auto_start_on_boot";

    public static final String DEFAULT_TRIGGER_PATH = "/data/local/tmp/shake_ipc/trigger70";
    public static final String DEFAULT_LOG_PATH = "/data/local/tmp/auto70.log";
    public static final String DEFAULT_OFFER_KEYWORD = "[+] Found IMTIYAZ 70";
    public static final String DEFAULT_DONE_KEYWORD = "Reached";
    public static final String DEFAULT_TARGET_PACKAGE = "com.djezzy.internet";

    private Prefs() {}

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getTriggerPath(Context context) {
        String v = sp(context).getString(KEY_TRIGGER_PATH, DEFAULT_TRIGGER_PATH);
        return isEmpty(v) ? DEFAULT_TRIGGER_PATH : v.trim();
    }

    public static String getLogPath(Context context) {
        String v = sp(context).getString(KEY_LOG_PATH, DEFAULT_LOG_PATH);
        return isEmpty(v) ? DEFAULT_LOG_PATH : v.trim();
    }

    public static String getOfferKeyword(Context context) {
        String v = sp(context).getString(KEY_OFFER_KEYWORD, DEFAULT_OFFER_KEYWORD);
        return isEmpty(v) ? DEFAULT_OFFER_KEYWORD : v.trim();
    }

    public static String getDoneKeyword(Context context) {
        String v = sp(context).getString(KEY_DONE_KEYWORD, DEFAULT_DONE_KEYWORD);
        return isEmpty(v) ? DEFAULT_DONE_KEYWORD : v.trim();
    }

    public static String getTargetPackage(Context context) {
        String v = sp(context).getString(KEY_TARGET_PACKAGE, DEFAULT_TARGET_PACKAGE);
        return isEmpty(v) ? DEFAULT_TARGET_PACKAGE : v.trim();
    }

    public static boolean isAutoStartOnBoot(Context context) {
        return sp(context).getBoolean(KEY_AUTO_START_ON_BOOT, true);
    }

    public static void setAutoStartOnBoot(Context context, boolean enabled) {
        sp(context).edit().putBoolean(KEY_AUTO_START_ON_BOOT, enabled).apply();
    }

    public static void save(
            Context context,
            String triggerPath,
            String logPath,
            String offerKeyword,
            String doneKeyword,
            String targetPackage) {
        sp(context).edit()
                .putString(KEY_TRIGGER_PATH, fallback(triggerPath, DEFAULT_TRIGGER_PATH))
                .putString(KEY_LOG_PATH, fallback(logPath, DEFAULT_LOG_PATH))
                .putString(KEY_OFFER_KEYWORD, fallback(offerKeyword, DEFAULT_OFFER_KEYWORD))
                .putString(KEY_DONE_KEYWORD, fallback(doneKeyword, DEFAULT_DONE_KEYWORD))
                .putString(KEY_TARGET_PACKAGE, fallback(targetPackage, DEFAULT_TARGET_PACKAGE))
                .apply();
    }

    private static boolean isEmpty(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String fallback(String value, String defaultValue) {
        return isEmpty(value) ? defaultValue : value.trim();
    }
}
