package com.example.travelvideo.provider;

import com.example.travelvideo.LocalHttpFixture;
import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.config.VideoDbMusicConfigProperties;
import com.example.travelvideo.config.XfyunTtsConfigProperties;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import com.example.travelvideo.service.FileValidationService;
import com.example.travelvideo.service.FfmpegLocatorService;
import com.example.travelvideo.service.FfmpegProcessRunner;
import com.example.travelvideo.service.WorkbenchMediaOptionsService;
import com.example.travelvideo.service.WorkbenchMusicService;
import com.example.travelvideo.service.VideoDbMusicPromptService;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** 本机模拟 VideoDB 和 CDN，真实 FFmpeg 转码；不调用任何云端生成 API。 */
class VideoDbMusicProviderTest {
    @org.junit.jupiter.api.io.TempDir Path recordRoot;
    @TempDir Path temp;
    private LocalHttpFixture server;
    private VideoDbMusicConfigProperties config;
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger submissions = new AtomicInteger();
    private final AtomicInteger polls = new AtomicInteger();
    private final AtomicInteger signedUrls = new AtomicInteger();
    private final AtomicInteger downloads = new AtomicInteger();
    private JsonNode submitted;
    private JsonNode urlRequest;
    private String submissionKey;
    private String pollingKey;
    private String urlKey;
    private String downloadKey;
    private int submissionStatus = 200;
    private int downloadStatus = 200;
    private String generationResponse;
    private String pollingResponse = "{\"success\":true,\"status\":\"done\",\"data\":{\"id\":\"a-fixture\",\"collection_id\":\"default\"}}";
    private String urlResponse;
    private byte[] audio;

    @BeforeEach void prepare() throws Exception {
        audio = wav();
        server = new LocalHttpFixture();
        server.createContext("/chat/completions", exchange -> {
            assertEquals("Bearer fixture-translation-key", exchange.getRequestHeader("Authorization"));
            assertNull(exchange.getRequestHeader("x-access-token"));
            respond(exchange, 200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Gentle instrumental music with guzheng harmonics and water ambience\"}}]}");
        });
        server.createContext("/collection/default/generate/audio/", exchange -> {
            submissions.incrementAndGet();
            submissionKey = exchange.getRequestHeader("x-access-token");
            submitted = json.readTree(exchange.getRequestBody());
            respond(exchange, submissionStatus, generationResponse == null
                    ? "{\"success\":true,\"status\":\"processing\",\"data\":{\"id\":\"job-fixture\",\"output_url\":\"" + baseUrl() + "/async-response/job-fixture\"}}"
                    : generationResponse);
        });
        server.createContext("/async-response/job-fixture", exchange -> {
            polls.incrementAndGet(); pollingKey = exchange.getRequestHeader("x-access-token");
            respond(exchange, 200, pollingResponse);
        });
        server.createContext("/audio/a-fixture/generate_url", exchange -> {
            signedUrls.incrementAndGet(); urlKey = exchange.getRequestHeader("x-access-token");
            urlRequest = json.readTree(exchange.getRequestBody());
            respond(exchange, 200, urlResponse == null
                    ? "{\"success\":true,\"data\":{\"signed_url\":\"" + baseUrl() + "/download?signature=fixture\"}}" : urlResponse);
        });
        server.createContext("/download", exchange -> {
            downloads.incrementAndGet(); downloadKey = exchange.getRequestHeader("x-access-token");
            exchange.sendResponseHeaders(downloadStatus, audio.length);
            exchange.getResponseBody().write(audio); exchange.close();
        });
        server.start();
        config = new VideoDbMusicConfigProperties();
        config.setBaseUrl(baseUrl()); config.setApiKey("fixture-key");
        config.setTimeoutMs(5000); config.setPollIntervalMs(5); config.setMaxWaitMs(5000);
        config.getPromptTranslation().setBaseUrl(baseUrl());
        config.getPromptTranslation().setApiKey("fixture-translation-key");
    }

    @AfterEach void stop() { if (server != null) server.stop(0); }
    private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private VideoDbMusicProvider provider() { return new VideoDbMusicProvider(config, new FfmpegLocatorService(), new FfmpegProcessRunner(), new VideoDbMusicPromptService(config)); }
    private VideoDbMusicProvider withMockFfmpeg() {
        var locator = mock(FfmpegLocatorService.class);
        when(locator.findFfmpeg()).thenReturn("fixture-ffmpeg");
        return new VideoDbMusicProvider(config, locator, mock(FfmpegProcessRunner.class), new VideoDbMusicPromptService(config));
    }
    private void requireFfmpeg() { assumeTrue(new FfmpegLocatorService().findFfmpeg() != null, "需要本地 FFmpeg"); }

