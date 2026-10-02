package com.example.travelvideo.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "comfyui")
public class ComfyUiConfigProperties {
    private String cloudBaseUrl = "";
    private String cloudApiKey = "";
    private String workflow = "classpath:comfyui/minimax_h3_i2v_api.json";
    private int width = 864;
    private int height = 480;
    private String newCloudBaseUrl = "";
    private String newCloudApiKey = "";
    private String newWorkflow = "classpath:comfyui/minimax_h3_i2v_api_new.json";
    private int newWidth = 864;
    private int newHeight = 480;
    /** landscape/portrait/square -> WIDTHxHEIGHT；未配置时沿用原宽高或交换方向。 */
    private java.util.Map<String, String> aspectSizes = new java.util.LinkedHashMap<>();
    private java.util.Map<String, String> newAspectSizes = new java.util.LinkedHashMap<>();
    private int newGpuCount = 8;
    private String newGpuDevices = "auto";
    private int requestTimeoutMs = 120000;
    private int pollIntervalMs = 5000;
    private int maxWaitMs = 1800000;
}
