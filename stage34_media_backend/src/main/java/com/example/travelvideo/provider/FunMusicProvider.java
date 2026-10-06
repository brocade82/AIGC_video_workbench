package com.example.travelvideo.provider;

import com.example.travelvideo.config.WorkbenchMusicApiConfigProperties;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** 百炼 FunMusic：非流式生成纯音乐、下载临时音频，并转为本地 PCM WAV。 */
@Component
public class FunMusicProvider implements WorkbenchMusicProvider {
    public static final String ID = "funmusic";
    private static final String GENERATION_PATH = "/api/v1/services/audio/music/generation";
    private static final long MAX_AUDIO_BYTES = 100L * 1024 * 1024;

    private final WorkbenchMusicApiConfigProperties config;
    private final FfmpegLocatorService ffmpegLocator;
    private final FfmpegProcessRunner ffmpegRunner;
    private final ObjectMapper json = new ObjectMapper();

    public FunMusicProvider(WorkbenchMusicApiConfigProperties config,
                            FfmpegLocatorService ffmpegLocator,
                            FfmpegProcessRunner ffmpegRunner) {
        this.config = config;
        this.ffmpegLocator = ffmpegLocator;
        this.ffmpegRunner = ffmpegRunner;
    }

    @Override public String id() { return ID; }
    @Override public String label() { return "阿里云 FunMusic（纯音乐）"; }
    @Override public boolean isConfigured() { return configurationError() == null; }

    @Override
    public String configurationMessage() {
        String error = configurationError();
        return error == null ? "已配置纯音乐生成；需在百炼北京地域开通模型权限" : error;
    }

