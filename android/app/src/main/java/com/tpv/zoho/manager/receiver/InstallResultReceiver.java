package com.tpv.zoho.manager.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.widget.Toast;

import com.tpv.zoho.manager.service.ZohoInstallService;

/**
 * Recibe el resultado de PackageInstaller y avisa a la interfaz para que
 * reactive el botón y muestre el estado real.
 */
public class InstallResultReceiver extends BroadcastReceiver {

    private static final String TAG = "InstallResultReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;

        int status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE);
        String detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        boolean addon = intent.getBooleanExtra(ZohoInstallService.EXTRA_IS_ADDON, false);
        Log.i(TAG, "PackageInstaller status=" + status + " detail=" + detail);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation != null) {
                Log.i(TAG, "Abriendo confirmación de instalación");
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirmation);
            } else {
                Log.w(TAG, "Confirmación pendiente sin Intent");
            }
            return;
        }

        String message;
        if (status == PackageInstaller.STATUS_SUCCESS) {
            message = addon
                ? "Universal Add-On instalado. Activa su servicio en Ajustes > Accesibilidad."
                : "Zoho Assist instalado correctamente. Preparando Universal Add-On...";
        } else {
            message = "Error instalando Zoho Assist"
                + (detail != null && detail.trim().length() > 0 ? ": " + detail : "");
        }

        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
        ZohoInstallService.onInstallResult(context, status, message);
        if (status == PackageInstaller.STATUS_SUCCESS && !addon) {
            ZohoInstallService.startAddon(context);
        }
    }
}
