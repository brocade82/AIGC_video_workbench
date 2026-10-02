package com.example.travelvideo.provider;

import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Iterator;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComfyUiImageToVideoProviderTest {
    @Test
    void perTaskAspectRatioDoesNotMutateSharedProviderConfiguration() throws Exception {
        ComfyUiConfigProperties config = new ComfyUiConfigProperties();
        config.getNewAspectSizes().put("portrait", "576x1024");
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(config, new DefaultResourceLoader());
        ObjectNode portrait = provider.buildWorkflowForAspect("frame.png", "vertical", 5, "9:16", true);
        ObjectNode square = provider.buildWorkflowForAspect("frame.png", "square", 5, "1:1", true);
        assertEquals(576, portrait.path("104").path("inputs").path("width").asInt());
        assertEquals(1024, portrait.path("104").path("inputs").path("height").asInt());
        assertEquals(480, square.path("104").path("inputs").path("width").asInt());
        assertEquals(480, square.path("104").path("inputs").path("height").asInt());
        assertEquals(864, config.getNewWidth()); assertEquals(480, config.getNewHeight());
        config.getNewAspectSizes().put("portrait", "720x1280");
        assertThrows(IllegalArgumentException.class, () -> provider.dimensionsFor("9:16", true));
    }

    @Test
    void cloudEndpointMustBeConfiguredBeforeSendingARequest() {
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(
                new ComfyUiConfigProperties(), new DefaultResourceLoader());
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> provider.generate(null, "prompt", 5, null));
        assertEquals("未配置 COMFYUI_CLOUD_BASE_URL", error.getMessage());
        IllegalStateException newError = assertThrows(IllegalStateException.class,
                () -> provider.generateNew(null, "prompt", 5, null));
        assertEquals("未配置 COMFYUI_NEW_CLOUD_BASE_URL", newError.getMessage());
    }

    @Test
    void bundledH3WorkflowUsesUploadedFirstFrameAndHasValidNodeLinks() throws Exception {
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(
                new ComfyUiConfigProperties(), new DefaultResourceLoader());
        ObjectNode workflow = provider.buildWorkflow("uploaded.png", "slow camera move", 5);

        assertEquals("uploaded.png", workflow.path("114").path("inputs").path("image").asText());
        assertEquals("slow camera move", workflow.path("104").path("inputs").path("prompt").asText());
        assertEquals(124, workflow.path("104").path("inputs").path("length").asInt());
        assertEquals("minimax_h3_ref2va_pruned_int8_convrot.safetensors",
                workflow.path("6").path("inputs").path("unet_name").asText());
        assertEquals("UNETLoader", workflow.path("6").path("class_type").asText());
        assertEquals("mp4", workflow.path("92").path("inputs").path("format").asText());
        assertEquals("auto", workflow.path("92").path("inputs").path("codec").asText());

        Iterator<Map.Entry<String, JsonNode>> nodes = workflow.fields();
        while (nodes.hasNext()) {
            Map.Entry<String, JsonNode> node = nodes.next();
            assertTrue(node.getValue().path("class_type").isTextual());
            Iterator<JsonNode> inputs = node.getValue().path("inputs").elements();
            while (inputs.hasNext()) {
                JsonNode input = inputs.next();
                if (input.isArray() && input.size() == 2 && input.get(0).isTextual()) {
                    assertTrue(workflow.has(input.get(0).asText()), "缺少前置节点 " + input.get(0).asText());
                }
            }
        }
    }

    @Test
    void cloudExecutionErrorReportsTheUnderlyingFailure() throws Exception {
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(
                new ComfyUiConfigProperties(), new DefaultResourceLoader());
        JsonNode status = new ObjectMapper().readTree("""
                {"status_str":"error","messages":[
                  ["execution_start",{"prompt_id":"test"}],
                  ["execution_error",{"node_type":"VAEDecode",
                    "exception_message":"CUDA driver version is insufficient for CUDA runtime version"}]
                ]}
                """);

        assertEquals("VAEDecode：CUDA driver version is insufficient for CUDA runtime version",
                provider.errorFromStatus(status));
    }

    @Test
    void newInstanceUsesItsOwnH3ModelsAndResolution() throws Exception {
        ComfyUiConfigProperties config = new ComfyUiConfigProperties();
        config.setNewWidth(512);
        config.setNewHeight(288);
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(
                config, new DefaultResourceLoader());

        ObjectNode workflow = provider.buildNewWorkflow("new-frame.png", "new instance", 5);
        assertEquals("new-frame.png", workflow.path("114").path("inputs").path("image").asText());
        assertEquals("minimax_h3_fl2va_pruned_int8_convrot.safetensors",
                workflow.path("6").path("inputs").path("unet_name").asText());
        assertEquals("UNETLoader", workflow.path("6").path("class_type").asText());
        assertEquals("minimax_h3_video_vae_fp16.safetensors",
                workflow.path("11").path("inputs").path("vae_name").asText());
        assertEquals(512, workflow.path("104").path("inputs").path("width").asInt());
        assertEquals(288, workflow.path("104").path("inputs").path("height").asInt());
    }

    @Test
    void newInstanceCanUseSeparateEightGpuWorkflow() throws Exception {
        ComfyUiConfigProperties config = new ComfyUiConfigProperties();
        config.setNewWorkflow("classpath:comfyui/minimax_h3_i2v_api_new_8gpu.json");
        config.setNewGpuCount(4);
        config.setNewGpuDevices("0, 1, 4, 5");
        ComfyUiImageToVideoProvider provider = new ComfyUiImageToVideoProvider(
                config, new DefaultResourceLoader());

        ObjectNode workflow = provider.buildNewWorkflow("frame.png", "moving camera", 5);
        assertEquals("MiniMaxH3SPUNETLoader", workflow.path("6").path("class_type").asText());
        assertEquals("minimax_h3_fl2va_pruned_int8_convrot.safetensors",
                workflow.path("6").path("inputs").path("unet_name").asText());
        assertEquals(4, workflow.path("6").path("inputs").path("world_size").asInt());
        assertEquals("0,1,4,5", workflow.path("6").path("inputs").path("devices").asText());
        assertEquals("frame.png", workflow.path("114").path("inputs").path("image").asText());
    }
}
