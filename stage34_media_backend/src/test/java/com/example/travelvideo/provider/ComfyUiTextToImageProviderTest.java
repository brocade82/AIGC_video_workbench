package com.example.travelvideo.provider;

import com.example.travelvideo.config.ImageModuleProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.travelvideo.LocalHttpFixture;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** 所有请求仅发向本机 HTTP 固件，不调用任何云端服务。 */
class ComfyUiTextToImageProviderTest {
    @TempDir Path temp;
    private LocalHttpFixture server;
    private ImageModuleProperties config;
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger submissions = new AtomicInteger();
    private JsonNode request;
    private boolean multipleOutputs;

    @BeforeEach void prepare() throws Exception {
        server = new LocalHttpFixture();
        server.createContext("/prompt", exchange -> {
            request = json.readTree(exchange.getRequestBody()); submissions.incrementAndGet();
            byte[] bytes = "{\"prompt_id\":\"remote-1\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/history", exchange -> {
            String image = "{\"filename\":\"test.png\",\"subfolder\":\"\",\"type\":\"output\"}";
            String result = "{\"remote-1\":{\"status\":{\"completed\":true},\"outputs\":{\"9\":{\"images\":[" + image + (multipleOutputs ? "," + image : "") + "]}}}}";
            byte[] bytes = result.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        var bytes = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(64, 96, BufferedImage.TYPE_INT_RGB), "png", bytes);
        server.createContext("/view", exchange -> {
            exchange.sendResponseHeaders(200, bytes.size()); exchange.getResponseBody().write(bytes.toByteArray()); exchange.close();
        });
        server.start();
        Path workflow = Files.writeString(temp.resolve("workflow.json"), """
            {"6":{"inputs":{"text":""}},"7":{"inputs":{"text":""}},"3":{"inputs":{"seed":0}},
             "5":{"inputs":{"width":512,"height":512,"batch_size":4}},"9":{"inputs":{}}}
            """);
        config = new ImageModuleProperties(); config.setEnabled(true);
        config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        // 直接使用 Windows 文件路径，验证路径转换。
        config.setWorkflow(workflow.toString()); config.setOutputNode("9");
        config.setInputMappings(Map.of("prompt", "6.text", "negativePrompt", "7.text", "seed", "3.seed",
                "width", "5.width", "height", "5.height", "batchSize", "5.batch_size"));
    }
    @AfterEach void stop() { if (server != null) server.stop(0); }
    private ComfyUiTextToImageProvider provider() { return new ComfyUiTextToImageProvider(config, new DefaultResourceLoader()); }

    @Test void mapsInputsSavesPngAndResumesWithoutSubmittingAgain() throws Exception {
        var input = new WorkbenchImageProvider.Request("西湖远景", "模糊", 64, 96, 123L);
        List<String> submitted = new ArrayList<>(); Path first = temp.resolve("first.png");
        provider().generate(input, first, null, submitted::add);
        assertEquals(List.of("remote-1"), submitted); assertEquals(1, submissions.get());
        assertEquals("西湖远景", request.path("prompt").path("6").path("inputs").path("text").asText());
        assertEquals(123L, request.path("prompt").path("3").path("inputs").path("seed").asLong());
        assertEquals(1, request.path("prompt").path("5").path("inputs").path("batch_size").asInt());
        assertEquals(96, ImageIO.read(first.toFile()).getHeight());
        provider().generate(input, temp.resolve("resumed.png"), "remote-1", submitted::add);
        assertEquals(1, submissions.get()); assertEquals(1, submitted.size());
    }
    @Test void rejectsDisabledServiceWrongDimensionsAndUnexpectedBatchOutput() throws Exception {
        config.setEnabled(false);
        assertThrows(IllegalArgumentException.class, () -> provider().generate(
                new WorkbenchImageProvider.Request("图片", "", 64, 96, 1L), temp.resolve("disabled.png"), null, id -> {}));
        assertEquals(0, submissions.get());
        config.setEnabled(true);
        assertThrows(java.io.IOException.class, () -> provider().generate(
                new WorkbenchImageProvider.Request("图片", "", 96, 64, 1L), temp.resolve("wrong.png"), null, id -> {}));
        assertFalse(Files.exists(temp.resolve("wrong.png")));
        multipleOutputs = true;
        assertThrows(java.io.IOException.class, () -> provider().generate(
                new WorkbenchImageProvider.Request("图片", "", 64, 96, 1L), temp.resolve("multiple.png"), null, id -> {}));
        assertFalse(Files.exists(temp.resolve("multiple.png")));
    }

    @Test void builtInSdxlWorkflowMapsUserInputsAndUsesIndependentSaveImageNode() throws Exception {
        config.setWorkflow("classpath:comfyui/sdxl_t2i_api.json"); config.setOutputNode("8");
        config.setInputMappings(Map.of("prompt", "3.text", "negativePrompt", "4.text", "seed", "6.seed",
                "width", "5.width", "height", "5.height", "batchSize", "5.batch_size"));
        var workflow = provider().workflow(new WorkbenchImageProvider.Request("西湖游船", "模糊", 1344, 768, 45L));
        assertEquals("西湖游船", workflow.path("3").path("inputs").path("text").asText());
        assertEquals("模糊", workflow.path("4").path("inputs").path("text").asText());
        assertEquals(1344, workflow.path("5").path("inputs").path("width").asInt());
        assertEquals(768, workflow.path("5").path("inputs").path("height").asInt());
        assertEquals(45L, workflow.path("6").path("inputs").path("seed").asLong());
        assertEquals("SaveImage", workflow.path("8").path("class_type").asText());
        assertEquals("waiSHUFFLENOOB_vPred20.safetensors", workflow.path("1").path("inputs").path("ckpt_name").asText());
        assertEquals(0, submissions.get());
    }

    @Test void emptyOptionalMappingCanBeDisabledWithoutFallingBackToAnotherInput() throws Exception {
        config.setInputMappings(new LinkedHashMap<>(config.getInputMappings()));
        config.getInputMappings().put("negativePrompt", "");
        assertTrue(config.isConfigured());
        provider().workflow(new WorkbenchImageProvider.Request("西湖", "", 64, 96, 1L));
        assertThrows(IllegalArgumentException.class, () -> provider().workflow(
                new WorkbenchImageProvider.Request("西湖", "模糊", 64, 96, 1L)));
        assertEquals(0, submissions.get());
    }
}
