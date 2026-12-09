package com.tpv.zoho.manager.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.tpv.zoho.manager.ui.MainActivity;
import com.tpv.zoho.manager.config.ConfigStore;
import com.tpv.zoho.manager.receiver.InstallResultReceiver;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Instala Zoho Assist desde el servidor de actualizaciones o desde un paquete
 * local, mostrando progreso real en la notificación y en la interfaz.
 *
 * Flujo:
 *   localizar/descargar -> validar -> extraer splits compatibles -> PackageInstaller
 *
 * El servicio permanece en primer plano hasta que InstallResultReceiver recibe
 * el resultado (o hasta que expira el tiempo de espera), para que el usuario
 * vea el progreso y la app no parezca bloqueada.
 */
public class ZohoInstallService extends Service {

    private static final String TAG = "ZohoInstallService";

    public static final String ACTION_INSTALL = "com.tpv.zoho.manager.INSTALL_ZOHO";
    public static final String ACTION_INSTALL_ADDON = "com.tpv.zoho.manager.INSTALL_ZOHO_ADDON";
    public static final String ACTION_INSTALL_PROGRESS = "com.tpv.zoho.manager.INSTALL_PROGRESS";
    public static final String ACTION_INSTALL_FINISHED = "com.tpv.zoho.manager.INSTALL_FINISHED";

    private static final String EXTRA_APK_PATH = "apk_path";
    private static final String EXTRA_APK_URL = "apk_url";
    public static final String EXTRA_IS_ADDON = "is_zoho_addon";

    private static final String XAPK_FILENAME = "zoho_assist.xapk";
    private static final String APK_FILENAME = "zoho_assist.apk";
    private static final String BUNDLED_XAPK = "zoho_assist.xapk";
    private static final String ADDON_PACKAGE = "com.zoho.remoteplugin.universal";
    private static final String SOURCE_FILENAME = ".package_source";

    private static final String CHANNEL_ID = "zoho_install";
    private static final int NOTIFICATION_ID = 1001;
    private static final long INSTALL_TIMEOUT_MS = 2 * 60 * 1000L;

    private NotificationManager notificationManager;
    private ExecutorService executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean finished = new AtomicBoolean(false);
    private volatile boolean foregroundReady = false;

