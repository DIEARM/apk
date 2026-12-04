package com.tpv.zoho.manager.service;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Environment;
import android.util.Log;

import com.tpv.zoho.manager.config.ConfigStore;
import com.tpv.zoho.manager.model.UpdateManifest;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Comprueba el repositorio de actualizaciones y descarga el paquete de
 * Zoho Assist en el almacenamiento privado de la aplicación.
 */
public class UpdateChecker {

    private static final String TAG = "UpdateChecker";
    private static final String PACKAGE_ZOHO_ASSIST = "com.zoho.assist.agent";
    private static final String BUNDLED_XAPK = "zoho_assist.xapk";

    public interface Callback {
        void onStatus(String message);
        void onUpdateReady(File apkFile, UpdateManifest manifest);
        void onNoUpdate(String message);
        void onError(String message);
    }

    public static void checkAndDownload(Context context, Callback callback) {
        checkAndDownload(context, ConfigStore.baseUrl(context),
            ConfigStore.channel(context), callback);
    }

    public static void checkAndDownload(
        Context context,
        String baseUrl,
        String channel,
        Callback callback
    ) {
        new Thread(() -> {
            // El paquete incluido en el APK es la fuente de verdad cuando el
            // repositorio no responde (por ejemplo, 10.0.2.2 en un emulador).
            BundledPackage bundled = readBundled(context);
            int installedCode = getInstalledVersionCode(context);
            boolean usable = isInstalledUsable(context);
            Log.i(TAG, "Comprobando: incluido=" + (bundled != null ? bundled.versionName : "no")
                + " instalado=" + installedCode + " usable=" + usable);

            if (bundled != null && (!usable || bundled.versionCode > installedCode)) {
                Log.i(TAG, "Se usará el paquete incluido (instalado usable=" + usable
                    + ", incluido=" + bundled.versionCode + ")");
                callback.onStatus("Usando paquete incluido " + bundled.versionName);
                callback.onUpdateReady(bundled.file, UpdateManifest.bundled(
                    bundled.versionName, bundled.versionCode, bundled.file.length()));
                return;
            }
            if (bundled != null && usable && bundled.versionCode == installedCode) {
                Log.i(TAG, "Zoho Assist actualizado; no se contacta con el repositorio");
                callback.onNoUpdate("Zoho Assist ya está actualizado (versión incluida "
                    + bundled.versionName + ")");
                return;
            }

            Exception last = null;
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    checkOnce(context, baseUrl, channel, callback);
                    return;
                } catch (Exception e) {
                    last = e;
                    Log.w(TAG, "Intento " + attempt + " falló: " + e.getMessage());
                    if (attempt < 2) {
                        callback.onStatus("Reintentando... (" + attempt + "/2)");
                        try { Thread.sleep(1500L); } catch (InterruptedException ignored) { }
                    }
                }
            }

            // Si el repositorio no responde pero hay un paquete válido, no se
            // muestra un error de descarga: se usa el paquete local.
            if (bundled != null && (!usable || bundled.versionCode > installedCode)) {
                Log.w(TAG, "Repositorio no disponible; se usa el paquete incluido");
                callback.onStatus("Repositorio no disponible; usando paquete incluido");
                callback.onUpdateReady(bundled.file, UpdateManifest.bundled(
                    bundled.versionName, bundled.versionCode, bundled.file.length()));
                return;
            }
            if (bundled != null) {
                Log.i(TAG, "Repositorio no disponible; se mantiene la instalación local");
                callback.onNoUpdate("No se pudo contactar con el repositorio. "
                    + "Zoho Assist sigue instalado en la versión "
                    + getInstalledVersionName(context) + ".");
                return;
            }

            callback.onError("Error tras varios intentos: "
                + (last != null && last.getMessage() != null
                    ? last.getMessage() : "desconocido"));
        }).start();
    }

    private static void checkOnce(Context context, String baseUrl, String channel,
                                  Callback callback) throws Exception {
        String manifestUrl = normalizeBase(baseUrl) + "/" + channel + "/manifest.json";
        callback.onStatus("Consultando " + manifestUrl);

        UpdateManifest manifest = UpdateManifest.fromJson(httpGet(manifestUrl));
        if (!manifest.hasDownload()) {
            callback.onNoUpdate("El repositorio no tiene APK disponible");
            return;
        }

        if (Build.VERSION.SDK_INT < manifest.minSdk) {
            callback.onError("Android SDK " + Build.VERSION.SDK_INT
                + " no cumple minSdk " + manifest.minSdk);
            return;
        }

        int installedCode = getInstalledVersionCode(context);
        if (installedCode >= manifest.versionCode) {
            callback.onNoUpdate("Zoho Assist ya está actualizado");
            return;
        }

        String apkUrl = absoluteUrl(baseUrl, manifest.getPackageUrl());
        callback.onStatus("Descargando Zoho Assist " + manifest.version);
        File apkFile = downloadPackage(context, apkUrl);

        String expectedSha256 = manifest.sha256;
        if (expectedSha256 == null || expectedSha256.trim().isEmpty()) {
            throw new IllegalStateException("El manifiesto no incluye SHA-256");
        }
        if (!expectedSha256.equalsIgnoreCase(sha256(apkFile))) {
                apkFile.delete();
                throw new IllegalStateException("SHA-256 inválido para el paquete descargado");
        }

        callback.onUpdateReady(apkFile, manifest);
    }

    /** Lee y valida el XAPK incluido en assets, copiándolo a almacenamiento interno. */
    private static BundledPackage readBundled(Context context) {
        File dir = new File(context.getFilesDir(), "packages");
        File out = new File(dir, BUNDLED_XAPK);
        try {
            if (!out.isFile() || out.length() < 1024L * 1024L) {
                if (!dir.exists() && !dir.mkdirs()) return null;
                File temp = new File(dir, BUNDLED_XAPK + ".part");
                deleteIfExists(temp);
                long copied = 0;
                try (InputStream in = context.getAssets().open(BUNDLED_XAPK);
                     FileOutputStream fos = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        fos.write(buffer, 0, read);
                        copied += read;
                    }
                    fos.flush();
                    fos.getFD().sync();
                }
                if (copied < 1024L * 1024L) {
                    deleteIfExists(temp);
                    return null;
                }
                deleteIfExists(out);
                if (!temp.renameTo(out)) {
                    deleteIfExists(temp);
                    return null;
                }
            }

            try (ZipFile zip = new ZipFile(out)) {
                ZipEntry entry = zip.getEntry("manifest.json");
                if (entry == null) return null;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) bytes.write(buffer, 0, read);
                }
                JSONObject json = new JSONObject(new String(bytes.toByteArray(), "UTF-8"));
                int versionCode = json.optInt("version_code", 0);
                String versionName = json.optString("version_name", "");
                if (versionCode <= 0) return null;
                return new BundledPackage(out, versionCode, versionName);
            }
        } catch (Exception e) {
            Log.w(TAG, "No se pudo leer el paquete incluido: " + e.getMessage());
            return null;
        }
    }

    private static boolean isInstalledUsable(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                .getPackageInfo(PACKAGE_ZOHO_ASSIST, 0);
            if (info.applicationInfo == null
                || info.applicationInfo.sourceDir == null) {
                return false;
            }
            return new File(info.applicationInfo.sourceDir).isFile();
        } catch (Exception e) {
            return false;
        }
    }

    private static String getInstalledVersionName(Context context) {
        try {
            return context.getPackageManager()
                .getPackageInfo(PACKAGE_ZOHO_ASSIST, 0).versionName;
        } catch (Exception e) {
            return "desconocida";
        }
    }

    private static void deleteIfExists(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "No se pudo borrar " + file.getAbsolutePath());
        }
    }

    private static final class BundledPackage {
        final File file;
        final int versionCode;
        final String versionName;

        BundledPackage(File file, int versionCode, String versionName) {
            this.file = file;
            this.versionCode = versionCode;
            this.versionName = versionName;
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
            new URL(urlStr).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "ZohoTPVManager/1.1");

        int code = connection.getResponseCode();
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code);
        }

        try (InputStream in = connection.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    private static File downloadPackage(Context context, String urlStr) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
            new URL(urlStr).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(120000);
        connection.setRequestProperty("User-Agent", "ZohoTPVManager/1.1");

        String fileName = isXapkUrl(urlStr) ? "zoho_assist.xapk" : "zoho_assist.apk";
        File storage = contextDownloadDir(context);
        File out = new File(storage, fileName);
        File temp = new File(storage, fileName + ".part");
        if (temp.exists() && !temp.delete()) {
            throw new IllegalStateException("No se pudo limpiar la descarga anterior");
        }

        long expected = connection.getContentLengthLong();
        long received = 0;

        try (InputStream in = connection.getInputStream();
             FileOutputStream fos = new FileOutputStream(temp)) {
            if (connection.getResponseCode() >= 400) {
                throw new IllegalStateException("HTTP " + connection.getResponseCode());
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                fos.write(buffer, 0, read);
                received += read;
            }
            fos.flush();
            fos.getFD().sync();
        } finally {
            connection.disconnect();
        }

        if (received < 1024L * 1024L) {
            temp.delete();
            throw new IllegalStateException("Descarga demasiado pequeña");
        }
        if (expected > 0 && received != expected) {
            temp.delete();
            throw new IllegalStateException("Descarga incompleta ("
                + received + "/" + expected + " bytes)");
        }
        if (!isValidPackage(temp)) {
            temp.delete();
            throw new IllegalStateException("El paquete descargado no es válido");
        }

        if (out.exists() && !out.delete()) {
            temp.delete();
            throw new IllegalStateException("No se puede reemplazar la descarga anterior");
        }
        if (!temp.renameTo(out)) {
            temp.delete();
            throw new IllegalStateException("No se pudo finalizar la descarga");
        }
        return out;
    }

    private static boolean isValidPackage(File file) {
        if (!file.isFile() || file.length() < 1024L * 1024L) return false;
        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            if (file.getName().toLowerCase().endsWith(".xapk")
                || zip.getEntry("manifest.json") != null) {
                return zip.getEntry("manifest.json") != null;
            }
            return zip.getEntry("classes.dex") != null
                && zip.getEntry("AndroidManifest.xml") != null;
        } catch (Exception e) {
            return false;
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static int getInstalledVersionCode(Context context) {
        try {
            PackageInfo pi = context.getPackageManager()
                .getPackageInfo(PACKAGE_ZOHO_ASSIST, 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static File contextDownloadDir(Context context) {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(context.getFilesDir(), "packages");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("No se puede crear el directorio de descargas");
        }
        return dir;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }

        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    private static String normalizeBase(String baseUrl) {
        if (baseUrl.endsWith("/")) return baseUrl.substring(0, baseUrl.length() - 1);
        return baseUrl;
    }

    private static boolean isXapkUrl(String url) {
        if (url == null) return false;
        String path = url;
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        int fragment = path.indexOf('#');
        if (fragment >= 0) path = path.substring(0, fragment);
        return path.toLowerCase().endsWith(".xapk");
    }

    private static String absoluteUrl(String baseUrl, String apkUrl) throws Exception {
        if (apkUrl.startsWith("http://") || apkUrl.startsWith("https://")) {
            return apkUrl;
        }
        URL base = new URL(normalizeBase(baseUrl));
        if (apkUrl.startsWith("/")) {
            return base.getProtocol() + "://" + base.getAuthority() + apkUrl;
        }
        return new URL(new URL(normalizeBase(baseUrl) + "/"), apkUrl).toString();
    }
}
