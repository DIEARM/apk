package com.tpv.zoho.manager.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.tpv.zoho.manager.model.UpdateManifest;
import com.tpv.zoho.manager.receiver.DeviceAdminReceiver;
import com.tpv.zoho.manager.service.UpdateChecker;
import com.tpv.zoho.manager.service.ZohoInstallService;

import java.io.File;

public class MainActivity extends Activity {

    private static final String TAG = "MainActivity";
    private static final String ZOHO_PKG = "com.zoho.assist.agent";
    private static final int REQ_NOTIFICATIONS = 4101;

    private TextView tvDeviceModel;
    private TextView chipStatus;
    private TextView tvZohoStatus;
    private TextView tvZohoVersionCard;
    private TextView tvZohoPackage;
    private ImageView ivZohoStatus;
    private TextView tvAccessStatus;
    private TextView tvAdminStatus;
    private TextView tvServiceStatus;
    private TextView chipServicesStatus;
    private ImageView ivAccess;
    private ImageView ivAdmin;
    private ImageView ivService;
    private TextView tvAndroidVersion;
    private TextView tvBattery;
    private TextView tvStorage;
    private TextView tvNetwork;
    private Button btnInstall;
    private Button btnReinstall;
    private Button btnUpdate;
    private Button btnDashboard;
    private Button btnHealth;
    private Button btnReboot;
    private Button btnEnableAccessibility;
    private Button btnEnableAdmin;
    private ProgressBar installProgress;

    private boolean installing = false;

    private final BroadcastReceiver installReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();

            if (ZohoInstallService.ACTION_INSTALL_PROGRESS.equals(action)) {
                onInstallProgress(intent);
            } else if (ZohoInstallService.ACTION_INSTALL_FINISHED.equals(action)) {
                onInstallFinished(intent);
            }
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(getResId("activity_main", "layout"));

        try {
            bindViews();
            setupListeners();
            requestNotificationPermissionIfNeeded();
            registerInstallReceiver();
        } catch (Exception e) {
            Log.e(TAG, "Error en onCreate", e);
            Toast.makeText(this, "Error al iniciar la interfaz",
                Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(installReceiver);
        } catch (Exception ignored) { }
        super.onDestroy();
    }

    private void refreshAll() {
        try { loadDeviceInfo(); } catch (Exception e) { Log.e(TAG, "loadDeviceInfo", e); }
        try { checkZohoInstalled(); } catch (Exception e) { Log.e(TAG, "checkZohoInstalled", e); }
        try { checkServices(); } catch (Exception e) { Log.e(TAG, "checkServices", e); }
    }

    private void bindViews() {
        tvDeviceModel = findViewById(getResId("tv_device_model", "id"));
        chipStatus = findViewById(getResId("chip_status", "id"));
        tvZohoStatus = findViewById(getResId("tv_zoho_status", "id"));
        tvZohoVersionCard = findViewById(getResId("tv_zoho_version_card", "id"));
        tvZohoPackage = findViewById(getResId("tv_zoho_package", "id"));
        ivZohoStatus = findViewById(getResId("iv_zoho_status", "id"));
        tvAccessStatus = findViewById(getResId("tv_accessibility_status", "id"));
        tvAdminStatus = findViewById(getResId("tv_device_admin_status", "id"));
        tvServiceStatus = findViewById(getResId("tv_service_status", "id"));
        chipServicesStatus = findViewById(getResId("chip_services_status", "id"));
        ivAccess = findViewById(getResId("iv_accessibility", "id"));
        ivAdmin = findViewById(getResId("iv_admin", "id"));
        ivService = findViewById(getResId("iv_service", "id"));
        tvAndroidVersion = findViewById(getResId("tv_android_version", "id"));
        tvBattery = findViewById(getResId("tv_battery", "id"));
        tvStorage = findViewById(getResId("tv_storage", "id"));
        tvNetwork = findViewById(getResId("tv_network", "id"));
        btnInstall = findViewById(getResId("btn_install", "id"));
        btnReinstall = findViewById(getResId("btn_reinstall", "id"));
        btnUpdate = findViewById(getResId("btn_check_updates", "id"));
        btnDashboard = findViewById(getResId("btn_dashboard", "id"));
        btnHealth = findViewById(getResId("btn_health_check", "id"));
        btnReboot = findViewById(getResId("btn_reboot", "id"));
        btnEnableAccessibility = findViewById(getResId("btn_enable_accessibility", "id"));
        btnEnableAdmin = findViewById(getResId("btn_enable_admin", "id"));
        installProgress = findViewById(getResId("install_progress", "id"));
    }

