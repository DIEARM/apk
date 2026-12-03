package com.tpv.zoho.manager.receiver;

import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

import com.tpv.zoho.manager.service.ZohoInstallService;

import java.io.File;

/**
 * Al arrancar el dispositivo:
 *  - Si la app es Device Owner, reinstala Zoho Assist si falta.
 *  - Si no es Device Owner, no hace nada: Android no permite iniciar un
 *    servicio en primer plano desde segundo plano y el usuario debe pulsar
 *    "Instalar" (evita cierres en Android 12+).
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";
    private static final String ZOHO_PKG = "com.zoho.assist.agent";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
            && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) {
            return;
        }

        boolean installed = isInstalled(ctx);
        boolean owner = isDeviceOwner(ctx);
        Log.i(TAG, "BOOT_COMPLETED recibido. Zoho instalado=" + installed
            + " deviceOwner=" + owner);

        if (!installed && owner) {
            try {
                ZohoInstallService.start(ctx);
            } catch (Exception e) {
                Log.w(TAG, "No se pudo iniciar la instalación automática", e);
            }
        }
    }

    private boolean isInstalled(Context ctx) {
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager()
                .getPackageInfo(ZOHO_PKG, 0);
            return pi.applicationInfo != null
                && pi.applicationInfo.sourceDir != null
                && new File(pi.applicationInfo.sourceDir).isFile();
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean isDeviceOwner(Context ctx) {
        DevicePolicyManager dpm = (DevicePolicyManager)
            ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isDeviceOwnerApp(ctx.getPackageName());
    }
}