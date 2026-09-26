package com.example.travelvideo.provider;

import com.example.travelvideo.config.BaiduAIConfigProperties;
import com.example.travelvideo.util.BaiduAIAuthUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 百度文心一格（ERNIE-ViLG）图片生成提供者
 * 实现真实AI图片生成
 */
@Component("baiduImageProvider")
@Slf4j
public class BaiduImageProvider implements ImageProvider {

    private final BaiduAIConfigProperties.ErnieVilgConfig config;
    private HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final BaiduAIAuthUtil authUtil;

    public BaiduImageProvider(BaiduAIConfigProperties baiduAIConfigProperties, BaiduAIAuthUtil authUtil) {
        this.config = baiduAIConfigProperties.getErnieVilg();
        this.authUtil = authUtil;
        this.objectMapper = new ObjectMapper();
    }

    /**
     * 生成图片并保存到指定路径
     *
     * @param prompt 图片生成提示词
     * @param outputPath 输出文件路径
     * @return 生成的图片文件路径
     * @throws Exception 图片生成或保存失败
     */
    @Override
    public String generate(String prompt, String outputPath) throws Exception {
        log.info("开始生成AI图片，提示词: {}, 输出路径: {}", prompt, outputPath);

        // 确保输出目录存在
        File outputFile = new File(outputPath);
        File parentDir = outputFile.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            boolean created = parentDir.mkdirs();
            if (!created) {
                throw new IOException("无法创建输出目录: " + parentDir.getAbsolutePath());
            }
        }

        try {
            // 调用文心一格API生成图片
            byte[] imageData = callErnieVilgAPI(prompt);

            // 保存图片到文件
            saveImageToFile(imageData, outputFile);

            log.info("AI图片生成成功，保存到: {}", outputPath);
            return outputPath;

        } catch (Exception e) {
            log.error("AI图片生成失败: {}", e.getMessage(), e);
            throw new Exception("AI图片生成失败: " + e.getMessage(), e);
        }
    }

    /**
     * 调用文心一格API生成图片
     */
    private byte[] callErnieVilgAPI(String prompt) throws Exception {
        // 构建请求体
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("text", prompt);
        requestBody.put("resolution_ratio", "1024*1024");  // 图片尺寸
        requestBody.put("image_num", 1);                   // 生成数量
        requestBody.put("steps", 20);                      // 扩散步骤
        requestBody.put("guidance_scale", 7.5);            // 引导比例

        String requestBodyJson = objectMapper.writeValueAsString(requestBody);

        // 获取Access Token
        String accessToken = authUtil.getAccessToken(config.getApiKey());

        // 构建请求URL，包含access_token
        String apiUrl = config.getImageUrl() + "?access_token=" + accessToken;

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
            throw new IOException("文心一格API请求失败，HTTP状态码: " + response.statusCode() +
                                ", 响应: " + response.body());
        }

        // 解析响应
        JsonNode responseJson = objectMapper.readTree(response.body());

        // 检查错误
        if (responseJson.has("error_code")) {
            int errorCode = responseJson.get("error_code").asInt();
            String errorMsg = responseJson.get("error_msg").asText();
            throw new IOException("文心一格API返回错误: " + errorCode + " - " + errorMsg);
        }

        // 获取生成的图片数据（base64编码）
        if (!responseJson.has("data") || !responseJson.get("data").isArray()) {
            throw new IOException("API响应中缺少图片数据");
        }

        JsonNode dataArray = responseJson.get("data");
        if (dataArray.isEmpty()) {
            throw new IOException("API响应中图片数据为空");
        }

        JsonNode firstImage = dataArray.get(0);
        if (!firstImage.has("image")) {
            throw new IOException("API响应中缺少image字段");
        }

        String base64Image = firstImage.get("image").asText();

        // 解码base64图片数据
        return Base64.getDecoder().decode(base64Image);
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
     * 保存图片数据到文件
     */
    private void saveImageToFile(byte[] imageData, File outputFile) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            fos.write(imageData);
            fos.flush();
        }

        // 验证文件是否成功创建
        if (!outputFile.exists() || outputFile.length() == 0) {
            throw new IOException("图片文件保存失败: " + outputFile.getAbsolutePath());
        }
    }
}
