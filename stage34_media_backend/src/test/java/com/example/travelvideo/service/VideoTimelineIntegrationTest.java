package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.*;

/** 用不同颜色的本地片段检查每个分镜都进入成片，避免只验证容器时长。 */
class VideoTimelineIntegrationTest {

    /** 使用现有项目片段作只读输入，输出只写 JUnit 临时目录，不更新项目或任务。 */
    @Test
    @EnabledIfSystemProperty(named = "video.timeline.real-case", matches = "true")
    void composesReportedTwoKProjectWithBoundedInputsAndKeepsEveryScene() throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        Path originals = Path.of("data/outputs/project_66").toAbsolutePath().normalize();
        List<Integer> durations = List.of(3, 9, 9, 9, 9, 8, 8, 8, 8, 8, 8, 3);
        List<String> transitions = List.of("淡入", "叠化", "切", "叠化", "切", "叠化", "叠化", "叠化", "叠化", "切", "叠化");
        var clips = new ArrayList<String>(); var scenes = new ArrayList<Storyboard>();
        var hashes = new ArrayList<byte[]>();
        for (int i = 0; i < durations.size(); i++) {
            Path clip = originals.resolve("scene_" + (i + 1) + ".mp4"); assertTrue(Files.isRegularFile(clip));
            clips.add(clip.toString()); hashes.add(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(clip)));
            var scene = new Storyboard(); scene.setSceneNo(i + 1);
            if (i < transitions.size()) scene.setTransition(transitions.get(i)); scenes.add(scene);
        }
        var commands = new ArrayList<List<String>>();
        var runner = new FfmpegProcessRunner() {
            @Override public String run(List<String> command, Duration timeout, String operation) throws java.io.IOException {
                commands.add(withThreadLimits(command)); return super.run(command, timeout, operation);
            }
        };
        var probe = new FfmpegMediaProbeService(); var planner = new VideoTransitionPlanner();
        var service = new VideoService(null, null, null, null, probe, planner,
                new VideoMotionTailPlanner(), new SubtitleTimelineService(), null, runner, null, new NarrationTimingService(runner));
        Project project = new Project(); project.setMusicProvider("none"); project.setOutputResolution("2K");
        Path output = root.resolve("2K 空格's 验证/final.mp4");
        double expected = service.composeTimeline(project, scenes, clips, durations, output.toString(), ffmpeg.toString());
        assertEquals(86.36, expected, 0.0001);
        service.validateOutputVideo(output.toString(), ffmpeg.toString(), expected, VideoOutputSettings.from(project));
        var info = probe.probe(ffmpeg.toString(), output);
        assertEquals(2560, info.width()); assertEquals(1440, info.height()); assertTrue(info.hasAudio());
        double timeline = 0;
        for (int i = 0; i < scenes.size(); i++) {
            double sample = durations.get(i) / 2.0;
            byte[] source = decode(ffmpeg, Path.of(clips.get(i)), sample,
                    List.of("-frames:v", "1", "-an", "-vf", "scale=32:18", "-pix_fmt", "rgb24", "-f", "rawvideo"));
            byte[] actual = decode(ffmpeg, output, timeline + sample,
                    List.of("-frames:v", "1", "-an", "-vf", "scale=32:18", "-pix_fmt", "rgb24", "-f", "rawvideo"));
            assertEquals(source.length, actual.length); assertEquals(32 * 18 * 3, actual.length);
            double error = 0;
            for (int channel = 0; channel < source.length; channel++) error += Math.abs((source[channel] & 255) - (actual[channel] & 255));
            assertTrue(error / source.length < 8, "第 " + (i + 1) + " 个镜头必须保留原有画面");
            assertArrayEquals(hashes.get(i), MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(clips.get(i)))));
            timeline += durations.get(i);
            if (i < transitions.size()) timeline -= planner.plan(transitions.get(i), durations.get(i), durations.get(i + 1)).durationSeconds();
        }
        assertTrue(commands.stream().allMatch(command -> command.stream().filter("-i"::equals).count() <= 2));
        assertTrue(commands.stream().allMatch(command -> command.contains("-filter_complex_threads")));
        assertTrue(commands.get(commands.size() - 1).contains("copy"), "最终拼接应直接复制视频，避免重复压制全片");
        try (var files = Files.list(output.getParent())) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith(".timeline-")));
        }
    }

    private static final List<String> COLORS = List.of(
            "0xe03030", "0x30d040", "0x3040e0", "0xe0d030",
            "0xd030d0", "0x30d0d0", "0xd08030", "0x8030d0",
            "0x70b030", "0xb07090", "0x40a090", "0x9090d0");

    @TempDir
    Path root;

    static Stream<Arguments> timelines() {
        var reportedDurations = List.of(8, 8, 8, 8, 7, 7, 7, 7);
        var reportedTransitions = List.of("dissolve", "cut", "cut", "cut", "cut", "dissolve", "cut");
        return Stream.of(
                Arguments.of("reported-eight-scenes", reportedDurations, reportedTransitions, 58.92, false),
                Arguments.of("reported-with-background-music", reportedDurations, reportedTransitions, 58.92, true),
                Arguments.of("twelve-short-dissolves", Collections.nCopies(12, 1),
                        Collections.nCopies(11, "dissolve"), 9.80, false),
                Arguments.of("eight-hard-cuts", Collections.nCopies(8, 2),
                        Collections.nCopies(7, "cut"), 15.72, false),
                Arguments.of("eight-directional-slides", Collections.nCopies(8, 4),
                        List.of("slideleft", "slideright", "slideleft", "slideright", "slideleft", "slideright", "slideleft"),
                        29.48, false),
                Arguments.of("mixed-short-transitions", List.of(1, 1, 1), List.of("cut", ""), 2.76, false),
                Arguments.of("single-scene", List.of(2), List.of(), 2.00, false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("timelines")
    void keepsEverySceneAndAudioThroughEnd(String name, List<Integer> durations,
                                          List<String> transitions, double expectedDuration,
                                          boolean backgroundMusic) throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(ffmpeg));
        var runner = new FfmpegProcessRunner();
        var probe = new FfmpegMediaProbeService();
        var service = new VideoService(null, null, null, null, probe,
                new VideoTransitionPlanner(), new VideoMotionTailPlanner(), new SubtitleTimelineService(),
                null, runner, null, new NarrationTimingService(runner));
        var scenes = new ArrayList<Storyboard>();
        var clips = new ArrayList<String>();
        for (int i = 0; i < durations.size(); i++) {
            Path clip = root.resolve("scene_" + (i + 1) + ".mp4");
            run(runner, ffmpeg, List.of("-f", "lavfi", "-i",
                    "color=c=" + COLORS.get(i) + ":s=320x180:r=25:d=" + durations.get(i),
                    "-f", "lavfi", "-i",
                    "sine=frequency=" + (440 + i * 50) + ":sample_rate=48000:duration=" + durations.get(i),
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-ar", "48000", "-ac", "2", "-shortest", clip.toString()));
            Storyboard scene = new Storyboard();
            scene.setSceneNo(i + 1);
            if (i < transitions.size()) scene.setTransition(transitions.get(i));
            scenes.add(scene);
            clips.add(clip.toString());
        }
        Project project = new Project();
        project.setMusicProvider("none");
        if (backgroundMusic) {
            Path music = root.resolve("background.wav");
            run(runner, ffmpeg, List.of("-f", "lavfi", "-i",
                    "sine=frequency=220:sample_rate=48000:duration=2", "-c:a", "pcm_s16le", music.toString()));
            project.setMusicProvider("platform");
            project.setMusicPath(music.toString());
        }

        Path output = root.resolve("final.mp4");
        assertEquals(expectedDuration, service.composeTimeline(project, scenes, clips, durations,
                output.toString(), ffmpeg.toString()), 0.0001);
        var info = probe.probe(ffmpeg.toString(), output);
        assertTrue(info.hasVideo());
        assertTrue(info.hasAudio());
        assertEquals(expectedDuration, info.durationSeconds(), 0.06);
        assertTrue(probe.hasVideoFrameAt(ffmpeg.toString(), output, expectedDuration - 0.08),
                "最后两帧内仍应有画面，不能由音频撑长容器时长");

        // 分别抽取每个分镜的中部画面；填充或重复旧画面无法通过颜色断言。
        for (int i = 0; i < durations.size(); i++) {
            double sampleTime = expectedDuration * (i + 0.5) / durations.size();
            byte[] pixel = decode(ffmpeg, output, sampleTime,
                    List.of("-frames:v", "1", "-an", "-vf", "scale=1:1", "-pix_fmt", "rgb24", "-f", "rawvideo"));
            assertEquals(3, pixel.length, "第 " + (i + 1) + " 个分镜应有可解码的画面");
            int rgb = Integer.parseInt(COLORS.get(i).substring(2), 16);
            for (int channel = 0; channel < 3; channel++) {
                int expected = (rgb >> ((2 - channel) * 8)) & 0xff;
                assertEquals(expected, pixel[channel] & 0xff, 12,
                        "第 " + (i + 1) + " 个分镜的画面应保留");
            }
        }
        byte[] samples = decode(ffmpeg, output, expectedDuration - 0.35,
                List.of("-t", "0.20", "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le"));
        assertTrue(samples.length >= 2000, "成片尾部应有可解码的音频");
        double energy = 0;
        for (int i = 0; i + 1 < samples.length; i += 2) {
            short sample = (short) ((samples[i] & 0xff) | (samples[i + 1] << 8));
            energy += (double) sample * sample;
        }
        assertTrue(Math.sqrt(energy / (samples.length / 2)) > 80, "成片尾部应保留分镜声音");
    }

    @Test
    void stillRejectsVideoThatEndsBeforeItsAudio() throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        var runner = new FfmpegProcessRunner();
        Path broken = root.resolve("short-video-long-audio.mp4");
        run(runner, ffmpeg, List.of("-f", "lavfi", "-i", "color=c=blue:s=1280x720:r=25:d=1",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=3",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                "-c:a", "aac", broken.toString()));
        var service = new VideoService(null, null, null, null, new FfmpegMediaProbeService(),
                new VideoTransitionPlanner(), new VideoMotionTailPlanner(), new SubtitleTimelineService(),
                null, runner, null, new NarrationTimingService(runner));
        var exception = assertThrows(java.io.IOException.class, () -> service.validateOutputVideo(
                broken.toString(), ffmpeg.toString(), 3, new VideoOutputSettings("16:9", "720P", "cover")));
        assertTrue(exception.getMessage().contains("视频轨在时间线结束前提前终止"));
    }

    private static void run(FfmpegProcessRunner runner, Path ffmpeg, List<String> arguments) throws Exception {
        var command = new ArrayList<String>(List.of(ffmpeg.toString(), "-loglevel", "error", "-y"));
        command.addAll(arguments);
        runner.run(command, Duration.ofSeconds(45), "本地回归测试素材");
    }

    private byte[] decode(Path ffmpeg, Path media, double start, List<String> arguments) throws Exception {
        var command = new ArrayList<String>(List.of(ffmpeg.toString(), "-loglevel", "error",
                "-ss", Double.toString(start), "-i", media.toString()));
        command.addAll(arguments);
        command.add("pipe:1");
        Path diagnostics = root.resolve("decode.log");
        Process process = new ProcessBuilder(command).redirectError(diagnostics.toFile()).start();
        byte[] decoded = process.getInputStream().readAllBytes();
        assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), Files.readString(diagnostics));
        return decoded;
    }
}
