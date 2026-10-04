package com.example.travelvideo.service;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 统一执行 FFmpeg：持续读取输出防止管道阻塞，限制最长运行时间，
 * 并在超时或线程中断时终止 FFmpeg 及其子进程。
 */
@Service
public class FfmpegProcessRunner {

    private static final int MAX_ERROR_LOG_CHARACTERS = 4_000;

    @Value("${workbench.video.decode-threads:2}")
    private int decodeThreads = 2;
    @Value("${workbench.video.encode-threads:2}")
    private int encodeThreads = 2;
    @Value("${workbench.video.filter-threads:1}")
    private int filterThreads = 1;
    @Value("${workbench.video.max-concurrent-processes:1}")
    private int maxConcurrentProcesses = 1;
    private Semaphore processSlots;

    public String run(List<String> command, Duration timeout, String operation) throws IOException {
        if (command == null || command.isEmpty()) {
            throw new IOException("FFmpeg 命令为空: " + operation);
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IOException("FFmpeg 超时时间无效: " + operation);
        }

        Semaphore slots = slots();
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(operation + "等待本地合成资源时被中断", e);
        }
        try {
            return runProcess(withThreadLimits(command), timeout, operation);
        } finally {
            slots.release();
        }
    }

    private synchronized Semaphore slots() throws IOException {
        if (processSlots == null) {
            if (maxConcurrentProcesses < 1 || maxConcurrentProcesses > 4
                    || decodeThreads < 1 || decodeThreads > 16
                    || encodeThreads < 1 || encodeThreads > 16
                    || filterThreads < 1 || filterThreads > 16) {
                throw new IOException("本地视频线程数必须为 1 至 16，进程并发数必须为 1 至 4");
            }
            processSlots = new Semaphore(maxConcurrentProcesses, true);
        }
        return processSlots;
    }

    List<String> withThreadLimits(List<String> command) {
        String executable = java.nio.file.Path.of(command.get(0)).getFileName().toString();
        if (!executable.equalsIgnoreCase("ffmpeg.exe") && !executable.equalsIgnoreCase("ffmpeg")) {
            return command; // 进程生命周期测试使用 Java 夹具。
        }
        List<String> bounded = new ArrayList<>();
        bounded.add(command.get(0));
        bounded.addAll(List.of("-filter_threads", String.valueOf(filterThreads),
                "-filter_complex_threads", String.valueOf(filterThreads)));
        for (int i = 1; i < command.size(); i++) {
            if ("-i".equals(command.get(i))) {
                bounded.addAll(List.of("-threads", String.valueOf(decodeThreads)));
            }
            if (i == command.size() - 1) {
                bounded.addAll(List.of("-threads:v", String.valueOf(encodeThreads), "-threads:a", "1"));
            }
            bounded.add(command.get(i));
        }
        return bounded;
    }

    private String runProcess(List<String> command, Duration timeout, String operation) throws IOException {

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
