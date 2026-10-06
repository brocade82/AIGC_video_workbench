package com.example.travelvideo.provider;

import lombok.extern.slf4j.Slf4j;
import com.example.travelvideo.service.VoiceLanguage;
import com.example.travelvideo.service.EdgeVoiceCatalog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 免费 Edge TTS 配音提供者：按项目语种生成旁白，无需 API Key。
 */
@Service
@Slf4j
public class EdgeTtsAudioProvider {

    @Value("${free-tts.python-path:../stage2_text_engine/.venv/Scripts/python.exe}")
    private String pythonPath;

    @Value("${free-tts.script-path:scripts/edge_tts_generate.py}")
    private String scriptPath;

    @Value("${free-tts.english-voice:en-US-AriaNeural}")
    private String englishVoice = "en-US-AriaNeural";

    public String generateVoice(String text, String emotion, String outputPath) throws Exception {
        return generateVoice(text, emotion, outputPath, null);
    }

    /** 旁白过长时适度加速；短旁白保持自然语速，剩余镜头时间保留原声。 */
    public String generateVoice(
            String text,
            String emotion,
            String outputPath,
            Double targetDurationSeconds
    ) throws Exception {
        return generateVoice(text, emotion, outputPath, targetDurationSeconds, VoiceLanguage.CHINESE);
    }

    public String generateVoice(String text, String emotion, String outputPath,
                                Double targetDurationSeconds, String language) throws Exception {
        return generateVoice(text, emotion, outputPath, targetDurationSeconds, language, EdgeVoiceCatalog.AUTO);
    }

    public String generateVoice(String text, String emotion, String outputPath,
                                Double targetDurationSeconds, String language, String voiceName) throws Exception {
        String normalizedLanguage = VoiceLanguage.normalize(language);
        String selectedVoice = voiceFor(emotion, normalizedLanguage, voiceName);
        File output = new File(outputPath);
        if (output.getParentFile() != null) {
            Files.createDirectories(output.getParentFile().toPath());
        }
        Path textFile = Files.createTempFile("edge_voice_", ".txt");
        Files.writeString(textFile, text == null ? "" : text, StandardCharsets.UTF_8);
        SpeechStyle speechStyle = speechStyleFor(text, emotion, targetDurationSeconds, normalizedLanguage);
        com.example.travelvideo.service.GenerationInputRecorder.submitted(java.util.Map.of(
                "text", text == null ? "" : text, "language", normalizedLanguage,
                "voice", selectedVoice, "rate", speechStyle.rate(), "pitch", speechStyle.pitch()));

        String lastError = "unknown";
        for (int attempt = 1; attempt <= 3; attempt++) {
            Files.deleteIfExists(output.toPath());
            List<String> command = new ArrayList<>();
            command.add(pythonPath);
            command.add("-u");
            command.add(Paths.get(scriptPath).toAbsolutePath().toString());
            command.add("--text-file");
            command.add(textFile.toAbsolutePath().toString());
            command.add("--output");
            command.add(output.getAbsolutePath());
            command.add("--voice");
            command.add(selectedVoice);
            command.addAll(tuningArguments(speechStyle));

            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            String processOutput = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean finished = process.waitFor(90, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                lastError = "Edge TTS 超时";
            } else if (process.exitValue() != 0) {
                lastError = "Edge TTS 失败: " + processOutput;
            } else if (!output.exists() || output.length() == 0) {
                lastError = "Edge TTS 输出为空: " + processOutput;
            } else {
                log.info("Edge TTS 生成成功: {}，声线 {} ({} bytes)", outputPath, selectedVoice, output.length());
                return outputPath;
            }
            if (attempt < 3) {
                Thread.sleep(attempt * 1000L);
            }
        }
        throw new RuntimeException(lastError);
    }

