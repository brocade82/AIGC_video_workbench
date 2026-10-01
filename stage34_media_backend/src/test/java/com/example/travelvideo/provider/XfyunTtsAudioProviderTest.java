package com.example.travelvideo.provider;

import com.example.travelvideo.config.XfyunTtsConfigProperties;
import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XfyunTtsAudioProviderTest {

    @Test
    void signedUrlUsesBackendCredentialsAndWebSocketPath() throws Exception {
        XfyunTtsConfigProperties config = new XfyunTtsConfigProperties();
        config.setAppId("test-app");
        config.setApiKey("test-key");
        config.setApiSecret("test-secret");
        String url = new XfyunTtsAudioProvider(config)
                .signedUrl(Instant.parse("2026-09-29T00:00:00Z"));
        URI uri = URI.create(url);
        assertEquals("wss", uri.getScheme());
        assertEquals("tts-api.xfyun.cn", uri.getHost());
        assertEquals("/v2/tts", uri.getPath());
        String encoded = uri.getRawQuery().split("authorization=")[1].split("&")[0];
        String authorization = new String(Base64.getDecoder().decode(
                URLDecoder.decode(encoded, StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(authorization.contains("api_key=\"test-key\""));
        assertTrue(authorization.contains("headers=\"host date request-line\""));
        assertTrue(authorization.contains("signature=\""));
        assertTrue(uri.getRawQuery().contains("date="));
    }

    @Test
    void pcmIsWrittenAsPlayableWavAndIncompleteAudioIsRejected() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("target"), "xfyun-test-");
        Path output = directory.resolve("voice.wav");
        try {
            assertThrows(Exception.class, () -> XfyunTtsAudioProvider.writeWav(output, new byte[4]));
            byte[] pcm = new byte[32000];
            XfyunTtsAudioProvider.writeWav(output, pcm);
            try (AudioInputStream audio = AudioSystem.getAudioInputStream(output.toFile())) {
                assertEquals(16000, audio.getFormat().getSampleRate());
                assertEquals(1, audio.getFormat().getChannels());
                assertEquals(16, audio.getFormat().getSampleSizeInBits());
                assertEquals(16000, audio.getFrameLength());
            }
        } finally {
            Files.deleteIfExists(output);
            Files.deleteIfExists(directory);
        }
    }

    @Test
    void missingCredentialsNeverStartARequest() {
        XfyunTtsAudioProvider provider = new XfyunTtsAudioProvider(new XfyunTtsConfigProperties());
        assertThrows(IllegalStateException.class,
                () -> provider.generateVoice("测试", Path.of("target", "voice.wav").toString()));
    }
}
