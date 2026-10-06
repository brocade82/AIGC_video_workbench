package com.example.travelvideo.provider;

import com.example.travelvideo.LocalHttpFixture;
import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.config.WorkbenchMusicApiConfigProperties;
import com.example.travelvideo.config.XfyunTtsConfigProperties;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import com.example.travelvideo.service.WorkbenchMediaOptionsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** 本机 HTTP 模拟百炼和 OSS，真实 FFmpeg 验证转码；不请求云端服务。 */
class FunMusicProviderTest {
    @TempDir Path temp;
    private LocalHttpFixture server;
    private WorkbenchMusicApiConfigProperties config;
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger submissions = new AtomicInteger();
    private final AtomicInteger downloads = new AtomicInteger();
    private JsonNode request;
    private String apiAuthorization;
    private String downloadAuthorization;
    private int apiStatus = 200;
    private int downloadStatus = 200;
    private String apiResponse;
    private byte[] audio;

    @BeforeEach void prepare() throws Exception {
        audio = wav();
        server = new LocalHttpFixture();
        server.createContext("/api/v1/services/audio/music/generation", exchange -> {
            submissions.incrementAndGet();
            request = json.readTree(exchange.getRequestBody());
            apiAuthorization = exchange.getRequestHeader("Authorization");
            String response = apiResponse == null ? json.writeValueAsString(Map.of(
                    "output", Map.of("audio", Map.of("url", baseUrl() + "/audio?signature=fixture")),
                    "usage", Map.of("duration", 1))) : apiResponse;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(apiStatus, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/audio", exchange -> {
            downloads.incrementAndGet();
            downloadAuthorization = exchange.getRequestHeader("Authorization");
            exchange.sendResponseHeaders(downloadStatus, audio.length);
            exchange.getResponseBody().write(audio); exchange.close();
        });
        server.start();
        config = new WorkbenchMusicApiConfigProperties();
        config.setBaseUrl(baseUrl() + "/compatible-mode/v1");
        config.setApiKey("fixture-key");
        config.setTimeoutMs(5000);
    }

    @AfterEach void stop() { if (server != null) server.stop(0); }
    private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private FunMusicProvider provider() {
        return new FunMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner());
    }
    private void requireFfmpeg() {
        assumeTrue(new FfmpegLocatorService().findFfmpeg() != null, "需要本地 FFmpeg");
    }

    @Test void generatesInstrumentalAndSavesDecodableStereoWavWithoutLeakingKeyToDownload() throws Exception {
        requireFfmpeg();
        Path output = temp.resolve("background_music.wav");
        provider().generate("轻柔古筝，适合西湖旁白", 30, output);
        assertEquals("fun-music-v1", request.path("model").asText());
        assertTrue(request.path("input").path("is_instrumental").asBoolean());
        assertEquals("wav", request.path("input").path("format").asText());
        assertFalse(request.path("input").has("duration"));
        assertFalse(request.path("input").has("lyrics"));
        assertFalse(request.path("input").has("gender"));
        assertEquals("Bearer fixture-key", apiAuthorization);
        assertNull(downloadAuthorization);
        assertEquals(1, submissions.get());
        assertEquals(1, downloads.get());
        try (AudioInputStream decoded = AudioSystem.getAudioInputStream(output.toFile())) {
            assertEquals(48000, decoded.getFormat().getSampleRate());
            assertEquals(2, decoded.getFormat().getChannels());
            assertEquals(16, decoded.getFormat().getSampleSizeInBits());
            assertTrue(decoded.getFrameLength() > 0);
        }
        assertOnlyOutput(output);
    }

    @Test void convertsMp3DownloadToWavAndSupportsPreviewModel() throws Exception {
        requireFfmpeg();
        Path source = Files.write(temp.resolve("source.wav"), audio);
        Path mp3 = temp.resolve("source.mp3");
        new FfmpegProcessRunner().run(List.of(new FfmpegLocatorService().findFfmpeg(),
                "-y", "-i", source.toString(), "-c:a", "libmp3lame", mp3.toString()),
                Duration.ofSeconds(30), "测试 MP3");
        audio = Files.readAllBytes(mp3);
        Files.delete(source); Files.delete(mp3);
        config.setModel("fun-music-preview");
        Path output = temp.resolve("background_music.wav");
        provider().generate("轻音乐", 60, output);
        assertEquals("fun-music-preview", request.path("model").asText());
        assertEquals("RIFF", new String(Files.readAllBytes(output), 0, 4, StandardCharsets.US_ASCII));
        assertOnlyOutput(output);
    }

