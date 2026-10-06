package com.example.travelvideo.provider;

import com.example.travelvideo.config.VideoDbMusicConfigProperties;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import com.example.travelvideo.service.VideoDbMusicPromptService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** VideoDB 音乐生成 → 异步结果 → 签名下载地址 → 本地 PCM WAV。 */
@Component
public class VideoDbMusicProvider implements WorkbenchMusicProvider {
    public static final String ID = "videodb-music";
    private static final long MAX_AUDIO_BYTES = 100L * 1024 * 1024;
    private final VideoDbMusicConfigProperties config;
    private final FfmpegLocatorService ffmpegLocator;
    private final FfmpegProcessRunner ffmpegRunner;
    private final VideoDbMusicPromptService promptService;
    private final ObjectMapper json = new ObjectMapper();

    public VideoDbMusicProvider(VideoDbMusicConfigProperties config,
                                FfmpegLocatorService ffmpegLocator,
                                FfmpegProcessRunner ffmpegRunner,
                                VideoDbMusicPromptService promptService) {
        this.config = config;
        this.ffmpegLocator = ffmpegLocator;
        this.ffmpegRunner = ffmpegRunner;
        this.promptService = promptService;
    }

    @Override public String id() { return ID; }
    @Override public String label() { return "VideoDB 背景音乐"; }
    @Override public boolean isConfigured() { return configurationError() == null; }
    @Override public String configurationMessage() {
        String error = configurationError();
        return error == null ? "根据文字描述生成配乐；需有 VideoDB 音乐生成权限及可用额度" : error;
    }

    @Override
    public void generate(String prompt, int durationSeconds, Path outputPath) throws Exception {
        String error = configurationError();
        if (error != null) throw new IllegalArgumentException(error);
        if (prompt == null || prompt.isBlank()) throw new IllegalArgumentException("VideoDB 音乐描述不能为空");
        if (durationSeconds <= 0) throw new IllegalArgumentException("背景音乐目标时长必须大于 0");
        String ffmpeg = ffmpegLocator.findFfmpeg();
        if (ffmpeg == null || ffmpeg.isBlank()) throw new IOException("VideoDB 音频转码需要 FFmpeg");
        String englishPrompt = promptService.prepare(prompt);
        Path output = outputPath.toAbsolutePath().normalize();
        Files.createDirectories(output.getParent());
        HttpClient client = HttpClient.newBuilder().connectTimeout(timeout()).build();
        String collection = config.getCollectionId().trim();
        String body = json.writeValueAsString(Map.of("prompt", englishPrompt,
                "duration", durationSeconds, "audio_type", "music"));
        com.example.travelvideo.service.GenerationInputRecorder.submitted(Map.of(
                "prompt", englishPrompt, "sourcePrompt", prompt, "duration", durationSeconds,
                "audio_type", "music", "collectionId", collection));
        // 生成 POST 不重试，避免超时后再次扣费；轮询仅使用 GET。
        JsonNode generated = awaitResult(client, call(client,
                endpoint("/collection/" + collection + "/generate/audio/"), body, timeout()));
        String audioId = generated.path("id").asText("");
        if (!audioId.matches("a-[A-Za-z0-9_-]+")) throw new IOException("VideoDB 生成结果缺少有效的音频 ID");
        com.example.travelvideo.service.GenerationInputRecorder.remoteTask(audioId);
        String actualCollection = generated.path("collection_id").asText(collection).trim();
        if (!validId(actualCollection)) throw new IOException("VideoDB 返回无效 collection_id");
        JsonNode urlResult = awaitResult(client, call(client,
                endpoint("/audio/" + audioId + "/generate_url?collection_id=" + actualCollection),
                json.writeValueAsString(Map.of("format", "mp3", "quality", "high")), timeout()));
        // 官方 Python SDK 返回 signed_url，REST 文档示例返回 stream_url。
        String audioUrl = urlResult.path("signed_url").asText("");
        if (audioUrl.isBlank()) audioUrl = urlResult.path("stream_url").asText("");
        if (audioUrl.isBlank()) throw new IOException("VideoDB 响应缺少音频下载地址");

        Path downloaded = Files.createTempFile(output.getParent(), ".videodb_", ".audio");
        Path converted = null;
        try {
            download(audioUrl, downloaded);
            converted = Files.createTempFile(output.getParent(), ".videodb_", ".wav");
            ffmpegRunner.run(List.of(ffmpeg, "-y", "-nostdin", "-i", downloaded.toString(),
                    "-map", "0:a:0", "-vn", "-ac", "2", "-ar", "48000", "-c:a", "pcm_s16le",
                    "-f", "wav", converted.toString()), Duration.ofSeconds(120), "VideoDB 音频转码");
            if (Files.size(converted) < 1024) throw new IOException("VideoDB 生成的音频为空或过短");
            Files.move(converted, output, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(downloaded);
            if (converted != null) Files.deleteIfExists(converted);
        }
    }

    private JsonNode call(HttpClient client, URI uri, String body, Duration timeout) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("x-access-token", config.getApiKey().trim())
                .header("Content-Type", "application/json");
        if (body == null) request.GET();
        else request.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        HttpResponse<String> response;
        try {
            response = client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw e;
        } catch (IOException e) {
            throw new IOException("VideoDB 请求失败或超时；未自动重复提交，请检查平台任务状态后重试");
        }
        JsonNode result;
        try { result = json.readTree(response.body()); }
        catch (IOException e) { throw new IOException("VideoDB 返回无效 JSON（HTTP " + response.statusCode() + "）"); }
        if (result == null || response.statusCode() < 200 || response.statusCode() >= 300) {
            throw apiError(result, response.statusCode());
        }
        ensureSuccess(result);
        return result;
    }

