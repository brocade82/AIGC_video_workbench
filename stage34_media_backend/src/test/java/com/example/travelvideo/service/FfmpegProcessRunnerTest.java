package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FfmpegProcessRunnerTest {

    private final FfmpegProcessRunner runner = new FfmpegProcessRunner();
    @TempDir Path root;

    @Test
    void appliesThreadLimitsToEachDecoderAndEncoder() {
        List<String> command = runner.withThreadLimits(List.of("ffmpeg.exe", "-i", "a.mp4", "-i", "b.mp4", "out.mp4"));
        for (int i = 0; i < command.size(); i++) {
            if (command.get(i).equals("-i")) {
                assertEquals("-threads", command.get(i - 2)); assertEquals("2", command.get(i - 1));
            }
        }
        assertEquals("1", command.get(command.indexOf("-filter_complex_threads") + 1));
        assertEquals("2", command.get(command.indexOf("-threads:v") + 1));
        assertEquals("out.mp4", command.get(command.size() - 1));
    }

    @Test
    void simultaneousRequestsRunOnlyOneChildProcessAtATime() throws Exception {
        Path events = root.resolve("process-events.txt");
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var first = executor.submit(() -> {
                start.await(); return runner.run(eventCommand(events, "A"), Duration.ofSeconds(5), "A");
            });
            var second = executor.submit(() -> {
                start.await(); return runner.run(eventCommand(events, "B"), Duration.ofSeconds(5), "B");
            });
            start.countDown(); first.get(10, TimeUnit.SECONDS); second.get(10, TimeUnit.SECONDS);
            int active = 0, peak = 0;
            for (String event : Files.readAllLines(events)) {
                active += event.startsWith("BEGIN") ? 1 : -1; peak = Math.max(peak, active);
                assertTrue(active >= 0);
            }
            assertEquals(1, peak, "并发合成请求必须共用一个本地进程配额"); assertEquals(0, active);
        } finally { executor.shutdownNow(); }
    }

    private List<String> eventCommand(Path events, String name) {
        var command = new ArrayList<>(javaFixtureCommand("350"));
        command.add(events.toString()); command.add(name); return command;
    }

    @Test
    void returnsOutputForSuccessfulProcess() throws Exception {
        String output = runner.run(javaFixtureCommand("0"), Duration.ofSeconds(5), "测试进程");

        assertTrue(output.contains("completed"));
    }

    @Test
    void rejectsNonZeroExitWithUnifiedMessage() {
        IOException error = assertThrows(IOException.class, () -> runner.run(
                List.of(javaExecutable(), "-definitely-not-a-java-option"),
                Duration.ofSeconds(5),
                "失败测试"));

        assertTrue(error.getMessage().contains("失败测试失败"));
        assertTrue(error.getMessage().contains("exit="));
    }

    @Test
    void terminatesProcessAfterTimeout() throws Exception {
        long started = System.nanoTime();

        IOException error = assertThrows(IOException.class, () -> runner.run(
                javaFixtureCommand("5000"), Duration.ofMillis(200), "超时测试"));

        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
        assertTrue(error.getMessage().contains("超时"));
        assertTrue(error.getMessage().contains("已终止"));
        assertTrue(elapsedMillis < 4_000, "超时进程应在4秒内完成清理");
        assertTrue(runner.run(javaFixtureCommand("0"), Duration.ofSeconds(5), "后续任务").contains("completed"),
                "超时任务必须释放本地进程配额");
    }

    private List<String> javaFixtureCommand(String sleepMillis) {
        return List.of(
                javaExecutable(),
                "-cp",
                Path.of("target", "test-classes").toAbsolutePath().normalize().toString(),
                FfmpegProcessRunnerTestSupport.class.getName(),
                sleepMillis);
    }

    private String javaExecutable() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath().normalize().toString();
    }
}
