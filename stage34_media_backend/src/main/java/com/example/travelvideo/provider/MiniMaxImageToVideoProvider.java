package com.example.travelvideo.provider;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** MiniMax H3 首帧生视频：创建 V2 异步任务、轮询结果并下载视频。 */
@Component
@Slf4j
public class MiniMaxImageToVideoProvider {
    private static final long MAX_IMAGE_BYTES = 30L * 1024 * 1024;

    private final String apiKey;
    private final String baseUrl;
    private final MiniMaxAIConfigProperties.VideoConfig config;
    private HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public MiniMaxImageToVideoProvider(MiniMaxAIConfigProperties properties) {
        this.apiKey = properties.getApiKey();
        this.baseUrl = properties.getBaseUrl();
        this.config = properties.getVideo();
    }

    public String generate(Path imagePath, String prompt, Integer requestedDuration, Path outputPath) throws Exception {
        validateConfiguration();
        Path image = imagePath.toAbsolutePath().normalize();
        Path output = outputPath.toAbsolutePath().normalize();
        validateImage(image);
        if (output.getParent() != null) Files.createDirectories(output.getParent());

        int minDuration = "MiniMax-H3-Max".equals(config.getModel()) ? 5 : 4;
        int duration = requestedDuration == null
                ? Math.max(minDuration, 5)
                : Math.max(minDuration, Math.min(15, requestedDuration));
        String taskId = createTask(image, prompt, duration);
        String videoUrl = awaitResult(taskId);
        downloadVideo(videoUrl, output);
        if (!Files.isRegularFile(output) || Files.size(output) < 10 * 1024) {
            throw new IOException("MiniMax 图生视频输出文件无效：" + output);
        }
        log.info("MiniMax 图生视频完成：taskId={}，文件={} ({} bytes)", taskId, output, Files.size(output));
        return output.toString();
    }