    private JsonNode awaitResult(HttpClient client, JsonNode root) throws Exception {
        long deadline = System.nanoTime() + Duration.ofMillis(config.getMaxWaitMs()).toNanos();
        URI polling = null;
        while (true) {
            ensureSuccess(root);
            String status = root.path("status").asText("").toLowerCase(Locale.ROOT);
            if (!List.of("pending", "processing", "in progress", "in_progress", "queued", "running").contains(status)) {
                if (!status.isBlank() && !List.of("done", "complete", "completed", "success").contains(status)) {
                    throw new IOException("VideoDB 返回未知的音乐任务状态");
                }
                // SDK 的轮询结果可将完整接口响应放到 response 中。
                if (root.path("response").isObject()) { root = root.path("response"); continue; }
                JsonNode data = root.has("data") ? root.path("data") : root;
                ensureSuccess(data);
                if (!data.isObject()) throw new IOException("VideoDB 返回无效的音乐结果");
                return data;
            }
            if (polling == null) {
                JsonNode data = root.path("data");
                String outputUrl = data.path("output_url").asText("");
                if (!outputUrl.isBlank()) {
                    try { polling = endpoint("/").resolve(outputUrl); validateHttpUri(polling); }
                    catch (IllegalArgumentException e) { throw new IOException("VideoDB 返回无效的任务查询地址"); }
                    URI base = endpoint("/");
                    if (!base.getScheme().equalsIgnoreCase(polling.getScheme())
                            || !base.getHost().equalsIgnoreCase(polling.getHost())
                            || effectivePort(base) != effectivePort(polling)) {
                        throw new IOException("VideoDB 任务查询地址与配置的 API 地址不一致");
                    }
                } else {
                    String id = data.path("id").asText("");
                    if (!validId(id)) throw new IOException("VideoDB 处理中响应缺少任务 ID 或 output_url");
                    polling = endpoint("/async-response/" + id);
                }
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw pollingTimeout();
            root = call(client, polling, null, Duration.ofNanos(Math.min(remaining, timeout().toNanos())));
            if (List.of("pending", "processing", "in progress", "in_progress", "queued", "running")
                    .contains(root.path("status").asText("").toLowerCase(Locale.ROOT))) {
                remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw pollingTimeout();
                try { Thread.sleep(Math.min(config.getPollIntervalMs(), Math.max(1, remaining / 1_000_000))); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
            }
        }
    }

    private IOException pollingTimeout() {
        return new IOException("VideoDB 音乐生成等待超时；未自动重复生成，请检查平台任务状态或调整 VIDEODB_MAX_WAIT_MS");
    }

    private void ensureSuccess(JsonNode node) throws IOException {
        if (node != null && ((node.has("success") && !node.path("success").asBoolean())
                || List.of("failed", "error", "cancelled", "canceled").contains(node.path("status").asText("").toLowerCase(Locale.ROOT))
                || node.hasNonNull("error"))) throw apiError(node, 200);
    }

    private IOException apiError(JsonNode node, int status) {
        String message = node == null ? "" : node.path("message").asText("");
        String lower = message.toLowerCase(Locale.ROOT);
        String hint = status == 401 ? "请检查 VIDEODB_API_KEY" : status == 403 ? "请检查音乐生成及 Collection 访问权限"
                : status == 402 || lower.contains("credit") || lower.contains("quota") || lower.contains("balance")
                ? "请检查 VideoDB 可用额度" : status == 429 ? "请求过于频繁，请稍后重试" : "请检查平台任务和接口配置";
        String safe = message.replace(config.getApiKey().trim(), "[已隐藏]")
                .replaceAll("https?://\\S+", "[地址已隐藏]").replaceAll("[\\r\\n\\t]", " ");
        if (safe.length() > 200) safe = safe.substring(0, 200);
        return new IOException("VideoDB 背景音乐失败（HTTP " + status + "），" + hint + (safe.isBlank() ? "" : "：" + safe));
    }

    private void download(String audioUrl, Path target) throws Exception {
        URI uri;
        try { uri = URI.create(audioUrl); validateHttpUri(uri); }
        catch (IllegalArgumentException e) { throw new IOException("VideoDB 返回无效的音频下载地址"); }
        // CDN 下载不带平台 Key；签名地址及其重定向均由独立客户端处理。
        HttpClient downloader = HttpClient.newBuilder().connectTimeout(timeout())
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpResponse<InputStream> response;
        try { response = downloader.send(HttpRequest.newBuilder(uri).timeout(timeout()).GET().build(), HttpResponse.BodyHandlers.ofInputStream()); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
        catch (IOException e) { throw new IOException("VideoDB 音频下载失败或超时"); }
        try (InputStream input = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("VideoDB 音频下载失败（HTTP " + response.statusCode() + "）");
            }
            long total = 0;
            byte[] buffer = new byte[8192];
            try (OutputStream output = Files.newOutputStream(target)) {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_AUDIO_BYTES) throw new IOException("VideoDB 音频超过 100 MB 下载限制");
                    output.write(buffer, 0, count);
                }
            }
            if (total < 1024) throw new IOException("VideoDB 音频下载为空或过短");
        }
    }

