package com.example.travelvideo.provider;

import com.example.travelvideo.config.ImageModuleProperties;
import com.example.travelvideo.util.ImageModuleHttpClient;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import java.nio.file.Path;
import java.util.Map;
import com.fasterxml.jackson.core.type.TypeReference;

/** 来自实例内保存的 Qwen 2.1 工作流；文生图不带图片，编辑模式按顺序传入参考图。 */
@Component @Order(0)
public class QwenImageProvider extends ComfyUiTextToImageProvider {
    public QwenImageProvider(ImageModuleProperties config, ResourceLoader resources) { super(config, resources); }
    @Override public String id() { return "comfyui-qwen-image"; }
    @Override public String label() { return config.getQwenModelLabel(); }
    @Override public boolean supportsImageEditing() { return true; }
    @Override public Map<String, Object> options() {
        try (var stream = resources.getResource("classpath:comfyui/qwen_image_21_options.json").getInputStream()) {
            return json.readValue(stream, new TypeReference<Map<String, Object>>() {});
        } catch (Exception error) { throw new IllegalStateException("无法加载 Qwen 参数选项", error); }
    }
    @Override public boolean isConfigured() {
        return config.isEnabled() && config.isQwenEnabled() && !config.getBaseUrl().isBlank() && !config.getQwenWorkflow().isBlank();
    }
    @Override protected String outputNode() { return "38"; }
    @Override protected ObjectNode workflow(Request input) throws Exception {
        String location = config.getQwenWorkflow();
        if (!location.startsWith("classpath:") && !location.startsWith("file:")) location = Path.of(location).toAbsolutePath().toUri().toString();
        ObjectNode graph;
        try (var stream = resources.getResource(location).getInputStream()) { graph = (ObjectNode) json.readTree(stream); }
        ObjectNode encode = inputs(graph, "118"), sample = inputs(graph, "12"), resize = inputs(graph, "200");
        var settings = input.settings();
        encode.put("negative_prompt", input.negativePrompt()); encode.put("latent_width", input.width()); encode.put("latent_height", input.height());
        encode.put("mode", settings.fitMode()); encode.put("ref_image_size", settings.refImageSize());
        sample.put("seed", input.seed()); sample.put("steps", settings.steps()); sample.put("cfg", settings.cfg());
        sample.put("sampler_name", settings.sampler()); sample.put("scheduler", settings.scheduler()); sample.put("denoise", settings.denoise());
        resize.put("width", input.width()); resize.put("height", input.height());
        inputs(graph, "38").put("filename_prefix", "AIGC_Qwen");
        ObjectNode optimizer = inputs(graph, "179");
        optimizer.put("用户提示词", input.prompt()); optimizer.put("种子值", input.seed() % 4294967296L);
        optimizer.put("种子模式", "固定"); optimizer.put("输出语言", settings.optimizerLanguage());
        if (settings.optimizePrompt()) encode.set("prompt", json.createArrayNode().add("179").add(0));
        else { encode.put("prompt", input.prompt()); graph.remove("179"); }
        if ("image-to-image".equals(input.mode())) {
            if (input.referenceImages().isEmpty() || input.referenceImages().size() > 10) throw new IllegalArgumentException("图生图需要 1-10 张参考图");
            for (int i = 0; i < input.referenceImages().size(); i++) {
                String id = String.valueOf(300 + i), slot = String.format("%02d", i + 1);
                ObjectNode loader = graph.putObject(id); loader.put("class_type", "LoadImageGoohai");
                loader.putObject("inputs").put("image", upload(input.referenceImages().get(i))).put("保留透明通道", false);
                encode.set("image_" + slot, json.createArrayNode().add(id).add(0));
                if (settings.optimizePrompt()) optimizer.set("图像_" + slot, json.createArrayNode().add(id).add(0));
            }
            if (input.mask() != null) {
                ObjectNode mask = graph.putObject("400"); mask.put("class_type", "LoadImageMask");
                mask.putObject("inputs").put("image", upload(input.mask())).put("channel", "red");
                encode.set("mask", json.createArrayNode().add("400").add(0));
            }
        } else if (!"text-to-image".equals(input.mode()) || !input.referenceImages().isEmpty() || input.mask() != null)
            throw new IllegalArgumentException("文生图不接受参考图或遮罩");
        return graph;
    }
    private ObjectNode inputs(ObjectNode graph, String id) {
        if (!graph.path(id).path("inputs").isObject()) throw new IllegalArgumentException("Qwen 工作流缺少节点 " + id);
        return (ObjectNode) graph.path(id).path("inputs");
    }
    private String upload(Path image) throws Exception {
        var response = ImageModuleHttpClient.upload(config.getBaseUrl().replaceAll("/+$", "") + "/upload/image", image, config.getApiKey(), config.getTimeoutMs());
        if (response.status() / 100 != 2) throw new java.io.IOException("参考图上传 ComfyUI 失败，HTTP " + response.status());
        var result = json.readTree(response.body()); String name = result.path("name").asText(), folder = result.path("subfolder").asText();
        if (name.isBlank() || !"input".equals(result.path("type").asText())) throw new java.io.IOException("参考图上传没有返回 input 文件");
        return folder.isBlank() ? name : folder + "/" + name;
    }
}
