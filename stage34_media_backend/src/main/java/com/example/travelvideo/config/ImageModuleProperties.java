package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Component
@ConfigurationProperties(prefix = "workbench.images")
public class ImageModuleProperties {
    private boolean enabled = false;
    private String baseUrl = "";
    private String apiKey = "";
    private String workflow = "";
    private String modelLabel = "云端文生图模型";
    /** 如 prompt -> 6.text、negativePrompt -> 7.text、width -> 5.width；只修改配置指定的输入。 */
    private Map<String, String> inputMappings = new LinkedHashMap<>();
    private String outputNode = "";
    private int timeoutMs = 30000;
    private int pollIntervalMs = 2000;
    private int maxWaitMs = 600000;
    private int maxCount = 8;
    private int maxDimension = 2048;
    private int maxPixels = 4194304;
    private String qwenWorkflow = "classpath:comfyui/qwen_image_21_api.json";
    private boolean qwenEnabled = true;
    private String qwenModelLabel = "Qwen Image 2.1";
    public boolean isConfigured() {
        return enabled && !baseUrl.isBlank() && !workflow.isBlank() && !outputNode.isBlank()
                && hasInput("prompt") && hasInput("seed") && hasInput("width") && hasInput("height");
    }
    private boolean hasInput(String key) {
        String value = inputMappings.get(key);
        return value != null && !value.isBlank();
    }
}