    @Test void asyncMusicBecomesStereoWavAndApiKeyNeverGoesToCdn() throws Exception {
        requireFfmpeg(); Path output = temp.resolve("background_music.wav");
        var archive = new com.example.travelvideo.service.GenerationArchiveService(recordRoot.toString());
        String recordId;
        try (var trace = com.example.travelvideo.service.GenerationInputRecorder.open(archive, 8L, null, null,
                51L, "MUSIC", "videodb-music", java.util.Map.of("originalPrompt", "舒缓国风，无人声"))) {
            recordId = trace.id(); provider().generate("舒缓国风，无人声", 45, output); trace.complete(output.toString());
        }
        var record = archive.read(8L, recordId);
        var recordedInput = json.valueToTree(record.get("input"));
        assertEquals(submitted.path("prompt"), recordedInput.path("prompt"));
        assertTrue(recordedInput.path("sourcePrompt").asText().contains("舒缓国风"));
        assertFalse(record.toString().contains("fixture-key"));
        assertFalse(record.toString().contains("fixture-translation-key"));
        assertEquals("music", submitted.path("audio_type").asText());
        assertTrue(submitted.path("prompt").asText().contains("guzheng harmonics and water ambience"));
        assertTrue(submitted.path("prompt").asText().contains("no vocals"));
        assertFalse(submitted.path("prompt").asText().matches("(?s).*[\\p{IsHan}].*"));
        assertEquals(45, submitted.path("duration").asInt());
        assertFalse(submitted.has("callback_url"));
        assertEquals("fixture-key", submissionKey); assertEquals("fixture-key", pollingKey);
        assertEquals("fixture-key", urlKey); assertNull(downloadKey);
        assertEquals("mp3", urlRequest.path("format").asText());
        assertEquals("high", urlRequest.path("quality").asText());
        assertEquals(1, submissions.get()); assertEquals(1, polls.get()); assertEquals(1, signedUrls.get());
        try (AudioInputStream decoded = AudioSystem.getAudioInputStream(output.toFile())) {
            assertEquals(48000, decoded.getFormat().getSampleRate());
            assertEquals(2, decoded.getFormat().getChannels()); assertEquals(16, decoded.getFormat().getSampleSizeInBits());
            assertTrue(decoded.getFrameLength() > 0);
        }
        assertOnly(output);
    }

    @Test void synchronousMetadataAndRestStreamUrlAlsoSupportMp3() throws Exception {
        requireFfmpeg();
        Path source = Files.write(temp.resolve("source.wav"), audio);
        Path mp3 = temp.resolve("source.mp3");
        new FfmpegProcessRunner().run(List.of(new FfmpegLocatorService().findFfmpeg(),
                "-y", "-i", source.toString(), "-c:a", "libmp3lame", mp3.toString()), Duration.ofSeconds(30), "测试 MP3");
        audio = Files.readAllBytes(mp3); Files.delete(source); Files.delete(mp3);
        generationResponse = "{\"success\":true,\"data\":{\"id\":\"a-fixture\",\"collection_id\":\"default\"}}";
        urlResponse = "{\"success\":true,\"data\":{\"stream_url\":\"" + baseUrl() + "/download\"}}";
        Path output = temp.resolve("music.wav"); provider().generate("舒缓钢琴", 60, output);
        assertEquals(0, polls.get()); assertEquals(1, submissions.get());
        assertEquals("RIFF", new String(Files.readAllBytes(output), 0, 4, StandardCharsets.US_ASCII));
        assertOnly(output);
    }

    @Test void sdkNestedResponseAndJobIdWithoutOutputUrlAreSupported() throws Exception {
        requireFfmpeg();
        generationResponse = "{\"success\":true,\"status\":\"processing\",\"data\":{\"id\":\"job-fixture\"}}";
        pollingResponse = "{\"status\":\"complete\",\"response\":{\"success\":true,\"data\":{\"id\":\"a-fixture\",\"collection_id\":\" default \"}}}";
        provider().generate("钢琴", 30, temp.resolve("music.wav"));
        assertEquals(1, polls.get()); assertEquals(1, downloads.get());
    }

