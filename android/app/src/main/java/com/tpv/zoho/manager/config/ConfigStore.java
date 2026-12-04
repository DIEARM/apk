package com.tpv.zoho.manager.config;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;

/**
 * Configuración centralizada de despliegue.
 *
 * Orden de búsqueda (de mayor a menor prioridad):
 *   1. Archivo externo del operador: /sdcard/Download/zoho_tpv_config.json
 *      (útil en Android <= 9 y en TPV con almacenamiento compartido).
 *   2. Archivo privado de la app: files/zoho_tpv_config.json
 *   3. Configuración incluida en el APK: assets/zoho_tpv_config.json
 *
 * Así el cliente puede cambiar la URL del servidor sin recompilar, pero la app
 * siempre tiene una configuración válida de respaldo.
 */
public final class ConfigStore {

    private static final String TAG = "ConfigStore";
    public static final String CONFIG_FILENAME = "zoho_tpv_config.json";

    private static final String DEFAULT_BASE_URL = "https://updates.example.com/zoho";
    private static final String DEFAULT_CHANNEL = "stable";
    private static final String DEFAULT_PACKAGE_URL =
        DEFAULT_BASE_URL + "/" + DEFAULT_CHANNEL + "/zoho_assist.xapk";

    private static JSONObject cached;

    private ConfigStore() { }

    public static synchronized JSONObject get(Context context) {
        if (cached != null) return cached;

        File[] overrides = {
            new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS), CONFIG_FILENAME),
            new File(context.getFilesDir(), CONFIG_FILENAME)
        };
        for (File file : overrides) {
            JSONObject json = readFile(file);
            if (json != null) {
                cached = json;
                Log.i(TAG, "Config cargada desde " + file.getAbsolutePath());
                return cached;
            }
        }

        JSONObject asset = readAsset(context);
        if (asset != null) {
            cached = asset;
            Log.i(TAG, "Config cargada desde assets/" + CONFIG_FILENAME);
        }
        return cached;
    }

    public static void reset() {
        cached = null;
    }

    private static JSONObject readFile(File file) {
        if (file == null || !file.isFile() || file.length() <= 0) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] data = readAll(in);
            if (data.length == 0) return null;
            return new JSONObject(new String(data, "UTF-8"));
        } catch (Exception e) {
            Log.w(TAG, "No se pudo leer " + file.getAbsolutePath() + ": " + e.getMessage());
            return null;
        } finally {
            close(in);
        }
    }

    private static JSONObject readAsset(Context context) {
        InputStream in = null;
        try {
            in = context.getAssets().open(CONFIG_FILENAME);
            byte[] data = readAll(in);
            if (data.length == 0) return null;
            return new JSONObject(new String(data, "UTF-8"));
        } catch (Exception e) {
            Log.w(TAG, "No hay config en assets: " + e.getMessage());
            return null;
        } finally {
            close(in);
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void close(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Exception ignored) { }
    }

    /** URL de descarga de Zoho Assist (XAPK o APK). */
    public static String packageUrl(Context context) {
        JSONObject root = get(context);
        if (root != null) {
            JSONObject zoho = root.optJSONObject("zoho_assist");
            if (zoho != null) {
                String direct = trimmed(zoho.optString("apk_download_url", ""));
                if (direct.length() > 0) return direct;
                String xapk = trimmed(zoho.optString("xapk_download_url", ""));
                if (xapk.length() > 0) return xapk;
            }

            String fromRepo = packageUrlFromRepository(root);
            if (fromRepo.length() > 0) return fromRepo;
        }
        return DEFAULT_PACKAGE_URL;
    }

    private static String packageUrlFromRepository(JSONObject root) {
        JSONObject repo = root.optJSONObject("update_repository");
        if (repo == null) return "";
        String base = trimmed(repo.optString("base_url", ""));
        if (base.length() == 0) return "";
        String channel = trimmed(repo.optString("channel", DEFAULT_CHANNEL));
        if (channel.length() == 0) channel = DEFAULT_CHANNEL;
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + "/" + channel + "/zoho_assist.xapk";
    }

    public static String baseUrl(Context context) {
        JSONObject root = get(context);
        if (root != null) {
            JSONObject repo = root.optJSONObject("update_repository");
            if (repo != null) {
                String base = trimmed(repo.optString("base_url", ""));
                if (base.length() > 0) return base;
            }
        }
        return DEFAULT_BASE_URL;
    }

    public static String channel(Context context) {
        JSONObject root = get(context);
        if (root != null) {
            JSONObject repo = root.optJSONObject("update_repository");
            if (repo != null) {
                String channel = trimmed(repo.optString("channel", DEFAULT_CHANNEL));
                if (channel.length() > 0) return channel;
            }
        }
        return DEFAULT_CHANNEL;
    }

    public static String defaultValue() {
        return DEFAULT_PACKAGE_URL;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
