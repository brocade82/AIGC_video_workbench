package com.example.travelvideo.provider;

import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.service.VideoOutputSettings;
import com.example.travelvideo.service.VideoGenerationSettings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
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
import java.util.UUID;
import java.util.Map;

/** Runs the bundled MiniMax H3 first-frame workflow on the self-hosted cloud ComfyUI server. */
@Component
public class ComfyUiImageToVideoProvider {
    private static final long MAX_IMAGE_BYTES = 30L * 1024 * 1024;

    private record Target(String baseUrl, String apiKey, String workflow,
                          int width, int height, int outputWidth, int outputHeight,
                          String configName, boolean newInstance) {}

    private final ComfyUiConfigProperties config;
    private final ResourceLoader resourceLoader;
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpClient client;

    public ComfyUiImageToVideoProvider(ComfyUiConfigProperties config, ResourceLoader resourceLoader) {
        this.config = config;
        this.resourceLoader = resourceLoader;
    }

    public String generate(Path imagePath, String prompt, Integer requestedDuration,
                           Path outputPath) throws Exception {
        return generate(imagePath, prompt, requestedDuration, outputPath, oldTarget());
    }

    public String generateNew(Path imagePath, String prompt, Integer requestedDuration,
                              Path outputPath) throws Exception {
        return generate(imagePath, prompt, requestedDuration, outputPath, newTarget());
    }

    public record Dimensions(int width, int height) {
        public Dimensions {
            if (width < 32 || height < 32 || width > 4096 || height > 4096 || width % 32 != 0 || height % 32 != 0)
                throw new IllegalArgumentException("ComfyUI 视频宽高必须为 32 的倍数且不超过 4096");
        }
    }

    public Dimensions dimensionsFor(String aspectRatio, boolean newInstance) {
        Target base = newInstance ? newTarget() : oldTarget();
        String key = switch (aspectRatio) {
            case "16:9" -> "landscape";
            case "9:16" -> "portrait";
            case "1:1" -> "square";
            default -> throw new IllegalArgumentException("不支持的 ComfyUI 画幅：" + aspectRatio);
        };
        String configured = (newInstance ? config.getNewAspectSizes() : config.getAspectSizes()).get(key);
        int w = base.width(), h = base.height();
        if (configured != null && !configured.isBlank()) {
            if (!configured.trim().matches("\\d+[xX]\\d+")) throw new IllegalArgumentException("ComfyUI 画幅尺寸应为 WIDTHxHEIGHT：" + key);
            String[] parts = configured.trim().toLowerCase(java.util.Locale.ROOT).split("x");
            w = Integer.parseInt(parts[0]); h = Integer.parseInt(parts[1]);
        } else if ("9:16".equals(aspectRatio)) {
            w = Math.min(base.width(), base.height()); h = Math.max(base.width(), base.height());
        } else if ("1:1".equals(aspectRatio)) { w = h = Math.min(base.width(), base.height()); }
        if (("16:9".equals(aspectRatio) && w <= h) || ("9:16".equals(aspectRatio) && w >= h)
                || ("1:1".equals(aspectRatio) && w != h))
            throw new IllegalArgumentException("ComfyUI 配置尺寸与画幅方向不一致：" + key);
        return new Dimensions(w, h);
    }

    private Target targetFor(String aspectRatio, boolean newInstance) {
        Target base = newInstance ? newTarget() : oldTarget();
        Dimensions size = dimensionsFor(aspectRatio, newInstance);
        return new Target(base.baseUrl(), base.apiKey(), base.workflow(), size.width(), size.height(),
                size.width(), size.height(), base.configName(), newInstance);
    }

    /** 项目规格优先于旧的固定尺寸；H3 潜空间需要按 32 像素对齐。 */
    public Dimensions dimensionsFor(VideoOutputSettings output, boolean newInstance) {
        return new Dimensions(alignTo32(output.width()), alignTo32(output.height()));
    }

    private int alignTo32(int value) {
        return (value + 31) / 32 * 32;
    }