    List<String> tuningArguments(SpeechStyle speechStyle) {
        // 使用 --option=value，避免 argparse 将 -12% / -2Hz 误判成新的选项。
        return List.of(
                "--rate=" + speechStyle.rate(),
                "--pitch=" + speechStyle.pitch());
    }

    SpeechStyle speechStyleFor(String text, String emotion, Double targetDurationSeconds) {
        return speechStyleFor(text, emotion, targetDurationSeconds, VoiceLanguage.CHINESE);
    }

    SpeechStyle speechStyleFor(String text, String emotion, Double targetDurationSeconds, String language) {
        String value = emotion == null ? "" : emotion.toLowerCase();
        double emotionRate = 0;
        int pitchHz = 0;
        if (value.contains("激昂") || value.contains("欢快") || value.contains("热烈")
                || value.contains("兴奋") || value.contains("happy") || value.contains("exciting")) {
            emotionRate = 6;
            pitchHz = 2;
        } else if (value.contains("庄重") || value.contains("严肃") || value.contains("沉稳")
                || value.contains("serious")) {
            emotionRate = -5;
            pitchHz = -2;
        } else if (value.contains("温暖") || value.contains("温柔") || value.contains("warm")) {
            emotionRate = -2;
        }

        double timingRate = 0;
        if (targetDurationSeconds != null && targetDurationSeconds > 0) {
            double estimatedSeconds = VoiceLanguage.ENGLISH.equals(VoiceLanguage.normalize(language))
                    ? Math.max(0.8, englishWordCount(text) / 2.6)
                    : Math.max(0.8, speechUnits(text) / 4.6);
            timingRate = (estimatedSeconds / targetDurationSeconds - 1.0) * 100.0;
        }
        int ratePercent = (int) Math.round(clamp(Math.max(0, timingRate) + emotionRate, 0, 22));
        int boundedPitch = (int) Math.round(clamp(pitchHz, -4, 4));
        return new SpeechStyle(formatSigned(ratePercent) + "%", formatSigned(boundedPitch) + "Hz");
    }

    private double speechUnits(String text) {
        if (text == null || text.isBlank()) {
            return 1;
        }
        double units = 0;
        for (int codePoint : text.codePoints().toArray()) {
            if (Character.isWhitespace(codePoint)) {
                continue;
            }
            if ((codePoint >= 'a' && codePoint <= 'z') || (codePoint >= 'A' && codePoint <= 'Z')) {
                units += 0.55;
            } else if ("，。！？；：,.!?;:".indexOf(codePoint) >= 0) {
                units += 0.25;
            } else {
                units += 1.0;
            }
        }
        return Math.max(1, units);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private int englishWordCount(String text) {
        return text == null || text.isBlank() ? 1 : text.trim().split("\\s+").length;
    }

    private String formatSigned(int value) {
        return value >= 0 ? "+" + value : Integer.toString(value);
    }

    String voiceFor(String emotion, String language) {
        if (VoiceLanguage.ENGLISH.equals(VoiceLanguage.normalize(language))) {
            if (englishVoice == null || !englishVoice.startsWith("en-")) {
                throw new IllegalArgumentException("Edge 英文音色必须配置为 en- 开头的英语音色");
            }
            return englishVoice;
        }
        if (emotion == null) {
            return "zh-CN-XiaoxiaoNeural";
        }
        String value = emotion.toLowerCase();
        if (value.contains("激昂") || value.contains("庄重") || value.contains("严肃")) {
            return "zh-CN-YunxiNeural";
        }
        if (value.contains("欢快") || value.contains("温暖")) {
            return "zh-CN-XiaoyiNeural";
        }
        return "zh-CN-XiaoxiaoNeural";
    }

    String voiceFor(String emotion, String language, String voiceName) {
        String selected = EdgeVoiceCatalog.normalize(language, voiceName);
        return EdgeVoiceCatalog.AUTO.equals(selected) ? voiceFor(emotion, language) : selected;
    }

    record SpeechStyle(String rate, String pitch) {
    }
}
