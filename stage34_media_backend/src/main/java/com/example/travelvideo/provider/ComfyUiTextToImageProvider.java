package com.example.travelvideo.provider;

import com.example.travelvideo.config.ImageModuleProperties;
import com.example.travelvideo.util.ImageModuleHttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

/** 独立文生图工作流；不会使用现有图生视频工作流或默认调用其他平台。 */
@Component
public class ComfyUiTextToImageProvider implements WorkbenchImageProvider {
    protected final ImageModuleProperties config;
    protected final ResourceLoader resources;
    protected final ObjectMapper json = new ObjectMapper();
    public ComfyUiTextToImageProvider(ImageModuleProperties config, ResourceLoader resources) {
        this.config = config; this.resources = resources;
    }
    public String id() { return "comfyui-text-to-image"; }
    public String label() { return config.getModelLabel(); }
    public boolean isConfigured() { return config.isConfigured(); }
    public void generate(Request input, Path output, String resume, Consumer<String> submitted) throws Exception {
        if (!isConfigured()) throw new IllegalArgumentException("云端文生图服务尚未配置");
        String base = config.getBaseUrl().replaceAll("/+$", "");
        String promptId = resume;
        if (promptId != null && !promptId.isBlank()) {
            JsonNode previous = get(base + "/history/" + encode(promptId)).path(promptId);
            // 仅明确失败的云端任务可以在用户点击重试后重新提交；正在执行或结果未知时复用原任务。
            if ("error".equals(previous.path("status").path("status_str").asText())) promptId = null;
        }
        if (promptId == null || promptId.isBlank()) {
            ObjectNode workflow = workflow(input);
            ObjectNode body = json.createObjectNode(); body.set("prompt", workflow);
            body.put("client_id", UUID.randomUUID().toString());
            var response = ImageModuleHttpClient.exchange("POST", base + "/prompt", json.writeValueAsString(body),
                    config.getApiKey(), config.getTimeoutMs(), 2 * 1024 * 1024);
            if (response.status() / 100 != 2) throw new java.io.IOException("文生图提交失败，HTTP " + response.status());
            JsonNode result = json.readTree(response.body()); promptId = result.path("prompt_id").asText();
            if (promptId.isBlank()) throw new java.io.IOException("文生图工作流未返回 prompt_id，请检查模型与节点配置");
            submitted.accept(promptId);
        }
        long deadline = System.nanoTime() + Duration.ofMillis(config.getMaxWaitMs()).toNanos();
        JsonNode image = null;
        while (System.nanoTime() < deadline) {
            JsonNode result = get(base + "/history/" + encode(promptId)).path(promptId);
            if ("error".equals(result.path("status").path("status_str").asText()))
                throw new java.io.IOException("云端文生图工作流执行失败，请检查模型或节点");
            JsonNode images = result.path("outputs").path(outputNode()).path("images");
            if (images.isArray() && !images.isEmpty()) {
                if (images.size() != 1) throw new java.io.IOException("单次工作流必须保存一张图片，请将 batch_size 设为 1");
                image = images.get(0); break;
            }
            if (result.path("status").path("completed").asBoolean(false))
                throw new java.io.IOException("工作流已结束，但配置的输出节点没有保存图片");
            Thread.sleep(Math.max(100, config.getPollIntervalMs()));
        }
        if (image == null) throw new java.io.IOException("云端生成等待超时，已保留任务标识，可恢复查询");
        String filename = image.path("filename").asText();
        if (!"output".equals(image.path("type").asText()) || filename.isBlank())
            throw new java.io.IOException("文生图必须返回 output 目录中的正式图片");
        String url = base + "/view?filename=" + encode(filename) + "&subfolder="
                + encode(image.path("subfolder").asText()) + "&type=output";
        var download = ImageModuleHttpClient.exchange("GET", url, null, config.getApiKey(), config.getTimeoutMs(), 30 * 1024 * 1024);
        if (download.status() / 100 != 2) throw new java.io.IOException("生成图片下载失败，HTTP " + download.status());
        byte[] bytes = download.body();
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new java.io.IOException("云端返回内容不是可解码图片");
            var reader = readers.next();
            try {
                reader.setInput(stream);
                if (reader.getWidth(0) != input.width() || reader.getHeight(0) != input.height())
                    throw new java.io.IOException("云端图片尺寸与所选尺寸不一致，请检查工作流宽高映射");
                var decoded = reader.read(0);
                Files.createDirectories(output.getParent());
                Path staging = output.resolveSibling(output.getFileName() + ".tmp");
                try {
                    ImageIO.write(decoded, "png", staging.toFile());
                    Files.move(staging, output, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(staging); }
            } finally { reader.dispose(); }
        }
    }
    protected String outputNode() { return config.getOutputNode(); }
    protected ObjectNode workflow(Request input) throws Exception {
        String resource = config.getWorkflow();
        if (!resource.startsWith("file:") && !resource.startsWith("classpath:"))
            resource = Path.of(resource).toAbsolutePath().toUri().toString();
        ObjectNode workflow;
        try (var stream = resources.getResource(resource).getInputStream()) {
            JsonNode loaded = json.readTree(stream);
            if (!loaded.isObject()) throw new IllegalArgumentException("文生图工作流必须为 API 格式 JSON 对象");
            workflow = (ObjectNode) loaded;
        }
        for (var entry : config.getInputMappings().entrySet()) {
            if (entry.getValue() == null || entry.getValue().isBlank()) continue;
            String[] location = entry.getValue().split("\\.", 2);
            if (location.length != 2 || !workflow.path(location[0]).path("inputs").isObject())
                throw new IllegalArgumentException("工作流输入映射无效：" + entry.getKey());
            ObjectNode node = (ObjectNode) workflow.path(location[0]).path("inputs");
            if (!node.has(location[1])) throw new IllegalArgumentException("工作流缺少输入：" + entry.getValue());
            switch (entry.getKey()) {
                case "prompt" -> node.put(location[1], input.prompt());
                case "negativePrompt" -> node.put(location[1], input.negativePrompt());
                case "width" -> node.put(location[1], input.width());
                case "height" -> node.put(location[1], input.height());
                case "seed" -> node.put(location[1], input.seed());
                case "batchSize" -> node.put(location[1], 1);
                default -> throw new IllegalArgumentException("不支持的工作流输入映射：" + entry.getKey());
            }
        }
        String negativeInput = config.getInputMappings().get("negativePrompt");
        if (!input.negativePrompt().isBlank() && (negativeInput == null || negativeInput.isBlank()))
            throw new IllegalArgumentException("当前工作流未配置反向描述输入");
        return workflow;
    }
    private JsonNode get(String url) throws Exception {
        var response = ImageModuleHttpClient.exchange("GET", url, null, config.getApiKey(), config.getTimeoutMs(), 2 * 1024 * 1024);
        if (response.status() / 100 != 2) throw new java.io.IOException("云端状态查询失败，HTTP " + response.status());
        return json.readTree(response.body());
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
