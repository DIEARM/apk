package com.tpv.zoho.manager.receiver;

import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

/**
 * Reacciona a la instalación/actualización de Zoho Assist.
 *
 * Como Device Owner concede permisos automáticamente. La accesibilidad y el
 * administrador del dispositivo siguen requiriendo confirmación del usuario:
 * Android no permite activarlos por código desde una APK normal.
 */
public class PackageEventReceiver extends BroadcastReceiver {

    private static final String TAG = "PackageEventReceiver";
    private static final String ZOHO_PKG = "com.zoho.assist.agent";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String pkg = getPackageName(intent);
        if (pkg == null || !pkg.equals(ZOHO_PKG)) return;

        String action = intent.getAction();
        if (Intent.ACTION_PACKAGE_ADDED.equals(action)) {
            toast(ctx, "Zoho Assist instalado. Configurando permisos...");
            configureAfterInstall(ctx);
        } else if (Intent.ACTION_PACKAGE_REPLACED.equals(action)) {
            toast(ctx, "Zoho Assist actualizado. Reconfigurando...");
            configureAfterInstall(ctx);
        } else if (Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
            toast(ctx, "Zoho Assist desinstalado");
        }
    }

    private void configureAfterInstall(Context ctx) {
        DevicePolicyManager dpm = (DevicePolicyManager)
            ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm != null && dpm.isDeviceOwnerApp(ctx.getPackageName())) {
            grantPermissionsAsDeviceOwner(ctx, dpm);
        }
        Log.i(TAG, "Configuración post-instalación completada");
    }

    private void grantPermissionsAsDeviceOwner(Context ctx, DevicePolicyManager dpm) {
        ComponentName admin = new ComponentName(ctx.getPackageName(),
            "com.tpv.zoho.manager.receiver.DeviceAdminReceiver");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                dpm.setPermissionPolicy(admin,
                    DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT);
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo aplicar la política de permisos: " + e.getMessage());
        }
    }

    private String getPackageName(Intent intent) {
        Uri data = intent.getData();
        if (data != null) {
            String pkg = data.getSchemeSpecificPart();
            if (pkg != null) return pkg;
        }
        return intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
    }

    private void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }
}