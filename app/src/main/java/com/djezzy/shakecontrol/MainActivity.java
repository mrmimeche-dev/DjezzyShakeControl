package com.djezzy.shakecontrol;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQ_POST_NOTIFICATIONS = 1001;

    private TextView tvStatus;
    private Button btnPermission;
    private Button btnToggleService;
    private Button btnTestAlarm;
    private CheckBox cbAutoStartBoot;
    private EditText etTriggerPath;
    private EditText etLogPath;
    private EditText etOfferKeyword;
    private EditText etDoneKeyword;
    private EditText etTargetPackage;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable uiRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshAlarmButton();
            refreshServiceState();
            uiHandler.postDelayed(this, 600L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        btnPermission = findViewById(R.id.btnPermission);
        btnToggleService = findViewById(R.id.btnToggleService);
        btnTestAlarm = findViewById(R.id.btnTestAlarm);
        cbAutoStartBoot = findViewById(R.id.cbAutoStartBoot);
        etTriggerPath = findViewById(R.id.etTriggerPath);
        etLogPath = findViewById(R.id.etLogPath);
        etOfferKeyword = findViewById(R.id.etOfferKeyword);
        etDoneKeyword = findViewById(R.id.etDoneKeyword);
        etTargetPackage = findViewById(R.id.etTargetPackage);
        Button btnSave = findViewById(R.id.btnSave);

        loadPrefs();

        btnPermission.setOnClickListener(v -> requestOverlayPermission());

        btnToggleService.setOnClickListener(v -> {
            savePrefs(false);
            if (OverlayService.isRunning()) {
                stopOverlayService();
            } else {
                startOverlayService();
            }
        });

        btnTestAlarm.setOnClickListener(v -> {
            if (AlarmHelper.isRinging()) {
                AlarmHelper.stopAlarm();
                Toast.makeText(this, "Alarm stopped", Toast.LENGTH_SHORT).show();
            } else {
                AlarmHelper.startAlarm(this);
                Toast.makeText(this, "Testing alarm (10s max)…", Toast.LENGTH_SHORT).show();
            }
            refreshAlarmButton();
        });

        btnSave.setOnClickListener(v -> savePrefs(true));

        cbAutoStartBoot.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.setAutoStartOnBoot(this, isChecked));

        requestNotificationPermissionIfNeeded();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshServiceState();
        refreshAlarmButton();
        uiHandler.removeCallbacks(uiRefreshRunnable);
        uiHandler.postDelayed(uiRefreshRunnable, 600L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(uiRefreshRunnable);
    }

    private void loadPrefs() {
        etTriggerPath.setText(Prefs.getTriggerPath(this));
        etLogPath.setText(Prefs.getLogPath(this));
        etOfferKeyword.setText(Prefs.getOfferKeyword(this));
        etDoneKeyword.setText(Prefs.getDoneKeyword(this));
        etTargetPackage.setText(Prefs.getTargetPackage(this));
        cbAutoStartBoot.setChecked(Prefs.isAutoStartOnBoot(this));
    }

    private void savePrefs(boolean showToast) {
        Prefs.save(
                this,
                etTriggerPath.getText().toString(),
                etLogPath.getText().toString(),
                etOfferKeyword.getText().toString(),
                etDoneKeyword.getText().toString(),
                etTargetPackage.getText().toString());
        Prefs.setAutoStartOnBoot(this, cbAutoStartBoot.isChecked());
        if (showToast) {
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean canDrawOverlays() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true;
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            try {
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            }
        } else {
            Toast.makeText(this, "Overlay permission already granted", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQ_POST_NOTIFICATIONS);
            }
        }
    }

    private void startOverlayService() {
        if (!canDrawOverlays()) {
            Toast.makeText(this, "Please grant Display over other apps first", Toast.LENGTH_LONG).show();
            requestOverlayPermission();
            return;
        }
        Intent intent = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        refreshServiceState();
    }

    private void stopOverlayService() {
        Intent intent = new Intent(this, OverlayService.class);
        intent.setAction(OverlayService.ACTION_STOP);
        stopService(intent);
        AlarmHelper.stopAlarm();
        refreshServiceState();
    }

    private void refreshServiceState() {
        boolean hasOverlay = canDrawOverlays();
        boolean running = OverlayService.isRunning();

        btnPermission.setVisibility(hasOverlay ? View.GONE : View.VISIBLE);

        String permText = hasOverlay ? "Overlay permission: granted" : "Overlay permission: missing";
        String svcText = running ? "Service: running" : "Service: stopped";
        tvStatus.setText(permText + "  •  " + svcText);

        if (running) {
            btnToggleService.setText(R.string.btn_stop_overlay);
            btnToggleService.setBackgroundResource(R.drawable.bg_btn_orange);
        } else {
            btnToggleService.setText(R.string.btn_start_overlay);
            btnToggleService.setBackgroundResource(R.drawable.bg_btn_green);
        }
    }

    private void refreshAlarmButton() {
        if (AlarmHelper.isRinging()) {
            btnTestAlarm.setText(R.string.btn_stop_alarm);
        } else {
            btnTestAlarm.setText(R.string.btn_test_alarm);
        }
    }
}
