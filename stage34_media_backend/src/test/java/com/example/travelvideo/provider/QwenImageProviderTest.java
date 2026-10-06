package com.example.travelvideo.provider;

import com.example.travelvideo.LocalHttpFixture;
import com.example.travelvideo.config.ImageModuleProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class QwenImageProviderTest {
    @TempDir Path temp;
    LocalHttpFixture server;
    final ObjectMapper json = new ObjectMapper();
    final AtomicInteger uploads = new AtomicInteger(), submissions = new AtomicInteger();
    JsonNode request;
    QwenImageProvider provider;
    @BeforeEach void setup() throws Exception {
        server = new LocalHttpFixture();
        server.createContext("/upload/image", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(body.contains("name=\"image\"")); assertTrue(body.contains("Content-Type: image/png"));
            String result = "{\"name\":\"input_" + uploads.incrementAndGet() + ".png\",\"subfolder\":\"\",\"type\":\"input\"}";
            byte[] bytes = result.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/prompt", exchange -> {
            request = json.readTree(exchange.getRequestBody()); submissions.incrementAndGet();
            byte[] bytes = "{\"prompt_id\":\"qwen-task\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/history", exchange -> {
            byte[] bytes = "{\"qwen-task\":{\"status\":{\"completed\":true},\"outputs\":{\"38\":{\"images\":[{\"filename\":\"result.png\",\"subfolder\":\"\",\"type\":\"output\"}]}}}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        var output = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(64, 96, BufferedImage.TYPE_INT_RGB), "png", output);
        server.createContext("/view", exchange -> {
            exchange.sendResponseHeaders(200, output.size()); exchange.getResponseBody().write(output.toByteArray()); exchange.close();
        });
        server.start(); var config = new ImageModuleProperties(); config.setEnabled(true);
        config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        provider = new QwenImageProvider(config, new DefaultResourceLoader());
    }
    @AfterEach void stop() { server.stop(0); }
    Path image(String name) throws Exception {
        Path p = temp.resolve(name + ".png"); ImageIO.write(new BufferedImage(64, 96, BufferedImage.TYPE_INT_RGB), "png", p.toFile()); return p;
    }
    WorkbenchImageProvider.Settings settings(boolean optimize) {
        return new WorkbenchImageProvider.Settings(8, 1.3, 0.7, "euler", "simple", "裁剪", "768", optimize, "English");
    }
    @Test void textOnlyMapsEverySettingAndDoesNotLoadStaleTemplateImages() throws Exception {
        var input = new WorkbenchImageProvider.Request("西湖晨光", "模糊", 64, 96, 500,
                "text-to-image", List.of(), null, settings(false));
        provider.generate(input, temp.resolve("text.png"), null, id -> {});
        assertEquals(0, uploads.get()); assertEquals(1, submissions.get());
        var graph = request.path("prompt"); var encode = graph.path("118").path("inputs");
        assertEquals("西湖晨光", encode.path("prompt").asText()); assertEquals("模糊", encode.path("negative_prompt").asText());
        assertEquals(64, encode.path("latent_width").asInt()); assertEquals(96, encode.path("latent_height").asInt());
        assertEquals("裁剪", encode.path("mode").asText()); assertEquals("768", encode.path("ref_image_size").asText());
        assertFalse(encode.has("image_01")); assertFalse(encode.has("mask")); assertFalse(graph.has("179"));
        var sampler = graph.path("12").path("inputs");
        assertEquals(500, sampler.path("seed").asLong()); assertEquals(8, sampler.path("steps").asInt());
        assertEquals(1.3, sampler.path("cfg").asDouble()); assertEquals(0.7, sampler.path("denoise").asDouble());
        assertEquals("euler", sampler.path("sampler_name").asText()); assertEquals("simple", sampler.path("scheduler").asText());
        assertEquals(96, graph.path("200").path("inputs").path("height").asInt());
        assertEquals(96, ImageIO.read(temp.resolve("text.png").toFile()).getHeight());
    }
    @Test void editsWithOrderedReferencesMaskAndOptimizerThenResumesWithoutReuploading() throws Exception {
        var input = new WorkbenchImageProvider.Request("把主图改为夜景", "模糊", 64, 96, 42,
                "image-to-image", List.of(image("first"), image("second")), image("mask"), settings(true));
        var submitted = new ArrayList<String>(); provider.generate(input, temp.resolve("edit.png"), null, submitted::add);
        assertEquals(3, uploads.get()); assertEquals(List.of("qwen-task"), submitted);
        var graph = request.path("prompt"); var encode = graph.path("118").path("inputs");
        assertEquals("300", encode.path("image_01").get(0).asText()); assertEquals("301", encode.path("image_02").get(0).asText());
        assertEquals("input_1.png", graph.path("300").path("inputs").path("image").asText());
        assertEquals("input_2.png", graph.path("301").path("inputs").path("image").asText());
        assertEquals("400", encode.path("mask").get(0).asText()); assertEquals("red", graph.path("400").path("inputs").path("channel").asText());
        var optimize = graph.path("179").path("inputs");
        assertEquals("把主图改为夜景", optimize.path("用户提示词").asText()); assertEquals("English", optimize.path("输出语言").asText());
        assertEquals("300", optimize.path("图像_01").get(0).asText()); assertEquals("固定", optimize.path("种子模式").asText());
        provider.generate(input, temp.resolve("resumed.png"), "qwen-task", submitted::add);
        assertEquals(1, submissions.get()); assertEquals(3, uploads.get());
    }
    @Test void rejectsModeImageMismatchWithoutSubmitting() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> provider.generate(new WorkbenchImageProvider.Request("图片", "", 64, 96, 1,
                "text-to-image", List.of(image("ref")), null, settings(false)), temp.resolve("bad.png"), null, id -> {}));
        assertThrows(IllegalArgumentException.class, () -> provider.generate(new WorkbenchImageProvider.Request("图片", "", 64, 96, 1,
                "image-to-image", List.of(), null, settings(false)), temp.resolve("bad.png"), null, id -> {}));
        assertEquals(0, submissions.get()); assertEquals(0, uploads.get());
    }
}