    private Target targetFor(VideoOutputSettings output, boolean newInstance) {
        Target base = newInstance ? newTarget() : oldTarget();
        Dimensions size = dimensionsFor(output, newInstance);
        return new Target(base.baseUrl(), base.apiKey(), base.workflow(), size.width(), size.height(),
                output.width(), output.height(), base.configName(), newInstance);
    }

    public String generate(Path image, String prompt, Integer duration, Path output,
                           VideoOutputSettings settings) throws Exception {
        return generate(image, prompt, duration, output, targetFor(settings, false));
    }

    public String generateNew(Path image, String prompt, Integer duration, Path output,
                              VideoOutputSettings settings) throws Exception {
        return generate(image, prompt, duration, output, targetFor(settings, true));
    }

    public String generateConfigured(Path image, String prompt, Integer duration, Path output,
                                     VideoOutputSettings settings, boolean newInstance,
                                     VideoGenerationSettings technical) throws Exception {
        return generate(image, prompt, duration, output, targetFor(settings, newInstance), technical);
    }

    ObjectNode buildWorkflowForOutput(String image, String prompt, Integer duration,
                                      VideoOutputSettings output, boolean newInstance) throws IOException {
        return buildWorkflow(image, prompt, duration, targetFor(output, newInstance));
    }

    public String generate(Path imagePath, String prompt, Integer duration, Path output, String aspectRatio) throws Exception {
        return generate(imagePath, prompt, duration, output, targetFor(aspectRatio, false));
    }

    public String generateNew(Path imagePath, String prompt, Integer duration, Path output, String aspectRatio) throws Exception {
        return generate(imagePath, prompt, duration, output, targetFor(aspectRatio, true));
    }

    ObjectNode buildWorkflowForAspect(String image, String prompt, Integer duration, String aspectRatio, boolean newInstance) throws IOException {
        return buildWorkflow(image, prompt, duration, targetFor(aspectRatio, newInstance));
    }

    private String generate(Path imagePath, String prompt, Integer requestedDuration,
                            Path outputPath, Target target) throws Exception {
        return generate(imagePath, prompt, requestedDuration, outputPath, target, VideoGenerationSettings.defaults());
    }

    private String generate(Path imagePath, String prompt, Integer requestedDuration,
                            Path outputPath, Target target, VideoGenerationSettings technical) throws Exception {
        String baseUrl = endpoint(target);
        Path image = imagePath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(image) || Files.size(image) < 1024 || Files.size(image) > MAX_IMAGE_BYTES) {
            throw new IOException("ComfyUI 首帧图片不存在或大小不在 1KB 至 30MB 之间：" + image);
        }

        String uploadedName = uploadImage(baseUrl, image, target);
        ObjectNode workflow = buildWorkflow(uploadedName, prompt, requestedDuration, target, technical);