    private String createTask(Path image, String prompt, int duration) throws Exception {
        String text = prompt == null || prompt.isBlank()
                ? "电影感运镜，画面自然流畅，主体稳定，无文字，无水印"
                : prompt.trim();
        if (text.length() > 7000) text = text.substring(0, 7000);

        List<Map<String, Object>> content = List.of(
                Map.of("type", "text", "text", text),
                Map.of(
                        "type", "image_url",
                        "image_url", Map.of("url", toDataUri(image)),
                        "role", "first_frame"));
        Map<String, Object> body = Map.of(
                "model", config.getModel(),
                "content", content,
                "resolution", config.getResolution(),
                "duration", duration,
                "ratio", config.getRatio());
        com.example.travelvideo.service.GenerationInputRecorder.submitted(Map.of(
                "prompt", text, "model", config.getModel(), "resolution", config.getResolution(),
                "duration", duration, "ratio", config.getRatio(), "referenceImage", image.getFileName().toString()));

        HttpRequest request = authenticatedRequest(apiUrl(config.getCreatePath()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        log.info("提交 MiniMax 首帧视频任务，模型={}，分辨率={}，时长={}秒",
                config.getModel(), config.getResolution(), duration);
        JsonNode root = sendJson(request, "创建 MiniMax 图生视频任务");
        String taskId = root.path("task_id").asText("");
        if (taskId.isBlank()) {
            throw new IOException("MiniMax 创建任务响应缺少 task_id：" + apiError(root));
        }
        com.example.travelvideo.service.GenerationInputRecorder.remoteTask(taskId);
        return taskId;
    }

    private String awaitResult(String taskId) throws Exception {
        long deadline = System.nanoTime() + Duration.ofMillis(config.getMaxWaitMs()).toNanos();
        String taskUrl = apiUrl(config.getQueryPath()) + "/"
                + URLEncoder.encode(taskId, StandardCharsets.UTF_8);
        while (System.nanoTime() < deadline) {
            HttpRequest request = authenticatedRequest(taskUrl).GET().build();
            JsonNode root = sendJson(request, "查询 MiniMax 图生视频任务");
            JsonNode task = root.path("task");
            String status = task.path("status").asText("");
            String normalized = status.toLowerCase(Locale.ROOT);
            if ("succeeded".equals(normalized) || "success".equals(normalized)) {
                String url = task.path("content").path("url").asText("");
                if (url.isBlank()) {
                    throw new IOException("MiniMax 任务成功，但响应缺少 task.content.url");
                }
                return url;
            }
            if ("failed".equals(normalized) || "fail".equals(normalized)
                    || "cancelled".equals(normalized) || "canceled".equals(normalized)) {
                throw new IOException("MiniMax 图生视频任务失败：" + apiError(task));
            }
            if (!List.of("queued", "running", "preparing", "queueing", "processing").contains(normalized)) {
                throw new IOException("MiniMax 图生视频任务返回未知状态：" + status);
            }
            log.info("MiniMax 视频任务处理中：taskId={}，status={}", taskId, status);
            Thread.sleep(Math.max(1000, config.getPollIntervalMs()));
        }
        throw new IOException("MiniMax 图生视频任务等待超时：" + taskId);
    }

    private HttpRequest.Builder authenticatedRequest(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + apiKey)
                .timeout(Duration.ofMillis(config.getTimeoutMs()));
    }

    private JsonNode sendJson(HttpRequest request, String operation) throws Exception {
        HttpResponse<String> response = httpClient().send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode root;
        try {
            root = objectMapper.readTree(response.body());
        } catch (Exception e) {
            throw new IOException(operation + "失败，HTTP " + response.statusCode()
                    + "，响应不是 JSON：" + abbreviate(response.body(), 500), e);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException(operation + "失败，HTTP " + response.statusCode() + "：" + apiError(root));
        }
        if (root.hasNonNull("error")) {
            throw new IOException(operation + "失败：" + apiError(root));
        }
        return root;
    }

    private void downloadVideo(String url, Path output) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(config.getTimeoutMs())).GET().build();
        HttpResponse<InputStream> response = httpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream input = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("下载 MiniMax 生成视频失败，HTTP " + response.statusCode());
            }
            Path temporary = output.resolveSibling(output.getFileName() + ".part");
            try {
                Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private void validateImage(Path image) throws IOException {
        if (!Files.isRegularFile(image)) throw new IOException("图生视频首帧不存在：" + image);
        long size = Files.size(image);
        if (size < 1024 || size > MAX_IMAGE_BYTES) {
            throw new IOException("图生视频首帧大小必须在 1KB 到 30MB 之间：" + image);
        }
        String name = image.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".png") && !name.endsWith(".jpg") && !name.endsWith(".jpeg")
                && !name.endsWith(".webp") && !name.endsWith(".heic") && !name.endsWith(".heif")) {
            throw new IOException("MiniMax 图生视频仅支持 PNG/JPG/JPEG/WEBP/HEIC/HEIF 首帧：" + image);
        }
    }

    private synchronized HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(config.getTimeoutMs()))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }
        return httpClient;
    }

    private String toDataUri(Path image) throws IOException {
        String name = image.getFileName().toString().toLowerCase(Locale.ROOT);
        String mime;
        if (name.endsWith(".png")) mime = "image/png";
        else if (name.endsWith(".webp")) mime = "image/webp";
        else if (name.endsWith(".heic")) mime = "image/heic";
        else if (name.endsWith(".heif")) mime = "image/heif";
        else mime = "image/jpeg";
        return "data:" + mime + ";base64,"
                + Base64.getEncoder().encodeToString(Files.readAllBytes(image));
    }

    private void validateConfiguration() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("未配置 MINIMAX_API_KEY；请检查项目根目录 .env");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("minimax.ai.base-url 不能为空");
        }
        if (!"MiniMax-H3".equals(config.getModel()) && !"MiniMax-H3-Max".equals(config.getModel())) {
            throw new IllegalStateException("minimax.ai.video.model 必须是 MiniMax-H3 或 MiniMax-H3-Max");
        }
        if ("MiniMax-H3".equals(config.getModel())
                && !List.of("768P", "2K").contains(config.getResolution())) {
            throw new IllegalStateException("MiniMax-H3 分辨率必须是 768P 或 2K");
        }
        if ("MiniMax-H3-Max".equals(config.getModel())
                && !List.of("480P", "768P").contains(config.getResolution())) {
            throw new IllegalStateException("MiniMax-H3-Max 分辨率必须是 480P 或 768P");
        }
        if (!"adaptive".equals(config.getRatio())) {
            throw new IllegalStateException("MiniMax 首帧图生视频的 ratio 必须是 adaptive");
        }
    }

    private String apiUrl(String path) {
        String base = trimSlash(baseUrl);
        String normalizedPath = path == null ? "" : path.trim();
        if (normalizedPath.isEmpty()) throw new IllegalStateException("MiniMax API path 不能为空");
        return base + (normalizedPath.startsWith("/") ? normalizedPath : "/" + normalizedPath);
    }

    private String apiError(JsonNode node) {
        JsonNode error = node.path("error");
        String type = error.path("type").asText("");
        String message = error.path("message").asText("");
        String requestId = node.path("request_id").asText("");
        if (message.isBlank()) message = node.path("message").asText("");
        if (message.isBlank()) message = node.path("status_msg").asText("");
        String result = (type + " " + message).trim();
        if (!requestId.isBlank()) result += " (request_id=" + requestId + ")";
        return result.isBlank() ? "响应缺少错误详情" : result;
    }

    private String abbreviate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) return value;
        return value.substring(0, maxLength - 3) + "...";
    }

    private String trimSlash(String value) {
        String result = value.trim();
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }
}
