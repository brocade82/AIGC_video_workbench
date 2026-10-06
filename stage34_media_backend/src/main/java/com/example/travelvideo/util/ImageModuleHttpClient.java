package com.example.travelvideo.util;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** 有大小与超时上限的同步 HTTP 请求；未调用时不创建网络线程。 */
public final class ImageModuleHttpClient {
    private ImageModuleHttpClient() {}
    public record Response(int status, byte[] body) {}

    /** 上传仅使用服务端已验证的本地 PNG，文件名由本机生成，不携带用户路径。 */
    public static Response upload(String url, Path image, String apiKey, int timeoutMs) throws Exception {
        String boundary = "Workbench" + UUID.randomUUID().toString().replace("-", "");
        byte[] header = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\""
                + UUID.randomUUID() + ".png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"type\"\r\n\r\ninput\r\n--"
                + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        var http = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            http.setRequestMethod("POST"); http.setDoOutput(true); http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(timeoutMs); http.setReadTimeout(timeoutMs);
            if (apiKey != null && !apiKey.isBlank()) http.setRequestProperty("Authorization", "Bearer " + apiKey);
            http.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            http.setFixedLengthStreamingMode(header.length + Files.size(image) + tail.length);
            try (var out = http.getOutputStream()) { out.write(header); Files.copy(image, out); out.write(tail); }
            int status = http.getResponseCode();
            try (var response = status >= 400 ? http.getErrorStream() : http.getInputStream()) {
                byte[] bytes = response == null ? new byte[0] : response.readNBytes(1024 * 1024 + 1);
                if (bytes.length > 1024 * 1024) throw new java.io.IOException("上传响应超过允许大小");
                return new Response(status, bytes);
            }
        } finally { http.disconnect(); }
    }

    public static Response exchange(String method, String url, String body, String apiKey,
                                    int timeoutMs, int maxBytes) throws Exception {
        var connection = URI.create(url).toURL().openConnection();
        if (!(connection instanceof HttpURLConnection http)) throw new IllegalArgumentException("API 地址必须为 HTTP 或 HTTPS");
        try {
            http.setRequestMethod(method);
            http.setConnectTimeout(Math.max(1000, timeoutMs));
            http.setReadTimeout(Math.max(1000, timeoutMs));
            http.setInstanceFollowRedirects(false);
            if (apiKey != null && !apiKey.isBlank()) http.setRequestProperty("Authorization", "Bearer " + apiKey);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                http.setDoOutput(true); http.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                http.setFixedLengthStreamingMode(bytes.length);
                try (var output = http.getOutputStream()) { output.write(bytes); }
            }
            int status = http.getResponseCode();
            InputStream response = status >= 400 ? http.getErrorStream() : http.getInputStream();
            byte[] bytes;
            if (response == null) bytes = new byte[0];
            else try (response) { bytes = response.readNBytes(maxBytes + 1); }
            if (bytes.length > maxBytes) throw new java.io.IOException("API 响应超过允许大小");
            return new Response(status, bytes);
        } finally { http.disconnect(); }
    }
}
