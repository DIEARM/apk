package com.tpv.zoho.manager.service;

import android.accessibilityservice.AccessibilityService;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Servicio de accesibilidad del gestor TPV. Mantiene una marca de estado en
 * memoria (visible para la app) y registra los eventos de ventana relevantes,
 * que son los que permiten el control remoto durante una sesion de soporte.
 */
public class TpvAccessibilityService extends AccessibilityService {

    private static final String TAG = "TpvAccessibility";

    private static volatile boolean connected = false;

    public static boolean isConnected() {
        return connected;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        Log.i(TAG, "Servicio de accesibilidad conectado");
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        connected = false;
        Log.i(TAG, "Servicio de accesibilidad desconectado");
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "event type=" + event.getEventType()
                + " pkg=" + event.getPackageName());
        }
    }

    @Override
    public void onInterrupt() {
        Log.i(TAG, "Servicio de accesibilidad interrumpido");
    }
}
