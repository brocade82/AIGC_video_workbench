package com.example.travelvideo.provider;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniMaxMediaProviderTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private Path testDir;

    @AfterEach
    void cleanUp() throws IOException {
        if (server != null) server.stop(0);
        if (testDir != null) {
            Files.deleteIfExists(testDir.resolve("scene.mp4"));
            Files.deleteIfExists(testDir.resolve("start.png"));
            Files.deleteIfExists(testDir);
        }
    }

    @Test
    void submitsFirstFramePollsAndDownloadsMiniMaxVideo() throws Exception {
        testDir = Path.of("target", "test-work", "minimax-media-provider").toAbsolutePath().normalize();
        Files.createDirectories(testDir);
        AtomicInteger polls = new AtomicInteger();
        AtomicReference<String> createBody = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        byte[] videoBytes = new byte[12 * 1024];

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/video_generation", exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            createBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            json(exchange, 200, "{\"task_id\":\"task-1\"}");
        });
        server.createContext("/v2/query/video_generation/task-1", exchange -> {
            int poll = polls.incrementAndGet();
            if (poll == 1) {
                json(exchange, 200, "{\"task\":{\"id\":\"task-1\",\"status\":\"running\"}}");
            } else {
                String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/result.mp4";
                json(exchange, 200, "{\"task\":{\"id\":\"task-1\",\"status\":\"succeeded\","
                        + "\"content\":{\"url\":\"" + url + "\"}}}");
            }
        });
        server.createContext("/result.mp4", exchange -> bytes(exchange, 200, "video/mp4", videoBytes));
        server.start();

        MiniMaxAIConfigProperties properties = new MiniMaxAIConfigProperties();
        properties.setApiKey("test-key");
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        properties.setBaseUrl(base);
        properties.getVideo().setPollIntervalMs(1);
        properties.getVideo().setMaxWaitMs(5000);
        properties.getVideo().setTimeoutMs(5000);

        Path image = testDir.resolve("start.png");
        Files.write(image, new byte[2048]);
        Path output = testDir.resolve("scene.mp4");
        String result = new MiniMaxImageToVideoProvider(properties)
                .generate(image, "西湖晨雾，镜头缓慢推进", 5, output);

        assertEquals(output.toString(), result);
        assertEquals(videoBytes.length, Files.size(output));
        assertEquals("Bearer test-key", auth.get());
        assertEquals(2, polls.get());

        JsonNode request = mapper.readTree(createBody.get());
        assertEquals("MiniMax-H3", request.path("model").asText());
        assertFalse(request.has("input"));
        assertEquals("西湖晨雾，镜头缓慢推进", request.path("content").get(0).path("text").asText());
        JsonNode frame = request.path("content").get(1);
        assertEquals("image_url", frame.path("type").asText());
        assertEquals("first_frame", frame.path("role").asText());
        assertTrue(frame.path("image_url").path("url").asText().startsWith("data:image/png;base64,"));
        assertEquals("768P", request.path("resolution").asText());
        assertEquals("adaptive", request.path("ratio").asText());
        assertEquals(5, request.path("duration").asInt());
    }

    @Test
    void rejectsMissingApiKeyBeforeSendingTask() {
        MiniMaxAIConfigProperties properties = new MiniMaxAIConfigProperties();
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new MiniMaxImageToVideoProvider(properties).generate(
                        Path.of("missing.png"), "test", 5, Path.of("unused.mp4")));
        assertTrue(error.getMessage().contains("MINIMAX_API_KEY"));
    }

    private void json(HttpExchange exchange, int status, String body) throws IOException {
        bytes(exchange, status, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private void bytes(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
