package com.example.travelvideo.provider;

import com.example.travelvideo.config.XfyunTtsConfigProperties;
import com.example.travelvideo.service.VoiceLanguage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 讯飞在线语音合成流式 WebSocket API，输出与现有 FFmpeg 链路兼容的 16 kHz PCM WAV。 */
@Service
@Slf4j
public class XfyunTtsAudioProvider {
    private static final int SAMPLE_RATE = 16000;
    private static final int MAX_TEXT_BYTES = 8000;

    private final XfyunTtsConfigProperties config;
    private final ObjectMapper mapper = new ObjectMapper();

    public XfyunTtsAudioProvider(XfyunTtsConfigProperties config) {
        this.config = config;
    }

    public String generateVoice(String text, String outputPath) throws Exception {
        return generateVoice(text, outputPath, VoiceLanguage.CHINESE);
    }

    public String generateVoice(String text, String outputPath, String language) throws Exception {
        if (!config.isConfigured()) {
            throw new IllegalStateException("讯飞语音合成未配置 APPID、APIKey 或 APISecret");
        }
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("讯飞语音合成文本不能为空");
        }
        byte[] textBytes = text.getBytes(StandardCharsets.UTF_8);
        if (textBytes.length >= MAX_TEXT_BYTES) {
            throw new IllegalArgumentException("讯飞单次合成文本必须小于 8000 字节，请缩短分镜旁白");
        }
        int timeoutMs = Math.max(1000, config.getTimeoutMs());
        Map<String, Object> request = Map.of(
                "common", Map.of("app_id", config.getAppId()),
                "business", businessParameters(language),
                "data", Map.of("status", 2, "text", Base64.getEncoder().encodeToString(textBytes)));
        AudioListener listener = new AudioListener(mapper);
        WebSocket socket = null;
        try {
            try {
                socket = HttpClient.newHttpClient().newWebSocketBuilder()
                        .connectTimeout(Duration.ofMillis(Math.min(timeoutMs, 10000)))
                        .buildAsync(URI.create(signedUrl(Instant.now())), listener)
                        .get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) {
                // 握手异常可能携带含鉴权参数的 URL，不把异常原文写进任务或日志。
                throw new IOException("讯飞 WebSocket 连接或鉴权失败，请检查密钥、授权和网络");
            }
            try {
                com.example.travelvideo.service.GenerationInputRecorder.submitted(Map.of(
                        "text", text, "language", VoiceLanguage.normalize(language),
                        "business", businessParameters(language)));
                socket.sendText(mapper.writeValueAsString(request), true)
                        .get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) {
                throw new IOException("讯飞语音合成请求发送失败");
            }
            byte[] pcm;
            try {
                pcm = listener.audio().get(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                throw new IOException(cause == null ? "讯飞语音合成失败" : cause.getMessage());
            }
            writeWav(Path.of(outputPath), pcm);
            log.info("讯飞配音生成成功：{} ({} bytes PCM)", outputPath, pcm.length);
            return outputPath;
        } catch (TimeoutException e) {
            throw new IOException("讯飞语音合成超时", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("讯飞语音合成被中断", e);
        } finally {
            if (socket != null) socket.abort();
        }
    }

    Map<String, Object> businessParameters(String language) {
        String voice = VoiceLanguage.ENGLISH.equals(VoiceLanguage.normalize(language))
                ? config.getEnglishVoice() : config.getVoice();
        if (voice == null || voice.isBlank()) {
            throw new IllegalStateException("讯飞英文音色尚未配置，请设置 XFYUN_TTS_ENGLISH_VOICE");
        }
        return Map.of("aue", "raw", "auf", "audio/L16;rate=16000",
                "vcn", voice, "tte", "UTF8", "reg", "2");
    }

    String signedUrl(Instant now) throws Exception {
        URI endpoint = URI.create(config.getEndpoint());
        if (!"wss".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getRawQuery() != null || endpoint.getUserInfo() != null) {
            throw new IllegalArgumentException("讯飞 TTS 接口地址必须是无查询参数的 wss 地址");
        }
        String host = endpoint.getAuthority();
        String date = DateTimeFormatter.RFC_1123_DATE_TIME.format(now.atZone(ZoneOffset.UTC));
        String signatureOrigin = "host: " + host + "\ndate: " + date
                + "\nGET " + endpoint.getRawPath() + " HTTP/1.1";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(config.getApiSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getEncoder().encodeToString(
                mac.doFinal(signatureOrigin.getBytes(StandardCharsets.UTF_8)));
        String authorizationOrigin = "api_key=\"" + config.getApiKey()
                + "\",algorithm=\"hmac-sha256\",headers=\"host date request-line\",signature=\""
                + signature + "\"";
        String authorization = Base64.getEncoder().encodeToString(
                authorizationOrigin.getBytes(StandardCharsets.UTF_8));
        return endpoint + "?authorization=" + URLEncoder.encode(authorization, StandardCharsets.UTF_8)
                + "&date=" + URLEncoder.encode(date, StandardCharsets.UTF_8)
                + "&host=" + URLEncoder.encode(host, StandardCharsets.UTF_8);
    }

    static void writeWav(Path output, byte[] pcm) throws IOException {
        if (pcm == null || pcm.length < 1024 || (pcm.length & 1) != 0) {
            throw new IOException("讯飞返回的 PCM 音频为空或不完整");
        }
        ByteBuffer wav = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(36 + pcm.length);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(16);
        wav.putShort((short) 1);
        wav.putShort((short) 1);
        wav.putInt(SAMPLE_RATE);
        wav.putInt(SAMPLE_RATE * 2);
        wav.putShort((short) 2);
        wav.putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII));
        wav.putInt(pcm.length);
        wav.put(pcm);
        Path target = output.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "xfyun_voice_", ".wav");
        try {
            Files.write(temp, wav.array());
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static final class AudioListener implements WebSocket.Listener {
        private final ObjectMapper mapper;
        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> audio = new CompletableFuture<>();

        private AudioListener(ObjectMapper mapper) {
            this.mapper = mapper;
        }

        private CompletableFuture<byte[]> audio() {
            return audio;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public synchronized CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            try {
                text.append(data);
                if (last) {
                    JsonNode message = mapper.readTree(text.toString());
                    text.setLength(0);
                    int code = message.path("code").asInt(-1);
                    if (code != 0) {
                        throw new IOException("讯飞错误码 " + code + ": " + message.path("message").asText());
                    }
                    JsonNode payload = message.path("data");
                    String chunk = payload.path("audio").asText("");
                    if (!chunk.isEmpty()) pcm.writeBytes(Base64.getDecoder().decode(chunk));
                    if (payload.path("status").asInt(-1) == 2) {
                        audio.complete(pcm.toByteArray());
                    }
                }
            } catch (Exception e) {
                audio.completeExceptionally(e);
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            audio.completeExceptionally(new IOException("讯飞连接提前关闭: " + statusCode));
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            audio.completeExceptionally(new IOException("讯飞语音合成连接中断"));
        }
    }
}
