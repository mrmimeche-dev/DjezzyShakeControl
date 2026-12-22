package com.djezzy.shakecontrol;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

public class OverlayService extends Service {
    public static final String ACTION_STOP = "com.djezzy.shakecontrol.ACTION_STOP";

    private static final String CHANNEL_ID = "djezzy_shake_overlay_channel";
    private static final int NOTIFICATION_ID = 7001;
    private static final long POLL_INTERVAL_MS = 1000L;
    private static final long LONG_PRESS_MS = 600L;
    private static final long IDLE_TIMEOUT_MS = 60_000L;
    private static final int MAX_TAIL_READ_BYTES = 16 * 1024;

    private static volatile boolean running = false;

    private WindowManager windowManager;
    private WindowManager.LayoutParams layoutParams;
    private View overlayView;
    private TextView btnFloating70;
    private TextView tvLogPill;

    private HandlerThread logThread;
    private Handler logHandler;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean isActiveGreen = false;
    private volatile long lastActivityTimeMs = 0L;
    private volatile long lastFileOffset = -1L;
    private volatile String lastKnownLogText = "Waiting for log…";
    private volatile boolean pillExpanded = true;
    private volatile String lastLogPath = "";

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            pollLogFile();
            if (logHandler != null) {
                logHandler.postDelayed(this, POLL_INTERVAL_MS);
            }
        }
    };

    public static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;

        startInForeground();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission missing", Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }

        setupOverlayView();
        startLogThread();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            AlarmHelper.stopAlarm();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        AlarmHelper.stopAlarm();

        if (logHandler != null) {
            logHandler.removeCallbacksAndMessages(null);
        }
        if (logThread != null) {
            logThread.quitSafely();
            logThread = null;
        }
        mainHandler.removeCallbacksAndMessages(null);

        if (windowManager != null && overlayView != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Throwable ignored) {
            }
            overlayView = null;
        }
        super.onDestroy();
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }

        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, OverlayService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        nb.setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        null, getString(R.string.action_stop), stopPi).build());

        Notification notification = nb.build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @SuppressLint({"InflateParams", "ClickableViewAccessibility"})
    private void setupOverlayView() {
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_layout, null);
        btnFloating70 = overlayView.findViewById(R.id.btnFloating70);
        tvLogPill = overlayView.findViewById(R.id.tvLogPill);

        int overlayType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        layoutParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        layoutParams.gravity = Gravity.TOP | Gravity.START;
        layoutParams.x = 24;
        layoutParams.y = 260;

        tvLogPill.setOnClickListener(v -> {
            if (AlarmHelper.isRinging()) {
                AlarmHelper.stopAlarm();
                Toast.makeText(this, "Alarm dismissed", Toast.LENGTH_SHORT).show();
                return;
            }
            pillExpanded = !pillExpanded;
            updatePillText();
        });

        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        btnFloating70.setOnTouchListener(new View.OnTouchListener() {
            private int initialX;
            private int initialY;
            private float initialTouchX;
            private float initialTouchY;
            private boolean isDragging;
            private boolean longPressTriggered;

            private final Runnable longPressRunnable = () -> {
                if (!isDragging) {
                    longPressTriggered = true;
                    onFloatingLongPress();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = layoutParams.x;
                        initialY = layoutParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        isDragging = false;
                        longPressTriggered = false;
                        mainHandler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - initialTouchX;
                        float dy = event.getRawY() - initialTouchY;
                        if (!isDragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            isDragging = true;
                            mainHandler.removeCallbacks(longPressRunnable);
                        }
                        if (isDragging) {
                            layoutParams.x = Math.max(0, initialX + (int) dx);
                            layoutParams.y = Math.max(0, initialY + (int) dy);
                            try {
                                windowManager.updateViewLayout(overlayView, layoutParams);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mainHandler.removeCallbacks(longPressRunnable);
                        if (!isDragging && !longPressTriggered
                                && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            onFloatingTap();
                        }
                        return true;
                }
                return false;
            }
        });

        windowManager.addView(overlayView, layoutParams);
        applyButtonState(false);
    }

    private void onFloatingTap() {
        if (AlarmHelper.isRinging()) {
            AlarmHelper.stopAlarm();
            Toast.makeText(this, "Alarm dismissed", Toast.LENGTH_SHORT).show();
            return;
        }

        // Reset baseline to current end of log so old lines cannot re-trigger the alarm.
        final String logPath = Prefs.getLogPath(this);
        final String triggerPath = Prefs.getTriggerPath(this);
        final String targetPkg = Prefs.getTargetPackage(this);

        if (logHandler != null) {
            logHandler.post(() -> {
                File logFile = new File(logPath);
                if (logFile.exists() && logFile.canRead()) {
                    lastFileOffset = logFile.length();
                } else {
                    lastFileOffset = 0L;
                }
                touchTriggerFile(triggerPath);
            });
        } else {
            touchTriggerFile(triggerPath);
        }

        lastActivityTimeMs = System.currentTimeMillis();
        applyButtonState(true);
        launchTargetApp(targetPkg);
    }

    private void onFloatingLongPress() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(openIntent);
        } catch (Throwable e) {
            Toast.makeText(this, "Could not open app", Toast.LENGTH_SHORT).show();
        }
    }

    private void launchTargetApp(String packageName) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return;
        }
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName.trim());
            if (launchIntent != null) {
                launchIntent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(launchIntent);
            } else {
                Toast.makeText(this, "App not found: " + packageName, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable e) {
            Toast.makeText(this, "Launch failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void touchTriggerFile(String path) {
        try {
            File file = new File(path);
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            if (!file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                if (!file.createNewFile()) {
                    try (FileOutputStream fos = new FileOutputStream(file, true)) {
                        fos.write('\n');
                    }
                }
            } else {
                if (!file.setLastModified(System.currentTimeMillis())) {
                    try (FileOutputStream fos = new FileOutputStream(file, true)) {
                        fos.write('\n');
                    }
                }
            }
            postToast("Triggered: " + file.getName());
        } catch (Throwable e) {
            postToast("Trigger failed: " + e.getMessage());
        }
    }

    private void startLogThread() {
        logThread = new HandlerThread("DjezzyLogPoller");
        logThread.start();
        logHandler = new Handler(logThread.getLooper());
        logHandler.post(pollRunnable);
    }

    private void pollLogFile() {
        String logPath = Prefs.getLogPath(this);
        String offerKeyword = Prefs.getOfferKeyword(this).toLowerCase(Locale.US);
        String doneKeyword = Prefs.getDoneKeyword(this).toLowerCase(Locale.US);

        if (!logPath.equals(lastLogPath)) {
            lastLogPath = logPath;
            lastFileOffset = -1L;
        }

        File file = new File(logPath);
        if (!file.exists() || !file.canRead()) {
            lastKnownLogText = "Log not readable:\n" + file.getName();
            postPillUpdate();
            checkIdleTimeout();
            return;
        }

        long length = file.length();

        // First read after service start or path change: record baseline without alarming.
        if (lastFileOffset < 0L) {
            lastFileOffset = length;
            lastKnownLogText = readLastTwoLines(file);
            postPillUpdate();
            return;
        }

        // File rotated or truncated.
        if (length < lastFileOffset) {
            lastFileOffset = 0L;
        }

        if (length > lastFileOffset) {
            String newContent = readFromOffset(file, lastFileOffset, length);
            lastFileOffset = length;

            if (newContent != null && !newContent.isEmpty()) {
                lastActivityTimeMs = System.currentTimeMillis();
                boolean matchedOffer = false;
                boolean matchedDone = false;

                String[] lines = newContent.split("\\r?\\n");
                for (String line : lines) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) {
                        continue;
                    }
                    String lower = trimmed.toLowerCase(Locale.US);
                    if (!doneKeyword.isEmpty() && lower.contains(doneKeyword)) {
                        matchedDone = true;
                    }
                    if (!offerKeyword.isEmpty() && lower.contains(offerKeyword)) {
                        matchedOffer = true;
                    }
                }

                lastKnownLogText = readLastTwoLines(file);
                postPillUpdate();

                if (matchedDone) {
                    postButtonState(false);
                } else {
                    postButtonState(true);
                }

                if (matchedOffer) {
                    mainHandler.post(() -> {
                        AlarmHelper.startAlarm(OverlayService.this);
                        Toast.makeText(OverlayService.this, "Offer match found!", Toast.LENGTH_LONG).show();
                    });
                }
                return;
            }
        }

        checkIdleTimeout();
    }

    private void checkIdleTimeout() {
        if (isActiveGreen && lastActivityTimeMs > 0L
                && (System.currentTimeMillis() - lastActivityTimeMs) > IDLE_TIMEOUT_MS) {
            postButtonState(false);
        }
    }

    private String readFromOffset(File file, long start, long end) {
        long bytesToRead = end - start;
        if (bytesToRead <= 0) {
            return "";
        }
        long actualStart = start;
        if (bytesToRead > MAX_TAIL_READ_BYTES) {
            actualStart = end - MAX_TAIL_READ_BYTES;
            bytesToRead = MAX_TAIL_READ_BYTES;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(actualStart);
            byte[] buf = new byte[(int) bytesToRead];
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (Throwable e) {
            return "";
        }
    }

    private String readLastTwoLines(File file) {
        long length = file.length();
        if (length <= 0) {
            return "(empty log)";
        }
        long readLen = Math.min(length, 4096L);
        long start = length - readLen;
        String chunk = readFromOffset(file, start, length);
        if (chunk == null || chunk.isEmpty()) {
            return "(empty log)";
        }

        String[] allLines = chunk.split("\\r?\\n");
        Deque<String> lastTwo = new ArrayDeque<>(2);
        for (String line : allLines) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (lastTwo.size() == 2) {
                lastTwo.removeFirst();
            }
            lastTwo.addLast(t);
        }

        if (lastTwo.isEmpty()) {
            return "(empty log)";
        }
        StringBuilder sb = new StringBuilder();
        for (String s : lastTwo) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    private void postButtonState(boolean activeGreen) {
        mainHandler.post(() -> applyButtonState(activeGreen));
    }

    private void applyButtonState(boolean activeGreen) {
        isActiveGreen = activeGreen;
        if (btnFloating70 != null) {
            btnFloating70.setBackgroundResource(
                    activeGreen ? R.drawable.bg_fab_running : R.drawable.bg_fab_idle);
        }
    }

    private void postPillUpdate() {
        mainHandler.post(this::updatePillText);
    }

    private void updatePillText() {
        if (tvLogPill == null) {
            return;
        }
        if (pillExpanded) {
            tvLogPill.setMaxLines(2);
            tvLogPill.setText(lastKnownLogText);
        } else {
            tvLogPill.setMaxLines(1);
            tvLogPill.setText(R.string.pill_collapsed);
        }
    }

    private void postToast(String message) {
        mainHandler.post(() -> Toast.makeText(OverlayService.this, message, Toast.LENGTH_SHORT).show());
    }
}