    private Runnable timeoutRunnable;

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        createChannel();
        executor = Executors.newSingleThreadExecutor();
        try {
            startForeground(NOTIFICATION_ID,
                buildNotification("Preparando instalación de Zoho Assist", 0, 0, true));
            foregroundReady = true;
        } catch (Exception e) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", e);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || (!ACTION_INSTALL.equals(intent.getAction())
            && !ACTION_INSTALL_ADDON.equals(intent.getAction()))) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!foregroundReady) {
            Log.w(TAG, "Servicio sin primer plano; no se inicia la instalación");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!running.compareAndSet(false, true)) {
            Log.i(TAG, "Instalación ya en curso; se ignora la nueva petición");
            return START_NOT_STICKY;
        }

        if (ACTION_INSTALL_ADDON.equals(intent.getAction())) {
            executor.execute(this::runAddonInstall);
        } else {
            final String packagePath = intent.getStringExtra(EXTRA_APK_PATH);
            final String packageUrl = intent.getStringExtra(EXTRA_APK_URL);
            executor.execute(() -> runInstall(packagePath, packageUrl));
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (executor != null) executor.shutdownNow();
        stopForeground(true);
        if (notificationManager != null) {
            notificationManager.cancelAll();
            Log.i(TAG, "onDestroy: notificaciones canceladas");
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ── Flujo principal ───────────────────────────────────────────

    private void runInstall(String packagePath, String packageUrl) {
        try {
            // Deja preparados los dos paquetes desde la pulsación inicial. El Add-On
            // se instalará después de Zoho Assist, cuando Android haya confirmado
            // correctamente la instalación de la aplicación principal.
            progress("Preparando Zoho Assist y Universal Add-On...", 0, true);
            prepareAddonPackageSet();

            progress("Buscando paquete de Zoho Assist...", 0, true);

            File packageFile = locateOrDownload(packagePath, packageUrl);
            if (packageFile == null) {
                fail("No se pudo obtener Zoho Assist. Revisa la conexión o el servidor.");
                return;
            }

            if (isXapk(packageFile)) {
                progress("Preparando paquete XAPK...", 0, true);
                installXapk(packageFile);
            } else if (isDeviceOwner()) {
                progress("Instalando actualización...", 0, true);
                installPackageSet(Collections.singletonList(packageFile), true);
            } else {
                progress("Instalando actualización...", 0, true);
                installPackageSet(Collections.singletonList(packageFile), false);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error durante la instalación", t);
            fail(mensaje(t));
        }
    }

    private void runAddonInstall() {
        try {
            progress("Preparando Zoho Assist Universal Add-On...", 0, true);
            List<File> files = prepareAddonPackageSet();
            android.content.pm.PackageInfo info = getPackageManager().getPackageArchiveInfo(
                files.get(0).getAbsolutePath(), 0);
            try {
                android.content.pm.PackageInfo installed = getPackageManager()
                    .getPackageInfo(ADDON_PACKAGE, 0);
                if (installed.versionCode >= info.versionCode) {
                    finishWith(PackageInstaller.STATUS_SUCCESS,
                        "Zoho Assist Universal Add-On ya está instalado y actualizado.");
                    return;
                }
            } catch (PackageManager.NameNotFoundException ignored) { }
            installPackageSet(files, isDeviceOwner(), true);
        } catch (Throwable t) {
            Log.e(TAG, "No se pudo instalar Zoho Assist Universal Add-On", t);
            fail("No se pudo instalar Zoho Assist Universal Add-On: " + mensaje(t));
        }
    }

    /** Extrae y valida los APK del Add-On al comenzar la operación principal. */
    private List<File> prepareAddonPackageSet() throws Exception {
        File dir = new File(getCacheDir(), "zoho_universal_addon");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IllegalStateException("No se pudo crear la carpeta del complemento");
        }
        String[] assets = {
            "zoho_universal_addon.apk",
            "zoho_universal_addon_config_es.apk",
            "zoho_universal_addon_config_xxhdpi.apk"
        };
        String[] installNames = {"base.apk", "config.es.apk", "config.xxhdpi.apk"};
        List<File> files = new ArrayList<>();
        for (int i = 0; i < assets.length; i++) {
            File out = new File(dir, installNames[i]);
            if (!out.isFile() || out.length() == 0) {
                File temp = new File(dir, installNames[i] + ".part");
                try (InputStream in = getAssets().open(assets[i]);
                     FileOutputStream fos = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[32 * 1024];
                    int count;
                    while ((count = in.read(buffer)) != -1) fos.write(buffer, 0, count);
                    fos.getFD().sync();
                }
                if (!temp.renameTo(out)) {
                    deleteIfExists(temp);
                    throw new IllegalStateException("No se pudo preparar " + installNames[i]);
                }
            }
            files.add(out);
        }
        android.content.pm.PackageInfo info = getPackageManager()
            .getPackageArchiveInfo(files.get(0).getAbsolutePath(), 0);
        if (info == null || !ADDON_PACKAGE.equals(info.packageName)) {
            throw new IllegalStateException("El complemento incluido no es válido");
        }
        return files;
    }

    private String mensaje(Throwable t) {
        String msg = t.getMessage();
        return (msg == null || msg.trim().length() == 0) ? t.toString() : msg;
    }

    // ── Localización / descarga ───────────────────────────────────

    private File locateOrDownload(String packagePath, String packageUrl) {
        if (packagePath != null && packagePath.trim().length() > 0) {
            File explicit = new File(packagePath);
            if (isValidPackage(explicit)) return explicit;
            Log.w(TAG, "Paquete explícito no válido: " + packagePath);
        }

        // El APK de entrega incluye Zoho Assist. Así el cliente no necesita
        // configurar servidor, ni descargar nada aparte, ni tener red.
        File bundled = prepareBundledPackage();
        if (bundled != null) {
            Log.i(TAG, "Usando XAPK incluido en la app: " + bundled.getAbsolutePath());
            progress("Paquete incluido listo. Preparando...", 0, true);
            return bundled;
        }

        String url = (packageUrl != null && isHttpUrl(packageUrl))
            ? packageUrl.trim()
            : ConfigStore.packageUrl(this);

        File cached = findCachedPackage(url);
        if (cached != null) {
            Log.i(TAG, "Usando paquete en caché: " + cached.getAbsolutePath());
            progress("Paquete local listo. Preparando...", 0, true);
            return cached;
        }

        Log.i(TAG, "Descargando desde " + url);
        return download(url);
    }

    /** Copia el XAPK incluido en assets a almacenamiento interno y lo valida. */
    private File prepareBundledPackage() {
        File dir = new File(getFilesDir(), "packages");
        if (!dir.exists() && !dir.mkdirs()) return null;

        File out = new File(dir, BUNDLED_XAPK);
        try {
            long assetLength = -1;
            try (AssetFileDescriptor fd = getAssets().openFd(BUNDLED_XAPK)) {
                assetLength = fd.getLength();
            } catch (Exception ignored) { }

            if (out.isFile() && out.length() > 1024L * 1024L
                && (assetLength <= 0 || out.length() == assetLength)
                && isValidPackage(out)) {
                return out;
            }

            File temp = new File(dir, BUNDLED_XAPK + ".part");
            deleteIfExists(temp);

            long copied = 0;
            try (InputStream in = getAssets().open(BUNDLED_XAPK);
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

            if (!isValidPackage(temp)) {
                deleteIfExists(temp);
                Log.w(TAG, "El XAPK incluido no es válido");
                return null;
            }

            deleteIfExists(out);
            if (!temp.renameTo(out)) {
                deleteIfExists(temp);
                return null;
            }
            Log.i(TAG, "XAPK incluido preparado: " + copied + " bytes");
            return out;
        } catch (Exception e) {
            Log.w(TAG, "No se pudo preparar el XAPK incluido: " + e.getMessage());
            return null;
        }
    }

    private File findCachedPackage(String url) {
        File dir = getPackageStorageDir();
        File xapk = new File(dir, XAPK_FILENAME);
        File apk = new File(dir, APK_FILENAME);
        File candidate = isValidPackage(xapk) ? xapk : (isValidPackage(apk) ? apk : null);
        if (candidate == null) {
            deleteIfExists(xapk);
            deleteIfExists(apk);
            return null;
        }

        File source = new File(dir, SOURCE_FILENAME);
        String cachedUrl = readText(source);
        if (cachedUrl == null || !cachedUrl.equalsIgnoreCase(url)) {
            Log.i(TAG, "La caché pertenece a otra URL; se descargará de nuevo");
            deleteIfExists(candidate);
            deleteIfExists(source);
            return null;
        }
        return candidate;
    }

    private File download(String urlStr) {
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                return downloadOnce(urlStr, attempt);
            } catch (Exception e) {
                last = e;
                Log.w(TAG, "Intento " + attempt + " de descarga falló: " + e.getMessage());
                progress("Reintentando descarga (" + attempt + "/3)...", 0, true);
                try { Thread.sleep(1500L * attempt); } catch (InterruptedException ignored) { }
            }
        }
        throw new IllegalStateException("No se pudo descargar el paquete: " + mensaje(last));
    }

    private File downloadOnce(String urlStr, int attempt) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = openWithRedirects(urlStr);
            int code = connection.getResponseCode();
            if (code >= 400) {
                throw new IllegalStateException("El servidor respondió HTTP " + code);
            }

            long expected = connection.getContentLengthLong();
            String fileName = isXapkUrl(urlStr) ? XAPK_FILENAME : APK_FILENAME;

            File dir = getPackageStorageDir();
            File out = new File(dir, fileName);
            File temp = new File(dir, fileName + ".part");
            deleteIfExists(temp);

            progress("Descargando Zoho Assist (intento " + attempt + ")...",
                0, expected <= 0);

            long received = 0;
            long lastUpdate = 0;
            try (InputStream in = connection.getInputStream();
                 FileOutputStream fos = new FileOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                    received += read;

                    long now = System.currentTimeMillis();
                    if (expected > 0 && (now - lastUpdate > 400 || received == expected)) {
                        lastUpdate = now;
                        int percent = (int) Math.min(100, received * 100 / expected);
                        progress("Descargando Zoho Assist " + percent + "%", percent, false);
                    }
                }
                fos.flush();
                fos.getFD().sync();
            }

            if (received < 1024L * 1024L) {
                throw new IllegalStateException("Descarga demasiado pequeña (" + received + " bytes)");
            }
            if (expected > 0 && received != expected) {
                throw new IllegalStateException("Descarga incompleta (" + received + "/" + expected + ")");
            }

            if (!isValidPackage(temp)) {
                throw new IllegalStateException("El paquete descargado no es válido");
            }

            deleteIfExists(out);
            if (!temp.renameTo(out)) {
                throw new IllegalStateException("No se pudo finalizar la descarga");
            }
            writeText(new File(dir, SOURCE_FILENAME), urlStr);

            Log.i(TAG, "Descarga completada: " + out.getAbsolutePath()
                + " bytes=" + out.length());
            progress("Descarga completada", 100, false);
            return out;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private HttpURLConnection openConnection(String urlStr) throws Exception {
        HttpURLConnection connection =
            (HttpURLConnection) new URL(urlStr).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(60000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "ZohoTPVManager/1.1");
        connection.setRequestProperty("Accept", "application/octet-stream,*/*");
        return connection;
    }

    /** Sigue redirecciones http/https que HttpURLConnection no cruza por sí solo. */
    private HttpURLConnection openWithRedirects(String urlStr) throws Exception {
        String current = urlStr;
        for (int i = 0; i < 5; i++) {
            HttpURLConnection connection = openConnection(current);
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.trim().length() == 0) {
                    throw new IllegalStateException("Redirección sin Location");
                }
                current = new URL(new URL(current), location.trim()).toString();
                continue;
            }
            return connection;
        }
        throw new IllegalStateException("Demasiadas redirecciones");
    }

    // ── Validación ───────────────────────────────────────────────

    private boolean isValidPackage(File file) {
        if (file == null || !file.isFile() || file.length() < 1024L * 1024L) return false;

        ZipFile zip = null;
        try {
            zip = new ZipFile(file);
            if (file.getName().toLowerCase().endsWith(".xapk")
                || zip.getEntry("manifest.json") != null) {
                return validateXapk(zip);
            }
            return zip.getEntry("classes.dex") != null
                && zip.getEntry("AndroidManifest.xml") != null;
        } catch (Exception e) {
            Log.w(TAG, "Paquete inválido " + file.getName() + ": " + e.getMessage());
            return false;
        } finally {
            close(zip);
        }
    }

    private boolean validateXapk(ZipFile zip) throws Exception {
        ZipEntry manifestEntry = zip.getEntry("manifest.json");
        if (manifestEntry == null) return false;

        String json = readEntry(zip, manifestEntry);
        JSONObject manifest = new JSONObject(json);
        String pkg = manifest.optString("package_name", "");
        if (!"com.zoho.assist.agent".equals(pkg)) {
            Log.w(TAG, "XAPK de otro paquete: " + pkg);
            return false;
        }

        boolean hasApk = false;
        for (ZipEntry entry : Collections.list(zip.entries())) {
            String name = new File(entry.getName()).getName();
            if (!entry.isDirectory() && name.toLowerCase().endsWith(".apk")) {
                hasApk = true;
                break;
            }
        }
        return hasApk;
    }

    private String readEntry(ZipFile zip, ZipEntry entry) throws Exception {
        try (InputStream in = zip.getInputStream(entry)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        }
    }

    // ── XAPK ─────────────────────────────────────────────────────

    private void installXapk(File xapkFile) throws Exception {
        List<File> apks = extractXapk(xapkFile);
        if (apks.isEmpty()) {
            throw new IllegalStateException("El XAPK no contiene APKs");
        }

        List<File> compatible = filterCompatibleSplits(apks);
        if (!containsBaseApk(compatible)) {
            throw new IllegalStateException("XAPK incompatible: falta el APK base");
        }

        Log.i(TAG, "XAPK: " + apks.size() + " APKs, instalando " + compatible.size());
        for (File apk : compatible) {
            Log.i(TAG, "  - " + apk.getName() + " (" + apk.length() + " bytes)");
        }

        installPackageSet(compatible, isDeviceOwner());
    }

    private List<File> extractXapk(File xapkFile) throws Exception {
        File outDir = new File(getCacheDir(), "zoho_assist_xapk");
        deleteRecursive(outDir);
        if (!outDir.mkdirs() && !outDir.isDirectory()) {
            throw new IllegalStateException("No se pudo crear la carpeta temporal");
        }

        List<File> apks = new ArrayList<>();
        long totalBytes = 0;
        try (ZipFile zip = new ZipFile(xapkFile)) {
            List<? extends ZipEntry> entries =
                Collections.list(zip.entries());
            Collections.sort(entries, new Comparator<ZipEntry>() {
                @Override
                public int compare(ZipEntry a, ZipEntry b) {
                    return getInstallOrder(a.getName()) - getInstallOrder(b.getName());
                }
            });

            byte[] buffer = new byte[64 * 1024];
            for (ZipEntry entry : entries) {
                if (entry.isDirectory()) continue;

                String name = new File(entry.getName()).getName();
                if (!name.toLowerCase().endsWith(".apk")) continue;

                File out = new File(outDir, name);
                if (out.exists()) continue;

                totalBytes += entry.getSize();
                if (totalBytes > 500L * 1024L * 1024L) {
                    throw new IllegalStateException("XAPK demasiado grande");
                }

                try (InputStream in = zip.getInputStream(entry);
                     FileOutputStream fos = new FileOutputStream(out)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) fos.write(buffer, 0, read);
                }
                apks.add(out);
                Log.i(TAG, "Extraído " + name + " bytes=" + out.length());
            }
        }
        return apks;
    }

    private List<File> filterCompatibleSplits(List<File> apks) {
        File base = null;
        File bestAbi = null;
        int bestAbiRank = Integer.MAX_VALUE;
        File bestDensity = null;
        int bestDensityDiff = Integer.MAX_VALUE;
        List<File> languages = new ArrayList<>();

        for (File apk : apks) {
            String name = apk.getName();

            if (isBaseApkName(name)) {
                if (base == null) base = apk;
            } else if (isAbiSplit(name)) {
                int rank = abiRank(name);
                if (rank < bestAbiRank) {
                    bestAbiRank = rank;
                    bestAbi = apk;
                }
            } else if (isDensitySplit(name)) {
                int diff = densityRank(name);
                if (diff < bestDensityDiff) {
                    bestDensityDiff = diff;
                    bestDensity = apk;
                }
            } else if (isPreferredLanguageSplit(name)) {
                languages.add(apk);
            }
        }

        List<File> compatible = new ArrayList<>();
        if (base != null) compatible.add(base);
        if (bestAbi != null && bestAbiRank < Integer.MAX_VALUE) compatible.add(bestAbi);
        if (bestDensity != null && bestDensityDiff < Integer.MAX_VALUE) {
            compatible.add(bestDensity);
        }
        compatible.addAll(languages);

        if (compatible.isEmpty() && !apks.isEmpty()) {
            // Último recurso: intentar con el primer APK disponible.
            compatible.add(apks.get(0));
        }
        return compatible;
    }

    private boolean containsBaseApk(List<File> apks) {
        for (File apk : apks) {
            if (isBaseApkName(apk.getName())) return true;
        }
        return false;
    }

    private boolean isBaseApkName(String name) {
        return "base.apk".equals(name)
            || "com.zoho.assist.agent.apk".equals(name);
    }

    private boolean isAbiSplit(String name) {
        return name.contains("config.arm64_v8a")
            || name.contains("config.armeabi_v7a")
            || name.contains("config.x86_64")
            || name.contains("config.x86");
    }

    private int abiRank(String name) {
        String[] abis = Build.SUPPORTED_ABIS;
        for (int i = 0; i < abis.length; i++) {
            String expected = "config." + abis[i].replace('-', '_') + ".apk";
            if (name.equals(expected)) return i;
        }
        return Integer.MAX_VALUE;
    }

    private boolean isDensitySplit(String name) {
        return name.contains("config.ldpi")
            || name.contains("config.mdpi")
            || name.contains("config.hdpi")
            || name.contains("config.xhdpi")
            || name.contains("config.xxhdpi")
            || name.contains("config.xxxhdpi")
            || name.contains("config.tvdpi");
    }

    private int densityRank(String name) {
        int dpi = getResources().getDisplayMetrics().densityDpi;
        if (name.contains("config.mdpi")) return Math.abs(dpi - 160);
        if (name.contains("config.hdpi")) return Math.abs(dpi - 240);
        if (name.contains("config.xhdpi")) return Math.abs(dpi - 320);
        if (name.contains("config.xxhdpi")) return Math.abs(dpi - 480);
        if (name.contains("config.xxxhdpi")) return Math.abs(dpi - 640);
        if (name.contains("config.tvdpi")) return Math.abs(dpi - 213);
        if (name.contains("config.ldpi")) return Math.abs(dpi - 120);
        return Integer.MAX_VALUE;
    }

    private boolean isPreferredLanguageSplit(String name) {
        return name.contains("config.es") || name.contains("config.en");
    }

    private int getInstallOrder(String name) {
        if (name.endsWith("com.zoho.assist.agent.apk")) return 0;
        if (name.endsWith("base.apk")) return 0;
        if (name.contains("config.x86_64")) return 1;
        if (name.contains("config.x86")) return 1;
        if (name.contains("config.arm64_v8a")) return 1;
        if (name.contains("config.armeabi_v7a")) return 1;
        if (name.contains("config.es")) return 2;
        if (name.contains("config.en")) return 3;
        if (name.contains("config.mdpi")) return 4;
        return 10;
    }

    // ── Instalación ──────────────────────────────────────────────

    private void installPackageSet(List<File> apkFiles, boolean unattended) {
        installPackageSet(apkFiles, unattended, false);
    }

    private void installPackageSet(List<File> apkFiles, boolean unattended, boolean addon) {
        try {
            if (apkFiles == null || apkFiles.isEmpty()) {
                throw new IllegalArgumentException("No hay APKs compatibles para instalar");
            }

            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                params.setInstallReason(PackageManager.INSTALL_REASON_POLICY);
            }

            if (unattended && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(
                    PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }

            int sessionId = installer.createSession(params);
            Log.i(TAG, "PackageInstaller session=" + sessionId
                + " files=" + apkFiles.size());

            PackageInstaller.Session session = installer.openSession(sessionId);
            byte[] buffer = new byte[64 * 1024];
            int index = 0;
            try {
                for (File apk : apkFiles) {
                    index++;
                    progress("Instalando " + index + "/" + apkFiles.size()
                        + ": " + apk.getName(), 0, true);
                    Log.i(TAG, "Escribiendo " + apk.getName()
                        + " (" + apk.length() + " bytes)");

                    try (OutputStream out = session.openWrite(
                        getSessionApkName(apk), 0, apk.length());
                         FileInputStream in = new FileInputStream(apk)) {
                        int read;
                        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                        session.fsync(out);
                    }
                }

                Intent confirm = new Intent(this, InstallResultReceiver.class);
                confirm.setAction("com.tpv.zoho.manager.INSTALL_DONE");
                confirm.putExtra(EXTRA_IS_ADDON, addon);
                int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    pendingFlags |= PendingIntent.FLAG_MUTABLE;
                }

                PendingIntent pendingIntent = PendingIntent.getBroadcast(
                    this, sessionId, confirm, pendingFlags);
                session.commit(pendingIntent.getIntentSender());
                Log.i(TAG, "Commit enviado; esperando resultado de Android");
            } finally {
                session.close();
            }

            progress(unattended
                ? "Instalando en segundo plano..."
                : "Confirma la instalación en la ventana de Android...", 0, true);

            scheduleTimeout();
        } catch (Exception e) {
            Log.e(TAG, "Error al instalar el paquete", e);
            fail("No se pudo instalar Zoho Assist: " + mensaje(e));
        }
    }

    private String getSessionApkName(File apk) {
        String name = apk.getName();
        if ("com.zoho.assist.agent.apk".equals(name)) return "base.apk";
        if (name.startsWith("config.") && name.endsWith(".apk")) {
            return "split_" + name;
        }
        return name.endsWith(".apk") ? name : name + ".apk";
    }

    private void normalInstall(File apkFile) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Uri uri;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                uri = com.tpv.zoho.manager.utils.ApkFileProvider.getUriForFile(this, apkFile);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                uri = Uri.fromFile(apkFile);
            }

            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            startActivity(intent);
            scheduleTimeout();
        } catch (Exception e) {
            fail("No se pudo abrir el instalador: " + mensaje(e));
        }
    }

    // ── Progreso / notificación ─────────────────────────────────

    private void progress(String text, int percent, boolean indeterminate) {
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_ID,
                buildNotification(text, 100, percent, indeterminate));
        }

        Intent intent = new Intent(ACTION_INSTALL_PROGRESS);
        intent.putExtra("message", text);
        intent.putExtra("percent", percent);
        intent.putExtra("indeterminate", indeterminate);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);
    }

    private Notification buildNotification(String text, int max, int progress,
                                           boolean indeterminate) {
        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);

        int icon = getResources().getIdentifier("ic_notify", "drawable", getPackageName());
        if (icon == 0) icon = android.R.drawable.stat_sys_download;

        builder.setSmallIcon(icon)
            .setContentTitle("Zoho TPV Manager")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(Math.max(max, 1), progress, indeterminate);

        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        builder.setContentIntent(PendingIntent.getActivity(this, 0, open, flags));

        return builder.build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Instalación de Zoho Assist",
                NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Progreso de descarga e instalación");
            channel.setShowBadge(false);
            notificationManager.createNotificationChannel(channel);
        }
    }

    // ── Fin de la instalación ───────────────────────────────────

    private void scheduleTimeout() {
        if (finished.get()) return;
        mainHandler.removeCallbacks(timeoutRunnable);
        timeoutRunnable = () -> {
            if (finished.compareAndSet(false, true)) {
                Log.w(TAG, "Tiempo de espera de instalación agotado");
                finishWith(PackageInstaller.STATUS_FAILURE,
                    "Tiempo de espera agotado. Revisa la confirmación de Android.");
            }
        };
        mainHandler.postDelayed(timeoutRunnable, INSTALL_TIMEOUT_MS);
    }

    /** Llamado por InstallResultReceiver cuando Android responde. */
    public static void onInstallResult(Context context, int status, String message) {
        Log.i(TAG, "onInstallResult status=" + status + " msg=" + message);
        NotificationManager nm = (NotificationManager)
            context.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID);
            nm.cancelAll();
        }

        Intent intent = new Intent(ACTION_INSTALL_FINISHED);
        intent.putExtra("status", status);
        intent.putExtra("message", message);
        intent.setPackage(context.getPackageName());
        context.sendBroadcast(intent);
        context.stopService(new Intent(context, ZohoInstallService.class));

        if (nm != null) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                Log.i(TAG, "Cancelación diferida de notificaciones");
                nm.cancelAll();
            }, 800);
        }
    }

    private void fail(String message) {
        finishWith(PackageInstaller.STATUS_FAILURE, message);
    }

    private void finishWith(int status, String message) {
        if (!finished.compareAndSet(false, true)) return;

        Log.i(TAG, "Fin de instalación status=" + status + " msg=" + message);

        Intent intent = new Intent(ACTION_INSTALL_FINISHED);
        intent.putExtra("status", status);
        intent.putExtra("message", message);
        intent.setPackage(getPackageName());
        sendBroadcast(intent);

        if (notificationManager != null) {
            Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
            int icon = getResources().getIdentifier("ic_notify", "drawable", getPackageName());
            if (icon == 0) icon = android.R.drawable.stat_sys_download;
            builder.setSmallIcon(icon)
                .setContentTitle("Zoho TPV Manager")
                .setContentText(message)
                .setOngoing(false)
                .setAutoCancel(true)
                .setProgress(0, 0, false);
            notificationManager.notify(NOTIFICATION_ID, builder.build());
        }

        mainHandler.postDelayed(this::stopSelf, 3000);
    }

    private void toast(String message) {
        mainHandler.post(() ->
            Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    private File getPackageStorageDir() {
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(getFilesDir(), "packages");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "No se pudo crear " + dir.getAbsolutePath());
        }
        return dir;
    }

    private boolean isDeviceOwner() {
        DevicePolicyManager dpm = (DevicePolicyManager)
            getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
    }

    private boolean isXapk(File file) {
        return file.getName().toLowerCase().endsWith(".xapk");
    }

    private boolean isHttpUrl(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase();
        return v.startsWith("http://") || v.startsWith("https://");
    }

    private boolean isXapkUrl(String url) {
        if (url == null) return false;
        String path = url;
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        int fragment = path.indexOf('#');
        if (fragment >= 0) path = path.substring(0, fragment);
        return path.toLowerCase().endsWith(".xapk");
    }

    private String readText(File file) {
        if (file == null || !file.isFile()) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8").trim();
        } catch (Exception e) {
            return null;
        } finally {
            close(in);
        }
    }

    private void writeText(File file, String text) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file);
            out.write(text.getBytes("UTF-8"));
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "No se pudo guardar la URL de origen: " + e.getMessage());
        } finally {
            close(out);
        }
    }

    private void deleteIfExists(File file) {
        if (file != null && file.exists() && !file.delete()) {
            Log.w(TAG, "No se pudo borrar " + file.getAbsolutePath());
        }
    }

    private void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursive(child);
            }
        }
        file.delete();
    }

    private void close(java.io.Closeable closeable) {
        if (closeable == null) return;
        try { closeable.close(); } catch (Exception ignored) { }
    }

    // ── API pública ──────────────────────────────────────────────

    public static void start(Context context, File packageFile, String packageUrl) {
        Intent intent = new Intent(context, ZohoInstallService.class);
        intent.setAction(ACTION_INSTALL);
        if (packageFile != null) {
            intent.putExtra(EXTRA_APK_PATH, packageFile.getAbsolutePath());
        }
        if (packageUrl != null) {
            intent.putExtra(EXTRA_APK_URL, packageUrl);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void start(Context context) {
        start(context, null, null);
    }

    public static void startAddon(Context context) {
        Intent intent = new Intent(context, ZohoInstallService.class);
        intent.setAction(ACTION_INSTALL_ADDON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }
}