    @Test void permissionFailureExplainsAccessAndNeverRetriesOrDownloads() throws Exception {
        apiStatus = 403;
        apiResponse = "{\"code\":\"AccessDenied\",\"message\":\"denied fixture-key\"}";
        var locator = mock(FfmpegLocatorService.class);
        when(locator.findFfmpeg()).thenReturn("fixture-ffmpeg");
        var runner = mock(FfmpegProcessRunner.class);
        IOException failure = assertThrows(IOException.class, () -> new FunMusicProvider(config, locator, runner)
                .generate("背景音乐", 30, temp.resolve("failed.wav")));
        assertTrue(failure.getMessage().contains("开通 FunMusic 模型权限"));
        assertFalse(failure.getMessage().contains("fixture-key"));
        assertEquals(1, submissions.get()); assertEquals(0, downloads.get());
        verifyNoInteractions(runner);
        assertDirectoryEmpty();
    }

    @Test void failedDownloadPreservesExistingTrackAndCleansTemporaryFiles() throws Exception {
        downloadStatus = 403;
        Path output = Files.writeString(temp.resolve("existing.wav"), "keep-existing");
        var locator = mock(FfmpegLocatorService.class);
        when(locator.findFfmpeg()).thenReturn("fixture-ffmpeg");
        var runner = mock(FfmpegProcessRunner.class);
        IOException failure = assertThrows(IOException.class,
                () -> new FunMusicProvider(config, locator, runner).generate("背景音乐", 30, output));
        assertTrue(failure.getMessage().contains("下载 FunMusic"));
        assertEquals("keep-existing", Files.readString(output));
        assertEquals(1, submissions.get()); assertEquals(1, downloads.get());
        assertNull(downloadAuthorization);
        verifyNoInteractions(runner);
        assertOnlyOutput(output);
    }

    @Test void invalidAudioFailsDecodeWithoutPublishingPartialOutput() throws Exception {
        requireFfmpeg();
        audio = new byte[2048];
        assertThrows(IOException.class, () -> provider().generate("背景音乐", 30, temp.resolve("failed.wav")));
        assertEquals(1, submissions.get());
        assertDirectoryEmpty();
    }

    @Test void missingFfmpegFailsBeforeBillableRequest() {
        var locator = mock(FfmpegLocatorService.class);
        var runner = mock(FfmpegProcessRunner.class);
        assertThrows(IOException.class, () -> new FunMusicProvider(config, locator, runner)
                .generate("背景音乐", 30, temp.resolve("failed.wav")));
        assertEquals(0, submissions.get()); verifyNoInteractions(runner);
    }

    @Test void normalizesConsoleUrlsAndRejectsInvalidConfigurationBeforeSubmitting() {
        for (String suffix : List.of("", "/", "/compatible-mode/v1", "/api/v1/services/audio/music/generation")) {
            config.setBaseUrl(baseUrl() + suffix);
            assertEquals(baseUrl() + "/api/v1/services/audio/music/generation", provider().endpoint().toString());
        }
        config.setBaseUrl("file:///tmp/music");
        assertFalse(provider().isConfigured());
        config.setBaseUrl(baseUrl()); config.setModel("chat-model");
        assertFalse(provider().isConfigured());
        config.setModel("fun-music-v1"); config.setApiKey("");
        assertFalse(provider().isConfigured());
        assertThrows(IllegalArgumentException.class, () -> provider().generate("背景音乐", 30, temp.resolve("failed.wav")));
        assertEquals(0, submissions.get());
    }

    @Test void musicChoiceReflectsConfigurationAndNeverExposesCredentials() throws Exception {
        var service = new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(),
                new ComfyUiConfigProperties(), new XfyunTtsConfigProperties(), "api", List.of(provider()));
        assertEquals(FunMusicProvider.ID, service.validateMusic(FunMusicProvider.ID));
        assertEquals("none", service.options().get("defaultMusicProvider"));
        String response = json.writeValueAsString(service.options());
        assertTrue(response.contains("FunMusic")); assertFalse(response.contains("fixture-key"));
        config.setApiKey("");
        assertThrows(IllegalArgumentException.class, () -> service.validateMusic(FunMusicProvider.ID));
        @SuppressWarnings("unchecked")
        var options = (List<Map<String, Object>>) service.options().get("musicProviders");
        assertFalse((Boolean) options.get(1).get("available"));
        assertTrue(options.get(1).get("description").toString().contains("MUSIC_API_KEY"));
    }

    private void assertDirectoryEmpty() throws IOException {
        try (var files = Files.list(temp)) { assertEquals(0, files.count()); }
    }
    private void assertOnlyOutput(Path output) throws IOException {
        try (var files = Files.list(temp)) { assertEquals(List.of(output), files.toList()); }
    }
    private byte[] wav() throws IOException {
        byte[] pcm = new byte[16000];
        AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
        try (var audioStream = new AudioInputStream(new ByteArrayInputStream(pcm), format, pcm.length / 2);
             var bytes = new ByteArrayOutputStream()) {
            AudioSystem.write(audioStream, AudioFileFormat.Type.WAVE, bytes);
            return bytes.toByteArray();
        }
    }
}
