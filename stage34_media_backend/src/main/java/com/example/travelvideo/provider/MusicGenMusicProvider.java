package com.example.travelvideo.provider;

import com.example.travelvideo.config.MusicGenConfigProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * MusicGen 本地 AI 音乐生成提供者
 *
 * 通过 transformers 库调用 Facebook MusicGen 模型生成 AI 音乐。
 * 由 Java 通过 ProcessBuilder 调用 Python 脚本来执行模型推理。
 * 生成真实的 WAV 音频文件，不使用任何 Mock 或预置素材。
 */
@Component("musicGenMusicProvider")
@Slf4j
public class MusicGenMusicProvider implements MusicProvider {

    private final MusicGenConfigProperties config;

    public MusicGenMusicProvider(MusicGenConfigProperties config) {
        this.config = config;
    }

    @Override
    public String generateMusic(String emotion, double duration, String outputPath) throws Exception {
        log.info("开始生成 AI 音乐，情感: {}, 时长: {}秒, 输出路径: {}", emotion, duration, outputPath);

        // 确保输出目录存在
        File outputFile = new File(outputPath);
        File parentDir = outputFile.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            boolean created = parentDir.mkdirs();
            if (!created) {
                throw new IOException("无法创建输出目录: " + parentDir.getAbsolutePath());
            }
        }

        // 构建提示词（基于情感和默认风格）
        String prompt = buildPrompt(emotion, duration);

        try {
            // 调用本地 Python MusicGen 脚本
            callMusicGenScript(prompt, outputPath, Math.min((int) Math.ceil(duration), 15));

            // 验证生成的文件
            Path generatedPath = Paths.get(outputPath);
            if (!Files.exists(generatedPath)) {
                throw new IOException("MusicGen 生成的音乐文件不存在: " + outputPath);
            }
            long fileSize = Files.size(generatedPath);
            if (fileSize == 0) {
                throw new IOException("MusicGen 生成的音乐文件为空: " + outputPath);
            }

            log.info("AI 音乐生成成功: {} ({} bytes)", outputPath, fileSize);
            return outputPath;

        } catch (Exception e) {
            log.error("AI 音乐生成失败: {}", e.getMessage(), e);
            throw new Exception("AI 音乐生成失败: " + e.getMessage(), e);
        }
    }

    /**
     * 调用本地 Python MusicGen 脚本
     */
    private void callMusicGenScript(String prompt, String outputPath, int durationSec) throws Exception {
        String pythonPath = config.getPythonPath();
        String scriptPath = config.getScriptPath();

        // 检查 Python 脚本是否存在
        File scriptFile = new File(scriptPath);
        if (!scriptFile.exists()) {
            throw new IOException("MusicGen Python 脚本不存在: " + scriptPath);
        }

        // 构建命令
        ProcessBuilder pb = new ProcessBuilder(
                pythonPath,
                scriptPath,
                "--prompt", prompt,
                "--output", outputPath,
                "--duration", String.valueOf(durationSec)
        );

        // 设置环境变量
        pb.environment().put("PYTHONUNBUFFERED", "1");
        pb.environment().put("TOKENIZERS_PARALLELISM", "false");

        // 重定向错误流到标准输出
        pb.redirectErrorStream(true);

        log.debug("执行命令: {} {} --prompt \"{}\" --output {} --duration {}",
                pythonPath, scriptPath, prompt, outputPath, durationSec);

        // 启动进程
        Process process = pb.start();

        // 读取输出
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
                log.debug("MusicGen: {}", line);
            }
        }

        // 等待完成
        boolean finished = process.waitFor(config.getTimeoutMs(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("MusicGen 脚本执行超时（" + config.getTimeoutMs() + "ms）");
        }

        int exitCode = process.exitValue();
        String outputStr = output.toString();

        // 检查是否有 SUCCESS 标记
        if (exitCode != 0 || !outputStr.contains("SUCCESS:")) {
            // 提取错误信息
            String errorMsg = extractErrorMessage(outputStr);
            throw new IOException("MusicGen 生成失败（exit=" + exitCode + "）: " + errorMsg);
        }
    }

    /**
     * 从输出中提取错误信息
     */
    private String extractErrorMessage(String output) {
        if (output == null || output.isEmpty()) {
            return "无输出信息";
        }
        // 提取 ERROR 行
        for (String line : output.split("\n")) {
            if (line.startsWith("ERROR:")) {
                return line.substring(6).trim();
            }
        }
        // 返回最后几行
        String[] lines = output.split("\n");
        int start = Math.max(0, lines.length - 3);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            sb.append(lines[i]).append(" ");
        }
        return sb.toString().trim();
    }

    /**
     * 构建音乐生成提示词
     * 根据情感类型生成对应的音乐描述
     */
    private String buildPrompt(String emotion, double duration) {
        if (emotion == null) {
            emotion = "neutral";
        }

        String emotionLower = emotion.toLowerCase();
        String basePrompt;

        switch (emotionLower) {
            case "happy":
            case "joyful":
            case "upbeat":
                basePrompt = "upbeat joyful uplifting music with bright melody and lively rhythm, perfect for travel video";
                break;
            case "sad":
            case "melancholy":
            case "nostalgic":
                basePrompt = "melancholy emotional contemplative piano music with soft strings, gentle and touching";
                break;
            case "calm":
            case "peaceful":
            case "relaxing":
                basePrompt = "peaceful relaxing ambient music with soft piano and gentle pads, serene atmosphere";
                break;
            case "exciting":
            case "energetic":
            case "dynamic":
                basePrompt = "energetic dynamic adventurous orchestral music with strong rhythm, epic and inspiring";
                break;
            case "inspiring":
            case "epic":
            case "grand":
                basePrompt = "inspiring epic orchestral music with strings and brass, uplifting and grand, perfect for travel documentary";
                break;
            case "warm":
            case "gentle":
            case "tender":
                basePrompt = "warm gentle acoustic guitar music with soft melody, cozy and heartwarming atmosphere";
                break;
            case "neutral":
            default:
                basePrompt = "pleasant background music with gentle rhythm and warm melody, suitable for travel video";
                break;
        }

        return basePrompt;
    }
}