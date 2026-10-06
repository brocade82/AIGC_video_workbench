package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 使用本地 FFmpeg 音频夹具检查真实时长，不调用配音或视频 API。 */
class NarrationPreflightServiceTest {
    private Path root;
    private final FfmpegProcessRunner runner = new FfmpegProcessRunner();
    private final String ffmpeg = Path.of("../tools/ffmpeg.exe").toAbsolutePath().normalize().toString();

    @BeforeEach void setUp() throws Exception {
        assertTrue(Files.isRegularFile(Path.of(ffmpeg)));
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "narration-preflight-");
    }

    @AfterEach void cleanup() throws Exception {
        if (root == null) return;
        assertTrue(root.startsWith(Path.of("target").toAbsolutePath()));
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private NarrationPreflightService service() {
        var locator = mock(FfmpegLocatorService.class);
        when(locator.findFfmpeg()).thenReturn(ffmpeg);
        return new NarrationPreflightService(locator, new FfmpegMediaProbeService(),
                new NarrationTimingService(runner), new VideoTransitionPlanner());
    }

    private Project project() {
        var project = new Project(); project.setDuration("15s"); project.setVoiceLanguage("en");
        return project;
    }

    private List<Storyboard> scenes(double bodySeconds) throws Exception {
        var scenes = new ArrayList<Storyboard>();
        for (int i = 0; i < 3; i++) {
            var scene = new Storyboard(); scene.setSceneNo(i + 1); scene.setDuration(5);
            scene.setShotType(i == 0 ? "片头" : i == 2 ? "片尾" : "正片"); scene.setTransition("叠化");
            Path audio = root.resolve("voice_" + i + ".wav");
            runner.run(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
                    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=24000:duration=" + (i == 1 ? bodySeconds : 1),
                    "-c:a", "pcm_s16le", audio.toString()), Duration.ofSeconds(30), "离线旁白夹具");
            scene.setVoicePath(audio.toString()); scenes.add(scene);
        }
        return scenes;
    }

    @Test void realAudioCanBorrowTimeAndLeavesAuthoredShotsAndOriginalFilesIntact() throws Exception {
        var scenes = scenes(7);
        var bytes = Files.readAllBytes(Path.of(scenes.get(1).getVoicePath()));
        assertDoesNotThrow(() -> service().check(project(), scenes, true));
        assertTrue(scenes.stream().allMatch(s -> s.getDuration() == 5 && s.getRenderedDurationSeconds() == null));
        assertArrayEquals(bytes, Files.readAllBytes(Path.of(scenes.get(1).getVoicePath())));
    }

    @Test void impossibleActualAudioHasLanguageSceneAndDurationBeforeVideoGeneration() throws Exception {
        var failure = assertThrows(IllegalArgumentException.class, () -> service().check(project(), scenes(25), true));
        assertTrue(failure.getMessage().contains("目标 15.000 秒"));
        assertTrue(failure.getMessage().contains("第 2 镜头（英文）实际旁白 25.00 秒"));
        assertTrue(failure.getMessage().contains("精简阶段二台词"));
    }
}
