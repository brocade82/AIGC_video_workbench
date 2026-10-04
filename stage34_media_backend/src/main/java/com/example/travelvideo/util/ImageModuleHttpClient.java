package com.example.travelvideo.util;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** 有大小与超时上限的同步 HTTP 请求；未调用时不创建网络线程。 */
public final class ImageModuleHttpClient {
    private ImageModuleHttpClient() {}
    public record Response(int status, byte[] body) {}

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
