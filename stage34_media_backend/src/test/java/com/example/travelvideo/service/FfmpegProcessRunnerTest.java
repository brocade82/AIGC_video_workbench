package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FfmpegProcessRunnerTest {

    private final FfmpegProcessRunner runner = new FfmpegProcessRunner();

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
    void terminatesProcessAfterTimeout() {
        long started = System.nanoTime();

        IOException error = assertThrows(IOException.class, () -> runner.run(
                javaFixtureCommand("5000"), Duration.ofMillis(200), "超时测试"));

        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;
        assertTrue(error.getMessage().contains("超时"));
        assertTrue(error.getMessage().contains("已终止"));
        assertTrue(elapsedMillis < 4_000, "超时进程应在4秒内完成清理");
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
