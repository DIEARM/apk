package com.tpv.zoho.manager.model;

import org.json.JSONObject;

public class UpdateManifest {
    public final String version;
    public final int versionCode;
    public final String apkUrl;
    public final String xapkUrl;
    public final String sha256;
    public final int minSdk;
    public final long fileSize;
    public final String changelog;

    private UpdateManifest(
        String version,
        int versionCode,
        String apkUrl,
        String xapkUrl,
        String sha256,
        int minSdk,
        long fileSize,
        String changelog
    ) {
        this.version = version;
        this.versionCode = versionCode;
        this.apkUrl = apkUrl;
        this.xapkUrl = xapkUrl;
        this.sha256 = sha256;
        this.minSdk = minSdk;
        this.fileSize = fileSize;
        this.changelog = changelog;
    }

    public static UpdateManifest fromJson(String json) throws Exception {
        JSONObject obj = new JSONObject(json);
        return new UpdateManifest(
            obj.optString("version", "0.0.0"),
            obj.optInt("version_code", 0),
            obj.optString("apk_url", ""),
            obj.optString("xapk_url", ""),
            obj.optString("sha256", ""),
            obj.optInt("min_sdk", 24),
            obj.optLong("file_size", 0),
            obj.optString("changelog", "")
        );
    }

    public static UpdateManifest bundled(String version, int versionCode, long fileSize) {
        return new UpdateManifest(
            version,
            versionCode,
            "",
            "",
            "",
            22,
            fileSize,
            "Paquete incluido en la aplicación"
        );
    }

    public boolean hasDownload() {
        return getPackageUrl().trim().length() > 0;
    }

    public String getPackageUrl() {
        if (xapkUrl != null && xapkUrl.trim().length() > 0) {
            return xapkUrl;
        }
        return apkUrl != null ? apkUrl : "";
    }
}
