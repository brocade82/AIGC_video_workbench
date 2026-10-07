package com.example.travelvideo.service;

import com.example.travelvideo.LocalHttpFixture;
import com.example.travelvideo.config.VideoDbMusicConfigProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VideoDbMusicPromptServiceTest {
    private LocalHttpFixture server;
    private VideoDbMusicConfigProperties config;
    private VideoDbMusicPromptService service;
    private final AtomicInteger calls = new AtomicInteger();
    private JsonNode submitted;
    private int status = 200;
    private String response = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Gentle guzheng harmonics with soft water ambience\"}}]}";

    @BeforeEach void setup() throws Exception {
        server = new LocalHttpFixture();
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            assertEquals("Bearer translation-key", exchange.getRequestHeader("Authorization"));
            assertNull(exchange.getRequestHeader("x-access-token"));
            submitted = new ObjectMapper().readTree(exchange.getRequestBody());
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start(); config = new VideoDbMusicConfigProperties();
        config.setApiKey("music-key");
        config.getPromptTranslation().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        config.getPromptTranslation().setApiKey("translation-key");
        config.getPromptTranslation().setModel("fixture-model");
        config.getPromptTranslation().setTimeoutMs(5000);
        service = new VideoDbMusicPromptService(config);
    }

    @AfterEach void stop() { server.stop(0); }

    @Test void translatesOriginalIntentThenAddsEntirelyEnglishConstraintsAndCachesResult() throws Exception {
        String original = "古筝泛音、水声。纯器乐，无人声，适合作为旁白背景。";
        String prompt = service.prepare(original);
        assertTrue(prompt.contains("guzheng harmonics")); assertTrue(prompt.contains("water ambience"));
        assertTrue(prompt.contains("no vocals")); assertFalse(prompt.matches("(?s).*[\\p{IsHan}].*"));
        assertEquals("古筝泛音、水声", submitted.path("messages").get(1).path("content").asText());
        assertEquals("fixture-model", submitted.path("model").asText());
        assertFalse(submitted.toString().contains("music-key"));
        assertEquals(prompt, service.prepare(original)); assertEquals(1, calls.get());
    }

    @Test void englishInputNeedsNoTranslationCredentialsEvenWithLegacyChineseSuffix() throws Exception {
        config.getPromptTranslation().setApiKey("");
        String prompt = service.prepare("Soft piano, slow tempo。纯器乐，无人声，适合作为旁白背景。");
        assertTrue(prompt.startsWith("Soft piano, slow tempo")); assertTrue(prompt.contains("no vocals"));
        assertFalse(prompt.matches("(?s).*[\\p{IsHan}].*")); assertEquals(0, calls.get());
    }

    @Test void fullFilmTimelineIsSentAsOneBriefWithAPlatformLengthBudget() throws Exception {
        response = "{\"choices\":[{\"message\":{\"content\":\"A continuous 30-second instrumental piece: gentle guzheng from 0-10 seconds, growing strings from 10-25 seconds, then a warm piano ending.\"}}]}";
        String source = "全片连贯配乐；目标 30 秒。1（0–10秒）：古筝，情绪：宁静；2（10–25秒）：弦乐渐强；3（25–30秒）：钢琴，情绪：温暖";
        String prompt = service.prepare(source);
        assertTrue(prompt.contains("0-10 seconds")); assertTrue(prompt.contains("10-25 seconds"));
        assertTrue(prompt.contains("piano ending")); assertTrue(prompt.length() < 2000);
        assertEquals(source, submitted.path("messages").get(1).path("content").asText());
        assertEquals(1, calls.get());
    }

    @Test void failedTranslationDoesNotReturnGenericMusicOrExposeKeysAndCanBeRetried() throws Exception {
        status = 401; response = "{\"message\":\"music-key translation-key\"}";
        IOException failure = assertThrows(IOException.class, () -> service.prepare("古筝泛音"));
        assertTrue(failure.getMessage().contains("HTTP 401"));
        assertFalse(failure.getMessage().contains("translation-key")); assertFalse(failure.getMessage().contains("music-key"));
        assertEquals(1, calls.get());
        status = 200; response = "{\"choices\":[{\"message\":{\"content\":\"Soft guzheng\"}}]}";
        assertTrue(service.prepare("古筝泛音").startsWith("Soft guzheng")); assertEquals(2, calls.get());
    }

    @Test void emptyChineseOrTruncatedModelOutputsAreRejected() {
        for (String body : new String[]{"{}", "{\"choices\":[{\"message\":{\"content\":\"中文未转换\"}}]}",
                "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"Soft guzheng\"}}]}"}) {
            response = body;
            assertThrows(IOException.class, () -> service.prepare("古筝"));
        }
        assertEquals(3, calls.get());
    }

    @Test void missingKeyOrInvalidEndpointFailsBeforeAnyRequest() {
        config.getPromptTranslation().setApiKey("");
        assertThrows(IllegalArgumentException.class, () -> service.prepare("古筝"));
        config.getPromptTranslation().setApiKey("translation-key");
        config.getPromptTranslation().setBaseUrl("https://user:password@example.com/v1");
        assertThrows(IllegalArgumentException.class, () -> service.prepare("古筝"));
        assertEquals(0, calls.get());
    }
}