    // ── Información del dispositivo ────────────────────────────────

    private void loadDeviceInfo() {
        if (tvDeviceModel != null) {
            tvDeviceModel.setText(Build.MANUFACTURER + " " + Build.MODEL);
        }
        if (tvAndroidVersion != null) {
            tvAndroidVersion.setText("Android " + Build.VERSION.RELEASE
                + "  ·  SDK " + Build.VERSION.SDK_INT);
        }

        Intent batIntent = registerReceiver(null,
            new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batIntent != null && tvBattery != null) {
            int level = batIntent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = batIntent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
            int pct = scale > 0 ? (int) (level * 100f / scale) : 0;
            int plugged = batIntent.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1);
            tvBattery.setText("Batería: " + pct + "%"
                + (plugged > 0 ? "  (cargando)" : ""));
        } else if (tvBattery != null) {
            tvBattery.setText("Batería: --");
        }

        if (tvStorage != null) {
            try {
                StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
                long free = stat.getAvailableBlocksLong() * stat.getBlockSizeLong();
                tvStorage.setText("Almacenamiento: " + formatBytes(free) + " libres");
            } catch (Exception e) {
                tvStorage.setText("Almacenamiento: --");
            }
        }

        boolean online = isOnline();
        if (tvNetwork != null) {
            tvNetwork.setText("Conexión: " + (online ? "conectado" : "sin red"));
        }

