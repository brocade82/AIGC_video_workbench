package com.example.travelvideo.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 百度AI认证工具类
 * 处理Access Token获取和缓存
 */
@Component
@Slf4j
public class BaiduAIAuthUtil {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpClient httpClient;

    // Access Token缓存
    private final Map<String, TokenCache> tokenCache = new ConcurrentHashMap<>();

    /**
     * 获取百度AI Access Token
     *
     * @param apiKey 百度AI API Key
     * @return Access Token
     */
    public String getAccessToken(String apiKey) throws Exception {
        // 检查缓存
        TokenCache cachedToken = tokenCache.get(apiKey);
        if (cachedToken != null && !cachedToken.isExpired()) {
            return cachedToken.getAccessToken();
        }

        // 解析API Key格式: bce-v3/ALTAK-{apiKey}/{secretKey}
        String clientId;
        String clientSecret;

        try {
            String[] parts = apiKey.split("/");
            if (parts.length != 3) {
                throw new IllegalArgumentException("无效的API Key格式，应为: bce-v3/ALTAK-{apiKey}/{secretKey}");
            }

            clientId = parts[1].replace("ALTAK-", "");
            clientSecret = parts[2];
        } catch (Exception e) {
            throw new IllegalArgumentException("无法解析API Key: " + e.getMessage(), e);
        }

        // 调用百度AI OAuth接口获取Access Token
        String tokenUrl = "https://aip.baidubce.com/oauth/2.0/token";
        String params = String.format(
                "grant_type=client_credentials&client_id=%s&client_secret=%s",
                clientId,
                clientSecret
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(tokenUrl + "?" + params))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<String> response = httpClient().send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() != 200) {
            throw new Exception("获取Access Token失败，HTTP状态码: " + response.statusCode() +
                    ", 响应: " + response.body());
        }

        JsonNode responseJson = objectMapper.readTree(response.body());

        if (responseJson.has("error")) {
            throw new Exception("获取Access Token失败: " + responseJson.get("error").asText());
        }

        String accessToken = responseJson.get("access_token").asText();
        int expiresIn = responseJson.get("expires_in").asInt(); // 秒

        // 缓存Token（提前5分钟过期）
        TokenCache newCache = new TokenCache(accessToken, expiresIn - 300);
        tokenCache.put(apiKey, newCache);

        log.info("获取百度AI Access Token成功，有效期: {}秒", expiresIn);
        return accessToken;
    }

    private synchronized HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newHttpClient();
        }
        return httpClient;
    }

    /**
     * Token缓存类
     */
    private static class TokenCache {
        private final String accessToken;
        private final long expireTime; // 过期时间戳（毫秒）

        public TokenCache(String accessToken, int expiresInSeconds) {
            this.accessToken = accessToken;
            this.expireTime = System.currentTimeMillis() + (expiresInSeconds * 1000L);
        }

        public String getAccessToken() {
            return accessToken;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() >= expireTime;
        }
    }
}
