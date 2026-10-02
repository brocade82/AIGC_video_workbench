package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Uses the bundled FFmpeg executable to inspect media streams before rendering.
 * FFmpeg exits with a non-zero status when invoked without an output, so the
 * probe result is parsed from its diagnostic output instead of the exit code.
 */
@Service
public class FfmpegMediaProbeService {

    private static final Pattern DURATION_PATTERN = Pattern.compile(
            "Duration:\\s*(\\d{2}):(\\d{2}):(\\d{2}(?:\\.\\d+)?)");
    private static final Pattern VIDEO_STREAM_PATTERN = Pattern.compile(
            "(?m)^\\s*Stream #.*Video:");
    private static final Pattern AUDIO_STREAM_PATTERN = Pattern.compile(
            "(?m)^\\s*Stream #.*Audio:");
    private static final Pattern PROGRESS_FRAME_PATTERN = Pattern.compile(
            "(?m)^frame=(\\d+)\\s*$");

    public MediaInfo probe(String ffmpeg, Path mediaPath) throws IOException {
        if (ffmpeg == null || ffmpeg.isBlank()) {
            throw new IOException("FFmpeg 路径为空，无法探测媒体信息");
        }
        if (mediaPath == null || !Files.isRegularFile(mediaPath)) {
            throw new IOException("媒体文件不存在，无法探测: " + mediaPath);
        }

        Process process = new ProcessBuilder(List.of(
                ffmpeg,
                "-hide_banner",
                "-i",
                mediaPath.toAbsolutePath().normalize().toString()))
                .redirectErrorStream(true)
                .start();
        try {
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("媒体探测超时: " + mediaPath);
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return parseProbeOutput(output, mediaPath);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("媒体探测被中断: " + mediaPath, e);
        }
    }

    /**
     * 尝试在指定时间点之后解码一帧。容器总时长可能由音频撑长，只有该检查
     * 能确认视频轨没有在配音结束前提前终止。
     */
    public boolean hasVideoFrameAt(String ffmpeg, Path mediaPath, double timestampSeconds) throws IOException {
        if (ffmpeg == null || ffmpeg.isBlank()) {
            throw new IOException("FFmpeg 路径为空，无法验证视频帧");
        }
        if (mediaPath == null || !Files.isRegularFile(mediaPath)) {
            throw new IOException("媒体文件不存在，无法验证视频帧: " + mediaPath);
        }

        String nullOutput = System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT).contains("win") ? "NUL" : "/dev/null";
        Process process = new ProcessBuilder(List.of(
                ffmpeg,
                "-hide_banner",
                "-loglevel", "error",
                "-ss", String.format(Locale.ROOT, "%.3f", Math.max(0, timestampSeconds)),
                "-i", mediaPath.toAbsolutePath().normalize().toString(),
                "-map", "0:v:0",
                "-frames:v", "1",
                "-an",
                "-f", "null",
                "-progress", "pipe:1",
                "-nostats",
                nullOutput))
                .redirectErrorStream(true)
                .start();
        try {
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IOException("视频尾帧验证超时: " + mediaPath);
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return parseProgressHasFrame(output);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("视频尾帧验证被中断: " + mediaPath, e);
        }
    }

    static boolean parseProgressHasFrame(String output) {
        Matcher matcher = PROGRESS_FRAME_PATTERN.matcher(output == null ? "" : output);
        while (matcher.find()) {
            if (Integer.parseInt(matcher.group(1)) > 0) {
                return true;
            }
        }
        return false;
    }

    static MediaInfo parseProbeOutput(String output, Path mediaPath) throws IOException {
        String text = output == null ? "" : output;
        Matcher durationMatcher = DURATION_PATTERN.matcher(text);
        if (!durationMatcher.find()) {
            throw new IOException("无法读取媒体时长: " + mediaPath);
        }

        int hours = Integer.parseInt(durationMatcher.group(1));
        int minutes = Integer.parseInt(durationMatcher.group(2));
        double seconds = Double.parseDouble(durationMatcher.group(3));
        double durationSeconds = hours * 3600.0 + minutes * 60.0 + seconds;
        if (!Double.isFinite(durationSeconds) || durationSeconds <= 0) {
            throw new IOException("媒体时长无效: " + mediaPath);
        }

        Matcher dimensions = Pattern.compile("(?m)^\\s*Stream #.*Video:.*?\\b(\\d{2,5})x(\\d{2,5})\\b").matcher(text);
        int width = 0, height = 0;
        if (dimensions.find()) { width = Integer.parseInt(dimensions.group(1)); height = Integer.parseInt(dimensions.group(2)); }
        return new MediaInfo(
                durationSeconds,
                VIDEO_STREAM_PATTERN.matcher(text).find(),
                AUDIO_STREAM_PATTERN.matcher(text).find(), width, height);
    }

    public record MediaInfo(double durationSeconds, boolean hasVideo, boolean hasAudio, int width, int height) {
        public MediaInfo(double durationSeconds, boolean hasVideo, boolean hasAudio) { this(durationSeconds, hasVideo, hasAudio, 0, 0); }
    }
}