        if (chipStatus != null) {
            if (online) {
                chipStatus.setText("EN LÍNEA");
                chipStatus.setBackgroundResource(getResId("chip_online", "drawable"));
                chipStatus.setTextColor(getColorRes("chip_online_text"));
            } else {
                chipStatus.setText("SIN RED");
                chipStatus.setBackgroundResource(getResId("chip_offline", "drawable"));
                chipStatus.setTextColor(getColorRes("chip_offline_text"));
            }
        }
    }

    // ── Estado Zoho Assist ─────────────────────────────────────────

    private void checkZohoInstalled() {
        if (installing) return;

        try {
            android.content.pm.PackageInfo pi = getPackageManager()
                .getPackageInfo(ZOHO_PKG, 0);
            boolean usable = pi.applicationInfo != null
                && pi.applicationInfo.sourceDir != null
                && new File(pi.applicationInfo.sourceDir).isFile();
            if (!usable) {
                tvZohoStatus.setText("Instalado pero dañado");
                tvZohoStatus.setTextColor(getColorRes("warning"));
                tvZohoVersionCard.setText("reparar");
                tvZohoVersionCard.setBackgroundResource(getResId("chip_warn", "drawable"));
                tvZohoVersionCard.setTextColor(getColorRes("chip_warn_text"));
                ivZohoStatus.setImageResource(getResId("dot_amber", "drawable"));
                tvZohoPackage.setText("Paquete: " + ZOHO_PKG + " (reparar)");
                if (btnInstall != null) {
                    btnInstall.setText("REPARAR ZOHO ASSIST");
                    btnInstall.setCompoundDrawablesWithIntrinsicBounds(
                        getResId("ic_install", "drawable"), 0, 0, 0);
                    btnInstall.setEnabled(true);
                }
                if (btnReinstall != null) {
                    btnReinstall.setVisibility(View.VISIBLE);
                    btnReinstall.setEnabled(true);
                }
                return;
            }
            tvZohoStatus.setText("Instalado correctamente");
            tvZohoStatus.setTextColor(getColorRes("success"));
            tvZohoVersionCard.setText("v" + pi.versionName);
            tvZohoVersionCard.setBackgroundResource(getResId("chip_online", "drawable"));
            tvZohoVersionCard.setTextColor(getColorRes("chip_online_text"));
            ivZohoStatus.setImageResource(getResId("dot_green", "drawable"));
            tvZohoPackage.setText("Paquete: " + ZOHO_PKG);

            if (btnInstall != null) {
                btnInstall.setText(getString(getResId("btn_open_zoho", "string")));
                btnInstall.setCompoundDrawablesWithIntrinsicBounds(
                    getResId("ic_support", "drawable"), 0, 0, 0);
                btnInstall.setEnabled(true);
            }
            if (btnReinstall != null) {
                btnReinstall.setVisibility(View.VISIBLE);
                btnReinstall.setEnabled(true);
            }
        } catch (Exception e) {
            tvZohoStatus.setText("No instalado");
            tvZohoStatus.setTextColor(getColorRes("error"));
            tvZohoVersionCard.setText("--");
            tvZohoVersionCard.setBackgroundResource(getResId("chip_offline", "drawable"));
            tvZohoVersionCard.setTextColor(getColorRes("chip_offline_text"));
            ivZohoStatus.setImageResource(getResId("dot_red", "drawable"));
            tvZohoPackage.setText("Paquete: " + ZOHO_PKG + " (ausente)");

            if (btnInstall != null) {
                btnInstall.setText(getString(getResId("btn_install_zoho", "string")));
                btnInstall.setCompoundDrawablesWithIntrinsicBounds(
                    getResId("ic_install", "drawable"), 0, 0, 0);
                btnInstall.setEnabled(true);
            }
            if (btnReinstall != null) {
                btnReinstall.setVisibility(View.GONE);
            }
        }
    }

    // ── Estado real de los servicios ───────────────────────────────

    private void checkServices() {
        boolean access = isAccessibilityEnabled();
        ivAccess.setImageResource(getResId(access ? "dot_green" : "dot_amber", "drawable"));
        tvAccessStatus.setText("Accesibilidad: " + (access ? "activa" : "pendiente de activar"));
        tvAccessStatus.setTextColor(getColorRes(access ? "success" : "warning"));
        if (btnEnableAccessibility != null) {
            btnEnableAccessibility.setVisibility(access ? View.GONE : View.VISIBLE);
        }

        boolean admin = isAdminActive();
        ivAdmin.setImageResource(getResId(admin ? "dot_green" : "dot_red", "drawable"));
        tvAdminStatus.setText("Administrador: " + (admin ? "activo" : "pendiente de activar"));
        tvAdminStatus.setTextColor(getColorRes(admin ? "success" : "error"));
        if (btnEnableAdmin != null) {
            btnEnableAdmin.setVisibility(admin ? View.GONE : View.VISIBLE);
        }

        boolean owner = isDeviceOwner();
        ivService.setImageResource(getResId(owner ? "dot_green" : "dot_amber", "drawable"));
        tvServiceStatus.setText(owner
            ? "Servicio: device owner (instalación desatendida)"
            : "Servicio: modo manual");
        tvServiceStatus.setTextColor(getColorRes(owner ? "success" : "warning"));

        if (chipServicesStatus != null) {
            if (access && admin && owner) {
                chipServicesStatus.setText("CONFIGURADO");
                chipServicesStatus.setBackgroundResource(getResId("chip_online", "drawable"));
                chipServicesStatus.setTextColor(getColorRes("chip_online_text"));
            } else if (!admin) {
                chipServicesStatus.setText("ATENCIÓN");
                chipServicesStatus.setBackgroundResource(getResId("chip_offline", "drawable"));
                chipServicesStatus.setTextColor(getColorRes("chip_offline_text"));
            } else {
                chipServicesStatus.setText("PENDIENTE");
                chipServicesStatus.setBackgroundResource(getResId("chip_warn", "drawable"));
                chipServicesStatus.setTextColor(getColorRes("chip_warn_text"));
            }
        }
    }

    private boolean isAccessibilityEnabled() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.view.accessibility.AccessibilityManager am =
                    (android.view.accessibility.AccessibilityManager)
                        getSystemService(Context.ACCESSIBILITY_SERVICE);
                if (am != null) {
                    java.util.List<android.accessibilityservice.AccessibilityServiceInfo> list =
                        am.getEnabledAccessibilityServiceList(
                            android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                    for (android.accessibilityservice.AccessibilityServiceInfo info : list) {
                        if (info.getResolveInfo() != null
                            && info.getResolveInfo().serviceInfo != null
                            && getPackageName().equals(
                                info.getResolveInfo().serviceInfo.packageName)) {
                            return true;
                        }
                    }
                }
            }
            String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isAdminActive() {
        DevicePolicyManager dpm = (DevicePolicyManager)
            getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm == null) return false;
        try {
            return dpm.isAdminActive(new ComponentName(this, DeviceAdminReceiver.class));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isDeviceOwner() {
        DevicePolicyManager dpm = (DevicePolicyManager)
            getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager)
            getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        try {
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    // ── Acciones ───────────────────────────────────────────────────

    private void setupListeners() {
        btnInstall.setOnClickListener(v -> {
            try {
                if (installing) return;
                if (isZohoInstalled()) {
                    openZohoAssist();
                    return;
                }
                startInstall();
            } catch (Exception e) {
                Toast.makeText(this, "Error al iniciar instalación: "
                    + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        if (btnReinstall != null) {
            btnReinstall.setOnClickListener(v -> {
                try {
                    if (installing) return;
                    startInstall();
                } catch (Exception e) {
                    Toast.makeText(this, "Error al iniciar reinstalación: "
                        + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }

        btnUpdate.setOnClickListener(v -> {
            try {
                btnUpdate.setEnabled(false);
                btnUpdate.setText("Buscando...");
                checkForUpdates();
            } catch (Exception e) {
                btnUpdate.setEnabled(true);
                Toast.makeText(this, "Error al buscar actualizaciones: "
                    + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        btnDashboard.setOnClickListener(v -> {
            try {
                startActivity(new Intent(this, DeviceDashboardActivity.class));
            } catch (Exception e) {
                Toast.makeText(this, "Error abriendo Dashboard",
                    Toast.LENGTH_SHORT).show();
            }
        });

        btnHealth.setOnClickListener(v -> {
            try {
                showHealthReport();
            } catch (Exception e) {
                Toast.makeText(this, "Error al generar reporte",
                    Toast.LENGTH_SHORT).show();
            }
        });

        btnReboot.setOnClickListener(v -> {
            try {
                requestReboot();
            } catch (Exception e) {
                Toast.makeText(this, "Error al solicitar reinicio",
                    Toast.LENGTH_SHORT).show();
            }
        });

        if (btnEnableAccessibility != null) {
            btnEnableAccessibility.setOnClickListener(v -> {
                try {
                    openAccessibilitySettings();
                } catch (Exception e) {
                    Toast.makeText(this, "Error abriendo Accesibilidad",
                        Toast.LENGTH_SHORT).show();
                }
            });
        }
        if (btnEnableAdmin != null) {
            btnEnableAdmin.setOnClickListener(v -> {
                try {
                    requestDeviceAdmin();
                } catch (Exception e) {
                    Toast.makeText(this, "Error solicitando Admin",
                        Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    // ── Instalación de Zoho Assist ─────────────────────────────────

    private void startInstall() {
        installing = true;
        btnInstall.setEnabled(false);
        if (btnReinstall != null) btnReinstall.setEnabled(false);
        btnInstall.setText("Instalando...");
        installProgress.setVisibility(View.VISIBLE);
        installProgress.setIndeterminate(true);
        installProgress.setProgress(0);
        tvZohoPackage.setText("Preparando paquete...");

        try {
            ZohoInstallService.start(this);
        } catch (Exception e) {
            installing = false;
            btnInstall.setEnabled(true);
            if (btnReinstall != null) btnReinstall.setEnabled(true);
            btnInstall.setText(getString(getResId("btn_install_zoho", "string")));
            installProgress.setVisibility(View.GONE);
            Toast.makeText(this, "No se pudo iniciar la instalación: "
                + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(this,
            isDeviceOwner()
                ? "Instalación desatendida iniciada"
                : "Confirma la instalación cuando Android lo pida",
            Toast.LENGTH_LONG).show();
    }

    private void onInstallProgress(Intent intent) {
        if (!installing) installing = true;

        String message = intent.getStringExtra("message");
        boolean indeterminate = intent.getBooleanExtra("indeterminate", true);
        int percent = intent.getIntExtra("percent", 0);

        if (installProgress != null) {
            installProgress.setVisibility(View.VISIBLE);
            installProgress.setIndeterminate(indeterminate);
            if (!indeterminate) installProgress.setProgress(percent);
        }

        if (btnInstall != null) {
            btnInstall.setEnabled(false);
            btnInstall.setText(indeterminate
                ? "Instalando..."
                : "Instalando... " + percent + "%");
        }
        if (btnReinstall != null) {
            btnReinstall.setEnabled(false);
        }

        if (tvZohoPackage != null && message != null) {
            tvZohoPackage.setText(message);
        }
    }

    private void onInstallFinished(Intent intent) {
        installing = false;
        if (installProgress != null) {
            installProgress.setVisibility(View.GONE);
        }
        if (btnInstall != null) btnInstall.setEnabled(true);
        if (btnReinstall != null) btnReinstall.setEnabled(true);
        resetUpdateButton();
        refreshAll();

        int status = intent.getIntExtra("status", PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra("message");
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(this, message != null ? message : "Instalación completada",
                Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, message != null ? message : "La instalación no se completó",
                Toast.LENGTH_LONG).show();
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerInstallReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(ZohoInstallService.ACTION_INSTALL_PROGRESS);
        filter.addAction(ZohoInstallService.ACTION_INSTALL_FINISHED);

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(installReceiver, filter);
        }
    }

    private void openAccessibilitySettings() {
        Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        Toast.makeText(this,
            "Activa \"Zoho TPV Manager\" en Accesibilidad",
            Toast.LENGTH_LONG).show();
    }

    private boolean isZohoInstalled() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager()
                .getPackageInfo(ZOHO_PKG, 0);
            return pi.applicationInfo != null
                && pi.applicationInfo.sourceDir != null
                && new File(pi.applicationInfo.sourceDir).isFile();
        } catch (Exception ignored) {
            return false;
        }
    }

    private void openZohoAssist() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(ZOHO_PKG);
            if (launch == null) {
                Toast.makeText(this, "No se pudo abrir Zoho Assist",
                    Toast.LENGTH_SHORT).show();
                return;
            }
            startActivity(launch);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir Zoho Assist",
                Toast.LENGTH_SHORT).show();
        }
    }

    private void requestDeviceAdmin() {
        try {
            ComponentName admin = new ComponentName(this, DeviceAdminReceiver.class);
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Necesario para la gestión remota del TPV");
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo solicitar Device Admin",
                Toast.LENGTH_SHORT).show();
        }
    }

    private void requestReboot() {
        if (isDeviceOwner()) {
            new AlertDialog.Builder(this)
                .setTitle("Reiniciar dispositivo")
                .setMessage("¿Seguro que quieres reiniciar el TPV ahora?")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Reiniciar", (d, w) -> {
                    try {
                        DevicePolicyManager dpm = (DevicePolicyManager)
                            getSystemService(Context.DEVICE_POLICY_SERVICE);
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && dpm != null) {
                            dpm.reboot(new ComponentName(this, DeviceAdminReceiver.class));
                        }
                    } catch (Exception e) {
                        Toast.makeText(this, "El sistema rechazó el reinicio",
                            Toast.LENGTH_LONG).show();
                    }
                })
                .show();
        } else {
            Toast.makeText(this,
                "Reinicio no disponible: requiere Device Owner",
                Toast.LENGTH_LONG).show();
        }
    }

    private void showHealthReport() {
        StringBuilder sb = new StringBuilder();
        boolean zoho = false;
        String zohoVer = "-";
        try {
            android.content.pm.PackageInfo pi =
                getPackageManager().getPackageInfo(ZOHO_PKG, 0);
            zoho = true;
            zohoVer = pi.versionName;
        } catch (Exception ignored) { }

        boolean access = isAccessibilityEnabled();
        boolean admin = isAdminActive();
        boolean owner = isDeviceOwner();
        boolean online = isOnline();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean batteryExempt = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());

        sb.append(ok(online)).append(" Red\n");
        sb.append(ok(zoho)).append(" Zoho Assist").append(zoho ? " " + zohoVer : "").append("\n");
        sb.append(ok(access)).append(" Accesibilidad\n");
        sb.append(ok(admin)).append(" Device Admin\n");
        sb.append(ok(owner)).append(" Device Owner\n");

        sb.append(ok(batteryExempt)).append(" Sin optimización de batería\n");

        int pending = (online ? 0 : 1) + (zoho ? 0 : 1) + (access ? 0 : 1)
            + (admin ? 0 : 1) + (owner ? 0 : 1) + (batteryExempt ? 0 : 1);

        new AlertDialog.Builder(this)
            .setTitle("Diagnóstico (" + (6 - pending) + "/6)")
            .setMessage(sb.toString().trim())
            .setPositiveButton("Cerrar", null)
            .show();

        tvServiceStatus.setText(pending == 0
            ? "Servicio: todo correcto"
            : "Servicio: " + pending + " punto(s) pendiente(s)");
        ivService.setImageResource(getResId(pending == 0 ? "dot_green" : "dot_amber",
            "drawable"));
    }

    private String ok(boolean value) {
        return value ? "[ OK ]" : "[ -- ]";
    }

    private void checkForUpdates() {
        btnUpdate.setEnabled(false);
        Toast.makeText(this, "Consultando repositorio…", Toast.LENGTH_SHORT).show();

        UpdateChecker.checkAndDownload(this, new UpdateChecker.Callback() {
            @Override public void onStatus(String message) {
                runOnUiThread(() -> tvServiceStatus.setText("Update: " + message));
            }
            @Override public void onUpdateReady(File apkFile, UpdateManifest manifest) {
                runOnUiThread(() -> {
                    btnUpdate.setEnabled(false);
                    btnUpdate.setText("Actualizando...");
                    tvServiceStatus.setText("Update: Zoho Assist " + manifest.version + " listo");
                    ZohoInstallService.start(MainActivity.this, apkFile, null);
                });
            }
            @Override public void onNoUpdate(String message) {
                runOnUiThread(() -> {
                    resetUpdateButton();
                    tvServiceStatus.setText("Update: " + message);
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                });
            }
            @Override public void onError(String message) {
                runOnUiThread(() -> {
                    resetUpdateButton();
                    tvServiceStatus.setText("Update: error");
                    Toast.makeText(MainActivity.this,
                        "Error actualizando: " + message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void resetUpdateButton() {
        if (btnUpdate == null) return;
        btnUpdate.setEnabled(true);
        btnUpdate.setText(getString(getResId("btn_check_updates", "string")));
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"},
                    REQ_NOTIFICATIONS);
            }
        }
    }

    // ── Helpers ────────────────────────────────────────────────────

    private int getResId(String name, String type) {
        int id = getResources().getIdentifier(name, type, getPackageName());
        if (id == 0) {
            Log.e(TAG, "Recurso no encontrado: " + name + " (" + type + ")");
        }
        return id;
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

    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        if (bytes < 1024L * 1024 * 1024) return (bytes / (1024 * 1024)) + " MB";
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