        ObjectNode requestBody = mapper.createObjectNode();
        requestBody.set("prompt", workflow);
        requestBody.put("client_id", UUID.randomUUID().toString());
        com.example.travelvideo.service.GenerationInputRecorder.submitted(Map.of(
                "prompt", workflow.path("104").path("inputs").path("prompt").asText(),
                "width", target.width(), "height", target.height(),
                "outputWidth", target.outputWidth(), "outputHeight", target.outputHeight(),
                "referenceImage", uploadedName, "workflow", requestBody,
                "fps", technical.fps(), "steps", technical.steps(), "seed", workflow.path("15").path("inputs").path("noise_seed").asLong()));
        HttpRequest request = request(baseUrl + "/prompt", target)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(requestBody), StandardCharsets.UTF_8))
                .build();
        String promptId = sendJson(request).path("prompt_id").asText("");
        if (promptId.isBlank()) throw new IOException("ComfyUI 未返回 prompt_id；请检查工作流和模型文件");
        com.example.travelvideo.service.GenerationInputRecorder.remoteTask(promptId);

        JsonNode result = awaitResult(baseUrl, promptId, target);
        JsonNode videos = result.path("outputs").path("92").path("images");
        if (!videos.isArray() || videos.isEmpty()) {
            throw new IOException("ComfyUI 已完成任务，但 SaveVideo 节点没有返回视频文件");
        }
        JsonNode video = videos.get(0);
        String filename = video.path("filename").asText("");
        if (!filename.toLowerCase().endsWith(".mp4") || !"output".equals(video.path("type").asText())) {
            throw new IOException("ComfyUI 返回的不是 output 目录中的 MP4：" + filename);
        }
        downloadVideo(baseUrl, video, outputPath.toAbsolutePath().normalize(), target);
        return outputPath.toAbsolutePath().normalize().toString();
    }

    ObjectNode buildWorkflow(String uploadedName, String prompt, Integer requestedDuration) throws IOException {
        return buildWorkflow(uploadedName, prompt, requestedDuration, oldTarget());
    }

    ObjectNode buildNewWorkflow(String uploadedName, String prompt, Integer requestedDuration) throws IOException {
        return buildWorkflow(uploadedName, prompt, requestedDuration, newTarget());
    }

    private ObjectNode buildWorkflow(String uploadedName, String prompt, Integer requestedDuration,
                                     Target target) throws IOException {
        return buildWorkflow(uploadedName, prompt, requestedDuration, target, VideoGenerationSettings.defaults());
    }

    ObjectNode buildConfiguredWorkflow(String image, String prompt, Integer duration, VideoOutputSettings output,
                                      boolean newInstance, VideoGenerationSettings technical) throws IOException {
        return buildWorkflow(image, prompt, duration, targetFor(output, newInstance), technical);
    }

    private ObjectNode buildWorkflow(String uploadedName, String prompt, Integer requestedDuration,
                                     Target target, VideoGenerationSettings technical) throws IOException {
        if (target.width() < 32 || target.height() < 32
                || target.width() % 32 != 0 || target.height() % 32 != 0) {
            throw new IllegalArgumentException("ComfyUI 视频宽高必须为正的 32 的倍数");
        }
        ObjectNode workflow = loadWorkflow(target);
        if (target.newInstance()
                && "MiniMaxH3SPUNETLoader".equals(workflow.path("6").path("class_type").asText())) {
            int gpuCount = config.getNewGpuCount();
            if (gpuCount != 1 && gpuCount != 2 && gpuCount != 4 && gpuCount != 7 && gpuCount != 8) {
                throw new IllegalArgumentException("MiniMax H3 多卡数量只支持 1、2、4、7 或 8");
            }
            String devices = config.getNewGpuDevices();
            devices = devices == null || devices.isBlank() ? "auto" : devices.trim();
            if (!"auto".equals(devices)) {
                String[] ids = devices.split(",", -1);
                if (ids.length != gpuCount || java.util.Arrays.stream(ids).map(String::trim)
                        .anyMatch(id -> !id.matches("\\d+"))
                        || java.util.Arrays.stream(ids).map(String::trim).distinct().count() != gpuCount) {
                    throw new IllegalArgumentException("COMFYUI_NEW_GPU_DEVICES 必须是与 GPU 数量相同且不重复的设备编号，或 auto");
                }
                devices = String.join(",", java.util.Arrays.stream(ids).map(String::trim).toList());
            }
            inputs(workflow, "6").put("world_size", gpuCount);
            inputs(workflow, "6").put("devices", devices);
        }
        inputs(workflow, "114").put("image", uploadedName);
        ObjectNode videoInputs = inputs(workflow, "104");
        videoInputs.put("prompt", prompt == null ? "" : prompt);
        videoInputs.put("width", target.width());
        videoInputs.put("height", target.height());
        int seconds = requestedDuration == null ? 5 : Math.max(5, Math.min(15, requestedDuration));
        int frames = seconds * technical.fps();
        videoInputs.put("length", frames + (5 - frames % 17 + 17) % 17);
        inputs(workflow, "91").put("fps", technical.fps());
        inputs(workflow, "9").put("steps", technical.steps());
        inputs(workflow, "15").put("noise_seed", technical.seed() == -1
                ? UUID.randomUUID().getMostSignificantBits() & VideoGenerationSettings.MAX_SAFE_SEED : technical.seed());
        inputs(workflow, "92").put("filename_prefix", "video/travel_workbench_" + UUID.randomUUID());
        cropAlignedEdges(workflow, target);
        return workflow;
    }

    /** 只裁去模型对齐增加的边缘，在云端保存精确尺寸，不缩放生成画面。 */
    private void cropAlignedEdges(ObjectNode workflow, Target target) throws IOException {
        if (target.width() == target.outputWidth() && target.height() == target.outputHeight()) return;
        String cropId = "workbench_output_crop";
        if (!"CreateVideo".equals(workflow.path("91").path("class_type").asText()) || workflow.has(cropId)) {
            throw new IOException("标准分辨率工作流需要节点 91 为 CreateVideo，且不能占用 " + cropId);
        }
        ObjectNode video = inputs(workflow, "91");
        JsonNode source = video.get("images");
        if (source == null || !source.isArray()) throw new IOException("CreateVideo 缺少 images 连接，无法对齐输出尺寸");
        ObjectNode crop = mapper.createObjectNode();
        crop.put("class_type", "ImageCrop");
        ObjectNode cropInputs = crop.putObject("inputs");
        cropInputs.set("image", source.deepCopy());
        cropInputs.put("width", target.outputWidth());
        cropInputs.put("height", target.outputHeight());
        cropInputs.put("x", (target.width() - target.outputWidth()) / 2);
        cropInputs.put("y", (target.height() - target.outputHeight()) / 2);
        workflow.set(cropId, crop);
        video.putArray("images").add(cropId).add(0);
    }

    private Target oldTarget() {
        return new Target(config.getCloudBaseUrl(), config.getCloudApiKey(), config.getWorkflow(),
                config.getWidth(), config.getHeight(), config.getWidth(), config.getHeight(), "COMFYUI_CLOUD_BASE_URL", false);
    }

    private Target newTarget() {
        return new Target(config.getNewCloudBaseUrl(), config.getNewCloudApiKey(), config.getNewWorkflow(),
                config.getNewWidth(), config.getNewHeight(), config.getNewWidth(), config.getNewHeight(), "COMFYUI_NEW_CLOUD_BASE_URL", true);
    }

    private String endpoint(Target target) {
        String value = target.baseUrl();
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("未配置 " + target.configName());
        }
        String baseUrl = value.trim().replaceAll("/+$", "");
        URI uri = URI.create(baseUrl);
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("ComfyUI 地址必须是 http(s) 服务根地址：" + baseUrl);
        }
        return baseUrl;
    }

    private ObjectNode loadWorkflow(Target target) throws IOException {
        Resource resource = resourceLoader.getResource(target.workflow());
        try (InputStream input = resource.getInputStream()) {
            JsonNode workflow = mapper.readTree(input);
            if (!(workflow instanceof ObjectNode object) || !workflow.has("104") || !workflow.has("114")
                    || !workflow.has("15") || !workflow.has("92")) {
                throw new IOException("ComfyUI 工作流必须是包含 H3、LoadImage、RandomNoise 和 SaveVideo 的 API 格式 JSON");
            }
            return object;
        }
    }

    private ObjectNode inputs(ObjectNode workflow, String id) throws IOException {
        JsonNode node = workflow.path(id).path("inputs");
        if (!(node instanceof ObjectNode object)) throw new IOException("ComfyUI 工作流缺少节点 " + id + " 的 inputs");
        return object;
    }

    private String uploadImage(String baseUrl, Path image, Target target) throws Exception {
        String boundary = "----TravelWorkbench" + UUID.randomUUID().toString().replace("-", "");
        String filename = "first_frame_" + UUID.randomUUID() + ".png";
        byte[] header = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\""
                + filename + "\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] footer = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] source = Files.readAllBytes(image);
        byte[] body = new byte[header.length + source.length + footer.length];
        System.arraycopy(header, 0, body, 0, header.length);
        System.arraycopy(source, 0, body, header.length, source.length);
        System.arraycopy(footer, 0, body, header.length + source.length, footer.length);

        HttpRequest request = request(baseUrl + "/upload/image", target)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
        String name = sendJson(request).path("name").asText("");
        if (name.isBlank()) throw new IOException("ComfyUI 上传首帧成功，但响应缺少文件名");
        return name;
    }

    private JsonNode awaitResult(String baseUrl, String promptId, Target target) throws Exception {
        long deadline = System.nanoTime() + Duration.ofMillis(config.getMaxWaitMs()).toNanos();
        String url = baseUrl + "/history/" + URLEncoder.encode(promptId, StandardCharsets.UTF_8);
        while (System.nanoTime() < deadline) {
            JsonNode history = sendJson(request(url, target).GET().build()).path(promptId);
            if (!history.isMissingNode()) {
                String status = history.path("status").path("status_str").asText("");
                if ("error".equalsIgnoreCase(status)) {
                    throw new IOException("ComfyUI 图生视频失败：" + errorFromStatus(history.path("status")));
                }
                if (history.path("status").path("completed").asBoolean(false)
                        || "success".equalsIgnoreCase(status)) return history;
            }
            Thread.sleep(Math.max(1000, config.getPollIntervalMs()));
        }
        throw new IOException("ComfyUI 图生视频等待超时：" + promptId);
    }

    String errorFromStatus(JsonNode status) {
        JsonNode messages = status.path("messages");
        if (messages.isArray()) {
            for (JsonNode event : messages) {
                if (event.isArray() && event.size() > 1 && "execution_error".equals(event.path(0).asText())) {
                    JsonNode details = event.path(1);
                    String message = details.path("exception_message").asText("").trim();
                    if (!message.isBlank()) {
                        String node = details.path("node_type").asText("");
                        return abbreviate((node.isBlank() ? "" : node + "：") + message, 600);
                    }
                }
            }
        }
        return abbreviate(status.toString(), 600);
    }

    private void downloadVideo(String baseUrl, JsonNode video, Path output, Target target) throws Exception {
        String url = baseUrl + "/view?filename=" + URLEncoder.encode(video.path("filename").asText(), StandardCharsets.UTF_8)
                + "&subfolder=" + URLEncoder.encode(video.path("subfolder").asText(""), StandardCharsets.UTF_8)
                + "&type=output";
        HttpResponse<InputStream> response = httpClient().send(request(url, target).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        Path temporary = output.resolveSibling(output.getFileName() + ".part");
        try (InputStream input = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("下载 ComfyUI 视频失败，HTTP " + response.statusCode());
            }
            Files.createDirectories(output.getParent());
            try {
                Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
                if (Files.size(temporary) < 10 * 1024) throw new IOException("ComfyUI 返回的视频文件过小");
                Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private HttpRequest.Builder request(String url, Target target) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(config.getRequestTimeoutMs()));
        if (target.apiKey() != null && !target.apiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + target.apiKey().trim());
        }
        return builder;
    }

    private JsonNode sendJson(HttpRequest request) throws Exception {
        HttpResponse<String> response;
        try {
            response = httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IOException("无法连接 ComfyUI：" + request.uri() + "；请确认服务已启动且地址/端口可访问", e);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("ComfyUI 请求失败，HTTP " + response.statusCode() + "："
                    + abbreviate(response.body(), 600));
        }
        try {
            return mapper.readTree(response.body());
        } catch (IOException e) {
            throw new IOException("ComfyUI 返回的不是 JSON：" + abbreviate(response.body(), 200), e);
        }
    }

    private String abbreviate(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit - 3) + "...";
    }

    private synchronized HttpClient httpClient() {
        if (client == null) {
            client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(config.getRequestTimeoutMs()))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        }
        return client;
    }
}
