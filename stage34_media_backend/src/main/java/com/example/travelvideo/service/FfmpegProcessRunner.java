package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 统一执行 FFmpeg：持续读取输出防止管道阻塞，限制最长运行时间，
 * 并在超时或线程中断时终止 FFmpeg 及其子进程。
 */
@Service
public class FfmpegProcessRunner {

    private static final int MAX_ERROR_LOG_CHARACTERS = 4_000;

    public String run(List<String> command, Duration timeout, String operation) throws IOException {
        if (command == null || command.isEmpty()) {
            throw new IOException("FFmpeg 命令为空: " + operation);
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IOException("FFmpeg 超时时间无效: " + operation);
        }

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        ExecutorService outputReader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ffmpeg-output-reader");
            thread.setDaemon(true);
            return thread;
        });
        Future<String> outputFuture = outputReader.submit(() ->
                new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        try {
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                terminateProcessTree(process);
                String output = awaitOutput(outputFuture);
                throw new IOException(operation + "超时（" + timeout.toSeconds()
                        + "秒），FFmpeg 已终止。日志: " + tail(output));
            }

            String output = awaitOutput(outputFuture);
            int exitCode = process.exitValue();
            if (exitCode != 0) {
                throw new IOException(operation + "失败（exit=" + exitCode + "）。日志: " + tail(output));
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            terminateProcessTree(process);
            throw new IOException(operation + "被中断，FFmpeg 已终止", e);
        } finally {
            outputReader.shutdownNow();
        }
    }

    private String awaitOutput(Future<String> outputFuture) {
        try {
            return outputFuture.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            outputFuture.cancel(true);
            return "<无法读取 FFmpeg 输出: " + e.getClass().getSimpleName() + ">";
        }
    }

    private void terminateProcessTree(Process process) {
        List<ProcessHandle> descendants = new ArrayList<>(process.descendants().toList());
        Collections.reverse(descendants);
        descendants.forEach(this::destroyQuietly);
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                descendants.forEach(this::destroyForciblyQuietly);
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            descendants.forEach(this::destroyForciblyQuietly);
            process.destroyForcibly();
        }
    }

    private void destroyQuietly(ProcessHandle handle) {
        try {
            handle.destroy();
        } catch (Exception ignored) {
            // Best effort cleanup.
        }
    }

    private void destroyForciblyQuietly(ProcessHandle handle) {
        try {
            handle.destroyForcibly();
        } catch (Exception ignored) {
            // Best effort cleanup.
        }
    }

    private String tail(String output) {
        if (output == null || output.isBlank()) {
            return "<无输出>";
        }
        String normalized = output.trim();
        if (normalized.length() <= MAX_ERROR_LOG_CHARACTERS) {
            return normalized;
        }
        return "..." + normalized.substring(normalized.length() - MAX_ERROR_LOG_CHARACTERS);
    }
}
