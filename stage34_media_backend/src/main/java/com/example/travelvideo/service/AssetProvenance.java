package com.example.travelvideo.service;

import com.example.travelvideo.entity.Asset;
import java.nio.file.Path;
import java.util.Locale;

public final class AssetProvenance {
    private AssetProvenance() {}
    public static String origin(Asset asset) {
        if ("generated".equals(asset.getSourceType())) return "AI";
        return normalize(asset.getImageOrigin());
    }
    public static String normalize(String value) {
        String origin = value == null || value.isBlank() ? "UNKNOWN" : value.toUpperCase(Locale.ROOT);
        if (!java.util.Set.of("REAL", "AI", "UNKNOWN").contains(origin))
            throw new IllegalArgumentException("图片来源只支持 REAL、AI、UNKNOWN");
        return origin;
    }
    public static String url(String filePath) {
        if (filePath == null) return "";
        String path = Path.of(filePath).normalize().toString().replace('\\', '/');
        if (path.startsWith("data/")) return "/" + path;
        int i = path.lastIndexOf("/data/");
        if (i >= 0) return path.substring(i);
        i = path.lastIndexOf("/assets/");
        return i >= 0 ? "/data" + path.substring(i) : "";
    }
}