    @Test void cachedMusicAndRecompositionReuseVideoDbAudioWithoutNewSubmission() throws Exception {
        requireFfmpeg();
        Project project = new Project(); project.setId(77L); project.setDuration("30s");
        project.setMusicProvider(VideoDbMusicProvider.ID); project.setMusicPrompt("轻柔古筝");
        Storyboard shot = new Storyboard(); shot.setDuration(5);
        var repository = mock(StoryboardRepository.class);
        when(repository.findByProjectIdOrderBySceneNo(77L)).thenReturn(List.of(shot));
        var options = options(provider());
        var service = new WorkbenchMusicService(options, mock(ProjectRepository.class), repository, new FileValidationService());
        service.prepare(project, List.of(shot), temp);
        config.setApiKey(""); // 已生成音频的合成不依赖继续持有平台密钥。
        service.prepare(project, List.of(shot), temp); service.requireExisting(project);
        assertEquals(1, submissions.get()); assertEquals(1, downloads.get());
        assertEquals(project.getMusicPath(), shot.getMusicPath());
        assertOnly(temp.resolve("background_music.wav"));
    }

    @Test void permissionErrorIsClearRedactsKeyAndNeverResubmits() {
        submissionStatus = 403; generationResponse = "{\"success\":false,\"message\":\"denied fixture-key\"}";
        IOException failure = assertThrows(IOException.class,
                () -> withMockFfmpeg().generate("钢琴", 30, temp.resolve("music.wav")));
        assertTrue(failure.getMessage().contains("访问权限")); assertFalse(failure.getMessage().contains("fixture-key"));
        assertEquals(1, submissions.get()); assertEquals(0, polls.get()); assertEquals(0, downloads.get());
    }

    @Test void quotaErrorIsReportedBeforeDownload() {
        submissionStatus = 402; generationResponse = "{\"success\":false,\"message\":\"Insufficient credits\"}";
        IOException failure = assertThrows(IOException.class,
                () -> withMockFfmpeg().generate("钢琴", 30, temp.resolve("music.wav")));
        assertTrue(failure.getMessage().contains("可用额度")); assertEquals(1, submissions.get());
        assertEquals(0, signedUrls.get());
    }

    @Test void failedAsyncTaskDoesNotTreatJobIdAsAudioOrRequestDownload() {
        pollingResponse = "{\"success\":false,\"status\":\"failed\",\"message\":\"Generation failed\"}";
        assertThrows(IOException.class, () -> withMockFfmpeg().generate("钢琴", 30, temp.resolve("music.wav")));
        assertEquals(1, submissions.get()); assertEquals(1, polls.get()); assertEquals(0, signedUrls.get());
    }

    @Test void pollingIsBoundedAndNeverResubmitsGeneration() {
        config.setMaxWaitMs(90); config.setPollIntervalMs(20);
        pollingResponse = "{\"success\":true,\"status\":\"processing\",\"data\":{\"percentage\":50}}";
        long start = System.nanoTime();
        IOException failure = assertThrows(IOException.class,
                () -> withMockFfmpeg().generate("钢琴", 30, temp.resolve("music.wav")));
        assertTrue(failure.getMessage().contains("超时")); assertTrue(Duration.ofNanos(System.nanoTime() - start).toMillis() < 3000);
        assertEquals(1, submissions.get()); assertTrue(polls.get() > 0); assertEquals(0, downloads.get());
    }

    @Test void foreignAsyncUrlIsRejectedBeforeSendingCredentials() {
        generationResponse = "{\"success\":true,\"status\":\"processing\",\"data\":{\"output_url\":\"https://foreign.example/async-response/job-fixture\"}}";
        IOException failure = assertThrows(IOException.class,
                () -> withMockFfmpeg().generate("钢琴", 30, temp.resolve("music.wav")));
        assertTrue(failure.getMessage().contains("不一致")); assertEquals(0, polls.get());
    }

    @Test void failedDownloadPreservesPreviousAudioAndRemovesStagingFiles() throws Exception {
        downloadStatus = 503;
        Path output = Files.write(temp.resolve("music.wav"), wav()); byte[] original = Files.readAllBytes(output);
        assertThrows(IOException.class, () -> withMockFfmpeg().generate("钢琴", 30, output));
        assertArrayEquals(original, Files.readAllBytes(output)); assertOnly(output);
        assertEquals(1, submissions.get());
    }

    @Test void invalidAudioPreservesPreviousTrackAfterRealTranscodeFailure() throws Exception {
        requireFfmpeg(); audio = new byte[2048];
        Path output = Files.write(temp.resolve("music.wav"), wav()); byte[] original = Files.readAllBytes(output);
        assertThrows(IOException.class, () -> provider().generate("钢琴", 30, output));
        assertArrayEquals(original, Files.readAllBytes(output)); assertOnly(output);
    }

