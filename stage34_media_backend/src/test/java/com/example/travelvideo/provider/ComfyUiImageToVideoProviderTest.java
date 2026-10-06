package com.example.travelvideo.provider;

import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.service.VideoOutputSettings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import com.sun.net.httpserver.HttpServer;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Iterator;
import java.util.Map;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class ComfyUiImageToVideoProviderTest {
    @Test void technicalDefaultsAndFixedSeedRespectFrameDurationWithoutCfg() throws Exception {
        var provider = new ComfyUiImageToVideoProvider(new ComfyUiConfigProperties(), new DefaultResourceLoader());
        var output = new VideoOutputSettings("16:9", "480P", "cover");
        for (int fps : new int[]{24,25,30}) {
            var workflow = provider.buildConfiguredWorkflow("frame.png", "professional lighting", 7, output, true,
                    new com.example.travelvideo.service.VideoGenerationSettings(fps, 28, 123L));
            assertEquals(fps, workflow.path("91").path("inputs").path("fps").asInt());
            assertEquals(28, workflow.path("9").path("inputs").path("steps").asInt());
            assertEquals(123L, workflow.path("15").path("inputs").path("noise_seed").asLong());
            int frames = workflow.path("104").path("inputs").path("length").asInt();
            assertTrue(frames >= 7 * fps && frames < 7 * fps + 17);
            assertEquals(5, frames % 17);
            assertFalse(workflow.path("16").path("inputs").has("cfg"));
            assertFalse(workflow.path("104").path("inputs").has("negative_prompt"));
        }
        var defaultA = provider.buildConfiguredWorkflow("a.png", "a", 5, output, true, com.example.travelvideo.service.VideoGenerationSettings.defaults());
        var defaultB = provider.buildConfiguredWorkflow("a.png", "a", 5, output, true, com.example.travelvideo.service.VideoGenerationSettings.defaults());
        assertEquals(24, defaultA.path("91").path("inputs").path("fps").asInt());
        assertEquals(20, defaultA.path("9").path("inputs").path("steps").asInt());
        assertFalse(defaultA.path("15").equals(defaultB.path("15")));
        assertThrows(IllegalArgumentException.class, () -> new com.example.travelvideo.service.VideoGenerationSettings(0,20,-1));
        assertThrows(IllegalArgumentException.class, () -> new com.example.travelvideo.service.VideoGenerationSettings(24,51,-1));
        assertThrows(IllegalArgumentException.class, () -> new com.example.travelvideo.service.VideoGenerationSettings(24,20,-2));
    }
    private Path temporary;

    @BeforeEach void prepareWorkspaceTemporary() throws Exception {
        Files.createDirectories(Path.of("target"));
        temporary = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "comfy-workflow-");
    }

    @AfterEach void cleanWorkspaceTemporary() throws Exception {
        assertTrue(temporary.startsWith(Path.of("target").toAbsolutePath().normalize()));
        try (var paths = Files.walk(temporary)) {
            for (Path file : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }

    @Test
    void projectResolutionControlsBothInstancesAndAllAspectRatios() throws Exception {
        var config = new ComfyUiConfigProperties();
        config.getNewAspectSizes().put("landscape", "864x480");
        var provider = new ComfyUiImageToVideoProvider(config, new DefaultResourceLoader());
        for (boolean newInstance : new boolean[]{false, true}) {
            for (String resolution : new String[]{"480P", "720P", "1080P", "2K"}) {
                for (String ratio : new String[]{"16:9", "9:16", "1:1"}) {
                    var output = new VideoOutputSettings(ratio, resolution, "cover");
                    ObjectNode workflow = provider.buildWorkflowForOutput("frame.png", "camera move", 5, output, newInstance);
                    JsonNode inputs = workflow.path("104").path("inputs");
                    int w = inputs.path("width").asInt(), h = inputs.path("height").asInt();
                    assertEquals(0, w % 32); assertEquals(0, h % 32);
                    assertTrue(w >= output.width() && w - output.width() < 32);
                    assertTrue(h >= output.height() && h - output.height() < 32);
                    if (w == output.width() && h == output.height()) {
                        assertEquals(output.width(), w); assertEquals(output.height(), h);
                        assertFalse(workflow.has("workbench_output_crop"));
                    } else {
                        var crop = workflow.path("workbench_output_crop");
                        assertEquals("ImageCrop", crop.path("class_type").asText());
                        assertEquals(output.width(), crop.path("inputs").path("width").asInt());
                        assertEquals(output.height(), crop.path("inputs").path("height").asInt());
                        assertEquals((w - output.width()) / 2, crop.path("inputs").path("x").asInt());
                        assertEquals((h - output.height()) / 2, crop.path("inputs").path("y").asInt());
                        assertEquals("10", crop.path("inputs").path("image").path(0).asText());
                        assertEquals("workbench_output_crop", workflow.path("91").path("inputs").path("images").path(0).asText());
                    }
                    assertEquals("23", workflow.path("91").path("inputs").path("audio").path(0).asText());
                }
            }
        }
        assertEquals(864, config.getNewWidth()); assertEquals(480, config.getNewHeight());
        assertEquals("864x480", config.getNewAspectSizes().get("landscape"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"480P", "2K"})
    void sendsSelectedDimensionsInActualPromptRequestToLocalMockServer(String resolution) throws Exception {
        var captured = new AtomicReference<JsonNode>();
        var mapper = new ObjectMapper();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] movie = new byte[12 * 1024];
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] response;
            if (path.equals("/upload/image")) {
                exchange.getRequestBody().readAllBytes();
                response = "{\"name\":\"uploaded.png\"}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/prompt")) {
                captured.set(mapper.readTree(exchange.getRequestBody()).path("prompt"));
                response = "{\"prompt_id\":\"local-test\"}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/history/local-test")) {
                response = "{\"local-test\":{\"status\":{\"completed\":true},\"outputs\":{\"92\":{\"images\":[{\"filename\":\"video.mp4\",\"type\":\"output\"}]}}}}".getBytes(StandardCharsets.UTF_8);
            } else {
                response = movie;
            }
            exchange.sendResponseHeaders(200, response.length);
            try (var body = exchange.getResponseBody()) { body.write(response); }
        });
        server.start();
        try {
            var config = new ComfyUiConfigProperties();
            config.setNewCloudBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            var provider = new ComfyUiImageToVideoProvider(config, new DefaultResourceLoader());
            Path image = Files.write(temporary.resolve("image.png"), new byte[2048]);
            Path result = temporary.resolve("video.mp4");
            var archive = new com.example.travelvideo.service.GenerationArchiveService(temporary.toString());
            String recordId;
            try (var trace = com.example.travelvideo.service.GenerationInputRecorder.open(archive, 8L, 21L, 2,
                    51L, "VIDEO", "comfyui-cloud-new", Map.of("imagePath", image.toString()))) {
                recordId = trace.id();
                if ("480P".equals(resolution)) provider.generateConfigured(image, "test", 5, result,
                        new VideoOutputSettings("16:9", resolution, "cover"), true, new com.example.travelvideo.service.VideoGenerationSettings(30,28,123));
                else provider.generateNew(image, "test", 5, result, new VideoOutputSettings("16:9", resolution, "cover"));
                trace.complete(result.toString());
            }
            var record = archive.read(8L, recordId);
            JsonNode input = mapper.valueToTree(record.get("input"));
            assertEquals(captured.get(), input.path("workflow").path("prompt"));
            assertEquals("local-test", record.get("remoteTaskId"));
            assertEquals("uploaded.png", input.path("referenceImage").asText());
            assertEquals("480P".equals(resolution) ? 30 : 24, captured.get().path("91").path("inputs").path("fps").asInt());
            assertEquals("480P".equals(resolution) ? 28 : 20, input.path("steps").asInt());
            if ("480P".equals(resolution)) assertEquals(123, input.path("seed").asInt());
            assertEquals("480P".equals(resolution) ? 864 : 2560, captured.get().path("104").path("inputs").path("width").asInt());
            assertEquals("480P".equals(resolution) ? 480 : 1440, captured.get().path("104").path("inputs").path("height").asInt());
            if ("480P".equals(resolution)) {
                var crop = captured.get().path("workbench_output_crop").path("inputs");
                assertEquals(854, crop.path("width").asInt()); assertEquals(480, crop.path("height").asInt());
                assertEquals(5, crop.path("x").asInt());
            }
            assertArrayEquals(movie, Files.readAllBytes(result));
        } finally {
            server.stop(0);
        }
    }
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