    @Override
    public void generate(String prompt, int durationSeconds, Path outputPath) throws Exception {
        String error = configurationError();
        if (error != null) throw new IllegalArgumentException(error);
        if (prompt == null || prompt.isBlank() || prompt.trim().length() > 2000) {
            throw new IllegalArgumentException("FunMusic 音乐描述须为 1 至 2000 个字符");
        }
        if (durationSeconds <= 0) throw new IllegalArgumentException("背景音乐目标时长必须大于 0");
        // 先检查本地转码能力，避免付费生成完成后才发现缺少 FFmpeg。
        String ffmpeg = ffmpegLocator.findFfmpeg();
        if (ffmpeg == null || ffmpeg.isBlank()) throw new IOException("FunMusic 音频转码需要 FFmpeg");

        Path output = outputPath.toAbsolutePath().normalize();
        Files.createDirectories(output.getParent());
        Duration timeout = Duration.ofMillis(config.getTimeoutMs());
        HttpClient apiClient = HttpClient.newBuilder().connectTimeout(timeout).build();
        // 官方未提供生成时长参数；全片长度由现有合成流程循环/裁剪。
        String body = json.writeValueAsString(Map.of(
                "model", config.getModel().trim(),
                "input", Map.of("prompt", prompt.trim(), "is_instrumental", true, "format", "wav")));
        com.example.travelvideo.service.GenerationInputRecorder.submitted(json.readTree(body));
        HttpRequest request = HttpRequest.newBuilder(endpoint())
                .timeout(timeout)
                .header("Authorization", "Bearer " + config.getApiKey().trim())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        // 不自动重试生成请求，避免超时或下载失败时重复扣费。
        HttpResponse<String> response = apiClient.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode root;
        try {
            root = json.readTree(response.body());
        } catch (IOException e) {
            throw new IOException("FunMusic 返回无效 JSON（HTTP " + response.statusCode() + "）");
        }
        if (root == null) throw new IOException("FunMusic 返回空响应（HTTP " + response.statusCode() + "）");
        String code = root.path("code").asText("");
        if (response.statusCode() < 200 || response.statusCode() >= 300
                || root.hasNonNull("error") || (!code.isBlank() && !"200".equals(code))) {
            throw new IOException(apiError(root, response.statusCode()));
        }
        String audioUrl = root.path("output").path("audio").path("url").asText("");
        if (audioUrl.isBlank()) throw new IOException("FunMusic 响应缺少 output.audio.url");

        Path downloaded = Files.createTempFile(output.getParent(), ".funmusic_", ".audio");
        Path converted = null;
        try {
            download(audioUrl, downloaded, timeout);
            converted = Files.createTempFile(output.getParent(), ".funmusic_", ".wav");
            ffmpegRunner.run(List.of(ffmpeg, "-y", "-nostdin", "-i", downloaded.toString(),
                    "-map", "0:a:0", "-vn", "-ac", "2", "-ar", "48000",
                    "-c:a", "pcm_s16le", "-f", "wav", converted.toString()),
                    Duration.ofSeconds(120), "FunMusic 音频转码");
            if (Files.size(converted) < 1024) throw new IOException("FunMusic 生成的音频为空或过短");
            Files.move(converted, output, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(downloaded);
            if (converted != null) Files.deleteIfExists(converted);
        }
    }

    /** 支持控制台的域名、兼容模式 Base URL，或完整音乐端点。 */
    URI endpoint() {
        try {
            URI base = URI.create(config.getBaseUrl().trim());
            validateHttpUri(base);
            if (base.getRawQuery() != null) throw new IllegalArgumentException("Base URL 不应带查询参数");
            return new URI(base.getScheme(), null, base.getHost(), base.getPort(), GENERATION_PATH, null, null);
        } catch (IllegalArgumentException | URISyntaxException e) {
            throw new IllegalArgumentException("MUSIC_API_BASE_URL 须为百炼北京业务空间的 HTTP(S) 地址");
        }
    }

    private String configurationError() {
        if (config.getApiKey() == null || config.getApiKey().isBlank()) return "未配置 MUSIC_API_KEY";
        if (config.getBaseUrl() == null || config.getBaseUrl().isBlank()) return "未配置 MUSIC_API_BASE_URL";
        if (config.getModel() == null
                || !List.of("fun-music-v1", "fun-music-preview").contains(config.getModel().trim())) {
            return "MUSIC_API_MODEL 须为 fun-music-v1 或 fun-music-preview";
        }
        if (config.getTimeoutMs() <= 0) return "MUSIC_API_TIMEOUT_MS 必须大于 0";
        try { endpoint(); } catch (IllegalArgumentException e) { return e.getMessage(); }
        return null;
    }

    private void download(String url, Path destination, Duration timeout) throws Exception {
        URI uri;
        try {
            uri = URI.create(url);
            validateHttpUri(uri);
        } catch (IllegalArgumentException e) {
            throw new IOException("FunMusic 返回无效音频下载地址");
        }
        // 使用独立、无认证的下载请求，避免把百炼 Key 传给 OSS 或重定向目标。
        HttpClient client = HttpClient.newBuilder().connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream input = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("下载 FunMusic 音频失败（HTTP " + response.statusCode() + "）");
            }
            long total = 0;
            byte[] buffer = new byte[8192];
            try (OutputStream file = Files.newOutputStream(destination)) {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_AUDIO_BYTES) throw new IOException("FunMusic 音频超过 100MB 下载限制");
                    file.write(buffer, 0, count);
                }
            }
            if (total < 1024) throw new IOException("FunMusic 音频下载结果为空或过小");
        }
    }

    private void validateHttpUri(URI uri) {
        if (uri.getHost() == null || (!"https".equalsIgnoreCase(uri.getScheme())
                && !"http".equalsIgnoreCase(uri.getScheme())) || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null) throw new IllegalArgumentException("无效 HTTP 地址");
    }

    private String apiError(JsonNode root, int status) {
        String code = root.path("code").asText(root.path("error").path("code").asText(""));
        String message = root.path("message").asText(root.path("error").path("message").asText(""));
        String detail = (code + " " + message).trim().replace(config.getApiKey().trim(), "[已隐藏]");
        if (detail.length() > 400) detail = detail.substring(0, 400);
        String hint = status == 401 ? "，请检查 MUSIC_API_KEY 与业务空间是否对应"
                : status == 403 ? "，请确认已在百炼北京地域开通 FunMusic 模型权限" : "";
        return "FunMusic 生成失败（HTTP " + status + "）" + hint
                + (detail.isBlank() ? "" : "：" + detail);
    }
}