    URI endpoint(String path) {
        URI base = URI.create(config.getBaseUrl().trim());
        validateHttpUri(base);
        if (base.getRawQuery() != null) throw new IllegalArgumentException("API 地址不应包含查询参数");
        return URI.create(base.toString().replaceAll("/+$", "") + path);
    }

    private String configurationError() {
        if (config.getApiKey() == null || config.getApiKey().isBlank()) return "尚未配置 VIDEODB_API_KEY";
        try { endpoint("/"); }
        catch (RuntimeException e) { return "VIDEODB_API_BASE_URL 须为有效的 HTTP/HTTPS API 地址"; }
        if (!validId(config.getCollectionId())) return "VIDEODB_COLLECTION_ID 须为有效的 Collection ID（默认 default）";
        if (config.getTimeoutMs() <= 0 || config.getPollIntervalMs() <= 0 || config.getMaxWaitMs() <= 0) {
            return "VideoDB 请求超时、轮询间隔和等待时间必须大于 0";
        }
        return null;
    }

    private static boolean validId(String value) { return value != null && value.trim().matches("[A-Za-z0-9_-]{1,200}"); }
    private Duration timeout() { return Duration.ofMillis(config.getTimeoutMs()); }
    private static int effectivePort(URI uri) { return uri.getPort() >= 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80; }
    private static void validateHttpUri(URI uri) {
        if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getUserInfo() != null || uri.getFragment() != null) throw new IllegalArgumentException("无效 HTTP 地址");
    }
}