    @Test void missingFfmpegOrInvalidInputMakesNoPlatformRequest() {
        var locator = mock(FfmpegLocatorService.class);
        var unavailable = new VideoDbMusicProvider(config, locator, mock(FfmpegProcessRunner.class), new VideoDbMusicPromptService(config));
        assertThrows(IOException.class, () -> unavailable.generate("钢琴", 30, temp.resolve("music.wav")));
        assertThrows(IllegalArgumentException.class, () -> provider().generate(" ", 30, temp.resolve("music.wav")));
        assertThrows(IllegalArgumentException.class, () -> provider().generate("钢琴", 0, temp.resolve("music.wav")));
        assertEquals(0, submissions.get());
    }

    @Test void frontendOptionsReflectVideoDbConfigurationWithoutExposingKey() throws Exception {
        var service = options(provider());
        assertEquals(VideoDbMusicProvider.ID, service.validateMusic(VideoDbMusicProvider.ID));
        assertEquals("none", service.options().get("defaultMusicProvider"));
        JsonNode result = json.valueToTree(service.options());
        assertEquals(VideoDbMusicProvider.ID, result.path("musicProviders").get(1).path("id").asText());
        assertTrue(result.path("musicProviders").get(1).path("available").asBoolean());
        assertFalse(result.toString().contains("fixture-key"));
        config.setApiKey("");
        result = json.valueToTree(service.options());
        assertFalse(result.path("musicProviders").get(1).path("available").asBoolean());
        assertTrue(result.path("musicProviders").get(1).path("description").asText().contains("VIDEODB_API_KEY"));
        assertThrows(IllegalArgumentException.class, () -> service.validateMusic(VideoDbMusicProvider.ID));
    }

    @Test void collectionQueryAndBasePathArePreservedAndInvalidConfigurationIsDisabled() {
        config.setBaseUrl("https://api.fixture.example/gateway/");
        assertEquals("https://api.fixture.example/gateway/audio/a-fixture/generate_url?collection_id=default",
                provider().endpoint("/audio/a-fixture/generate_url?collection_id=default").toString());
        config.setCollectionId("../bad"); assertFalse(provider().isConfigured());
        config.setCollectionId("default"); config.setBaseUrl("https://api.fixture.example?secret=fixture"); assertFalse(provider().isConfigured());
        config.setBaseUrl(baseUrl()); config.setMaxWaitMs(0); assertFalse(provider().isConfigured());
    }

    @Test void translationFailureMakesNoPaidMusicRequest() {
        config.getPromptTranslation().setApiKey("");
        var error = assertThrows(IllegalArgumentException.class,
                () -> withMockFfmpeg().generate("古筝泛音、水声。纯器乐，无人声，适合作为旁白背景。", 15, temp.resolve("music.wav")));
        assertTrue(error.getMessage().contains("LLM_API_KEY"));
        assertEquals(0, submissions.get()); assertEquals(0, signedUrls.get());
    }

    @Test void http200WithNestedBusinessFailureIsNotSuccess() {
        pollingResponse = "{\"status\":\"complete\",\"response\":{\"success\":false,\"message\":\"Failed to generate music.\"}}";
        var error = assertThrows(IOException.class,
                () -> withMockFfmpeg().generate("Soft piano", 15, temp.resolve("music.wav")));
        assertTrue(error.getMessage().contains("Failed to generate music."));
        assertEquals(1, submissions.get()); assertEquals(0, signedUrls.get());
    }

    private WorkbenchMediaOptionsService options(WorkbenchMusicProvider provider) {
        return new WorkbenchMediaOptionsService(new MiniMaxAIConfigProperties(), new ComfyUiConfigProperties(),
                new XfyunTtsConfigProperties(), "api", List.of(provider));
    }
    private void respond(LocalHttpFixture.Exchange exchange, int status, String response) throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
    }
    private void assertOnly(Path output) throws IOException {
        try (var files = Files.list(temp)) { assertEquals(List.of(output), files.toList()); }
    }
    private byte[] wav() throws IOException {
        byte[] pcm = new byte[16000]; AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
        try (var stream = new AudioInputStream(new ByteArrayInputStream(pcm), format, pcm.length / 2);
             var bytes = new ByteArrayOutputStream()) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, bytes); return bytes.toByteArray();
        }
    }
}
