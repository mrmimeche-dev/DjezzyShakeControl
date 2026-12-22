package com.djezzy.shakecontrol;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

public final class AlarmHelper {
    public static final long ALARM_DURATION_MS = 10_000L;
    private static final long[] VIBRATE_PATTERN = {0, 500, 300, 500, 300};

    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static Ringtone currentRingtone;
    private static Vibrator currentVibrator;
    private static boolean isRinging = false;

    private static final Runnable stopRunnable = AlarmHelper::stopAlarm;

    private static final Runnable legacyLoopRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRinging) {
                return;
            }
            if (currentRingtone != null && !currentRingtone.isPlaying()) {
                try {
                    currentRingtone.play();
                } catch (Throwable ignored) {
                }
            }
            mainHandler.postDelayed(this, 800L);
        }
    };

    private AlarmHelper() {}

    public static synchronized boolean isRinging() {
        return isRinging;
    }

    public static synchronized void startAlarm(Context context) {
        stopAlarm();
        isRinging = true;
        Context appCtx = context.getApplicationContext();

        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) {
                uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            }
            if (uri == null) {
                uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            }
            if (uri != null) {
                Ringtone ringtone = RingtoneManager.getRingtone(appCtx, uri);
                if (ringtone != null) {
                    ringtone.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ringtone.setLooping(true);
                    }
                    ringtone.play();
                    currentRingtone = ringtone;

                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                        mainHandler.postDelayed(legacyLoopRunnable, 800L);
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            Vibrator vibrator = getVibrator(appCtx);
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build();
                    vibrator.vibrate(VibrationEffect.createWaveform(VIBRATE_PATTERN, 0), attrs);
                } else {
                    vibrator.vibrate(VIBRATE_PATTERN, 0);
                }
                currentVibrator = vibrator;
            }
        } catch (Throwable ignored) {
        }

        mainHandler.postDelayed(stopRunnable, ALARM_DURATION_MS);
    }

    public static synchronized void stopAlarm() {
        isRinging = false;
        mainHandler.removeCallbacks(stopRunnable);
        mainHandler.removeCallbacks(legacyLoopRunnable);

        if (currentRingtone != null) {
            try {
                if (currentRingtone.isPlaying()) {
                    currentRingtone.stop();
                }
            } catch (Throwable ignored) {
            }
            currentRingtone = null;
        }

        if (currentVibrator != null) {
            try {
                currentVibrator.cancel();
            } catch (Throwable ignored) {
            }
            currentVibrator = null;
        }
    }

    private static Vibrator getVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }
}
