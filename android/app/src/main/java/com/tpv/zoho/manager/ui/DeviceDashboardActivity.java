package com.tpv.zoho.manager.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;

public class DeviceDashboardActivity extends Activity {

    private static final String ZOHO_PKG = "com.zoho.assist.agent";

    private TextView tvDevice, tvBattery, tvStorage, tvRam, tvUptime;
    private TextView tvModel, tvAndroid, tvSdk, tvZoho, tvNetwork;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(getResources().getIdentifier(
            "activity_dashboard", "layout", getPackageName()));

        bindViews();
        loadMetrics();
        loadDetails();

        findViewById(getResId("btn_back")).setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadMetrics();
        loadDetails();
    }

    private void bindViews() {
        tvDevice = findViewById(getResId("tv_dashboard_device"));
        tvBattery = findViewById(getResId("tv_metric_battery"));
        tvStorage = findViewById(getResId("tv_metric_storage"));
        tvRam = findViewById(getResId("tv_metric_ram"));
        tvUptime = findViewById(getResId("tv_metric_uptime"));
        tvModel = findViewById(getResId("tv_detail_model"));
        tvAndroid = findViewById(getResId("tv_detail_android"));
        tvSdk = findViewById(getResId("tv_detail_sdk"));
        tvZoho = findViewById(getResId("tv_detail_zoho"));
        tvNetwork = findViewById(getResId("tv_detail_network"));
    }

    private void loadMetrics() {
        tvDevice.setText(Build.MANUFACTURER + " " + Build.MODEL);

        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat != null) {
            int level = bat.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = bat.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
            int pct = (int) (level * 100f / scale);
            int plugged = bat.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1);
            tvBattery.setText(pct + "%" + (plugged > 0 ? "  +" : ""));
            tvBattery.setTextColor(getColorRes(
                pct > 30 ? (pct > 75 ? "success" : "warning") : "error"));
        } else {
            tvBattery.setText("--");
        }

        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            long total = stat.getBlockCountLong() * stat.getBlockSizeLong();
            long free = stat.getAvailableBlocksLong() * stat.getBlockSizeLong();
            long usedPct = total > 0 ? (total - free) * 100 / total : 0;
            tvStorage.setText(formatBytes(free) + "\n" + usedPct + "% usado");
        } catch (Exception e) {
            tvStorage.setText("--");
        }

        // Optimización: Leer memoria solo si es necesario o usar un hilo secundario
        // para evitar bloqueos en el hilo principal (UI thread).
        new Thread(() -> {
            try {
                BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"));
                String line;
                long totalRam = 0, freeRam = 0;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("MemTotal:")) totalRam = parseKb(line);
                    if (line.startsWith("MemAvailable:")) freeRam = parseKb(line);
                }
                reader.close();
                if (totalRam > 0 && freeRam > 0) {
                    final String ramText = formatBytes(freeRam * 1024) + "\n"
                        + ((totalRam - freeRam) * 100 / totalRam) + "% usado";
                    runOnUiThread(() -> tvRam.setText(ramText));
                } else {
                    runOnUiThread(() -> tvRam.setText("--"));
                }
            } catch (Exception e) {
                runOnUiThread(() -> tvRam.setText("--"));
            }
        }).start();

        try {
            long uptime = android.os.SystemClock.elapsedRealtime() / 1000;
            long h = uptime / 3600;
            long m = (uptime % 3600) / 60;
            tvUptime.setText(h + "h " + m + "m");
        } catch (Exception e) {
            tvUptime.setText("--");
        }
    }

    private void loadDetails() {
        tvModel.setText("Modelo: " + Build.MANUFACTURER + " " + Build.MODEL);
        tvAndroid.setText("Android: " + Build.VERSION.RELEASE);
        tvSdk.setText("SDK: " + Build.VERSION.SDK_INT);

        try {
            android.content.pm.PackageInfo pi = getPackageManager()
                .getPackageInfo(ZOHO_PKG, 0);
            tvZoho.setText("Zoho Assist: v" + pi.versionName);
            tvZoho.setTextColor(getColorRes("success"));
        } catch (Exception e) {
            tvZoho.setText("Zoho Assist: no instalado");
            tvZoho.setTextColor(getColorRes("error"));
        }

        ConnectivityManager cm = (ConnectivityManager)
            getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
        if (ni != null && ni.isConnected()) {
            tvNetwork.setText("Red: " + ni.getTypeName().toUpperCase() + " conectada");
            tvNetwork.setTextColor(getColorRes("success"));
        } else {
            tvNetwork.setText("Red: sin conexión");
            tvNetwork.setTextColor(getColorRes("error"));
        }
    }

    private long parseKb(String line) {
        String[] parts = line.split("\\s+");
        for (String p : parts) {
            try { return Long.parseLong(p); } catch (NumberFormatException ignored) { }
        }
        return 0;
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        if (bytes < 1024L * 1024 * 1024) return (bytes / (1024 * 1024)) + " MB";
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private int getResId(String name) {
        return getResources().getIdentifier(name, "id", getPackageName());
    }

    @SuppressWarnings("deprecation")
    private int getColorRes(String name) {
        int id = getResources().getIdentifier(name, "color", getPackageName());
        if (id == 0) return 0xFF000000;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return getResources().getColor(id, getTheme());
        }
        return getResources().getColor(id);
    }
}
