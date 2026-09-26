package com.example.travelvideo.provider;

import com.example.travelvideo.config.BaiduAIConfigProperties;
import com.example.travelvideo.util.BaiduAIAuthUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * 百度文心一言（ERNIE Bot）文本生成提供者
 * 实现真实AI文本生成
 */
@Component("baiduTextProvider")
@ConditionalOnProperty(prefix = "baidu.ai.ernie", name = "api-key")
@Slf4j
public class BaiduTextProvider implements AIProvider {

    private final BaiduAIConfigProperties.ErnieConfig config;
    private HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final BaiduAIAuthUtil authUtil;

    public BaiduTextProvider(BaiduAIConfigProperties baiduAIConfigProperties, BaiduAIAuthUtil authUtil) {
        this.config = baiduAIConfigProperties.getErnie();
        this.authUtil = authUtil;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String generateText(String prompt) {
        log.info("开始生成AI文本，提示词: {}", prompt);

        try {
            return callErnieAPI(prompt);

        } catch (Exception e) {
            log.error("AI文本生成失败: {}", e.getMessage(), e);
            throw new RuntimeException("AI文本生成失败: " + e.getMessage(), e);
        }
    }

    /**
     * 调用文心一言API生成文本
     */
    private String callErnieAPI(String prompt) throws Exception {
        // 构建请求体
        Map<String, Object> requestBody = new HashMap<>();

        // 构建消息数组
        Map<String, Object> message = new HashMap<>();
        message.put("role", "user");
        message.put("content", prompt);

        Map<String, Object> messages = new HashMap<>();
        messages.put("messages", new Object[]{message});

        requestBody.putAll(messages);
        requestBody.put("model", config.getModel());
        requestBody.put("temperature", 0.7);
        requestBody.put("max_tokens", 2000);

        String requestBodyJson = objectMapper.writeValueAsString(requestBody);

        // 获取Access Token
        String accessToken = authUtil.getAccessToken(config.getApiKey());

        // 构建请求URL，包含access_token
        String apiUrl = config.getChatUrl() + "?access_token=" + accessToken;

        // 创建HTTP请求
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofMillis(config.getTimeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(requestBodyJson))
                .build();

        // 发送请求
        HttpResponse<String> response = httpClient().send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        // 检查响应状态
        if (response.statusCode() != 200) {
            throw new Exception("文心一言API请求失败，HTTP状态码: " + response.statusCode() +
                    ", 响应: " + response.body());
        }

        // 解析响应
        JsonNode responseJson = objectMapper.readTree(response.body());

        // 检查错误
        if (responseJson.has("error_code")) {
            int errorCode = responseJson.get("error_code").asInt();
            String errorMsg = responseJson.get("error_msg").asText();
            throw new Exception("文心一言API返回错误: " + errorCode + " - " + errorMsg);
        }

        // 获取生成的文本
        JsonNode resultNode = responseJson.get("result");
        if (resultNode == null || resultNode.isNull()) {
            throw new Exception("API响应中缺少result字段");
        }

        String resultText = resultNode.asText().trim();

        if (resultText.isEmpty()) {
            throw new Exception("API返回的文本内容为空");
        }

        return resultText;
    }

    private synchronized HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(config.getTimeoutMs()))
                    .build();
        }
        return httpClient;
    }

    /**
     * 生成旅游视频脚本（可选方法，与GeminiAIProvider保持兼容）
     */
    public String generateTravelScript(String destination, String theme, int duration) {
        String prompt = String.format(
                "你是一名专业的城市文旅短视频编剧。请为%s的%s主题生成一份%d秒的短视频脚本。脚本要求：使用中文，风格适合城市文旅宣传，具有较强的画面感，突出当地文化、风景、美食或特色体验。",
                destination, theme, duration
        );
        return generateText(prompt);
    }

    /**
     * 生成视频分镜（可选方法，与GeminiAIProvider保持兼容）
     */
    public String generateStoryboard(String script, int sceneCount) {
        String prompt = String.format(
                "你是一名专业的影视分镜设计师。请根据下面的旅游短视频脚本生成%d个详细分镜场景。原始脚本：%s\n\n每个场景包含：sceneNo, title, description, narration, duration, camera, visualPrompt。visualPrompt使用英文，具体描述人物、环境、建筑、光线、天气、构图、镜头语言和视觉风格。输出JSON数组。",
                sceneCount, script
        );
        return generateText(prompt);
    }
}
