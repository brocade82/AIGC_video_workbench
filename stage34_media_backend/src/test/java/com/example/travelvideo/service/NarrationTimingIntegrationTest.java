package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NarrationTimingIntegrationTest {
    @TempDir Path root;
    private final Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
    private final FfmpegProcessRunner runner = new FfmpegProcessRunner();
    private final FfmpegMediaProbeService probe = new FfmpegMediaProbeService();
    private final NarrationTimingService timing = new NarrationTimingService(runner);
    private final VideoService video = new VideoService(null, null, null, null, probe,
            new VideoTransitionPlanner(), new VideoMotionTailPlanner(), new SubtitleTimelineService(),
            null, runner, null, timing);

    @Test
    void trimsOnlyFinalSilenceAndKeepsSpeechInternalPauseSourceAudioAndFractionalTransitions() throws Exception {
        Path source = root.resolve("source.mp4");
        run(List.of("-f", "lavfi", "-i", "color=c=blue:s=320x180:r=25:d=9",
                "-f", "lavfi", "-i", "sine=frequency=220:sample_rate=48000:duration=9",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                "-c:a", "aac", source.toString()));
        Path firstVoice = root.resolve("voice with internal pause.wav");
        run(List.of("-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=4.2",
                "-af", "volume=0:enable='between(t,2,3)',apad=whole_dur=6",
                "-c:a", "pcm_s16le", firstVoice.toString()));
        Path secondVoice = root.resolve("short-voice.wav");
        run(List.of("-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=2.2",
                "-af", "apad=whole_dur=6", "-c:a", "pcm_s16le", secondVoice.toString()));
        byte[] originalHash = digest(firstVoice);
        Storyboard first = scene(1, 9, source, firstVoice);
        Storyboard second = scene(2, 6, source, secondVoice);
        var firstTiming = timing.plan(first, timing.inspect(ffmpeg.toString(), firstVoice, 6));
        var secondTiming = timing.plan(second, timing.inspect(ffmpeg.toString(), secondVoice, 6));
        assertEquals(4.2, firstTiming.speechEndSeconds(), 0.04);
        assertEquals(1, firstTiming.voiceTempo());
        assertEquals(4.84, firstTiming.renderDurationSeconds(), 0.04);
        assertEquals(2.84, secondTiming.renderDurationSeconds(), 0.04);
        Path firstClip = root.resolve("first.mp4"), secondClip = root.resolve("second.mp4");
        var output = new VideoOutputSettings("16:9", "720P", "cover");
        video.createSceneVideo(first, firstClip.toString(), ffmpeg.toString(), firstTiming, 9, false, output);
        video.createSceneVideo(second, secondClip.toString(), ffmpeg.toString(), secondTiming, 9, true, output);
        assertTrue(audioRms(firstClip, 3.95, 0.12) > 100, "尾部实际语音不得截掉");
        assertTrue(audioRms(firstClip, 2.4, 0.15) < 15, "句中停顿必须保留");
        assertTrue(audioRms(firstClip, 4.55, 0.12) < 15, "真正的配音末尾只留短收尾");
        assertTrue(audioRms(secondClip, 2.55, 0.15) > 80, "原视频声音继续保留");
        assertEquals(firstTiming.renderDurationSeconds(), probe.probe(ffmpeg.toString(), firstClip).durationSeconds(), 0.06);
        String ass = Files.readString(root.resolve("scene_1.ass"));
        assertTrue(ass.contains("0:00:04.20"), "字幕结束应跟随实际台词而非含静音的音频文件长度");
        Project project = new Project(); project.setMusicProvider("none");
        Path result = root.resolve("final.mp4");
        double duration = video.composeTimeline(project, List.of(first, second),
                List.of(firstClip.toString(), secondClip.toString()),
                List.of(firstTiming.renderDurationSeconds(), secondTiming.renderDurationSeconds()),
                result.toString(), ffmpeg.toString());
        video.validateOutputVideo(result.toString(), ffmpeg.toString(), duration, output);
        assertEquals(7.24, duration, 0.04);
        assertTrue(probe.hasVideoFrameAt(ffmpeg.toString(), result, duration - 0.08));
        assertEquals(9, first.getDuration()); assertEquals(6, second.getDuration());
        assertArrayEquals(originalHash, digest(firstVoice), "原配音文件保持不变");
    }

    @Test
    @EnabledIfSystemProperty(named = "narration.timing.real-case", matches = "true")
    void usesProject67InputsReadOnlyAndReducesItsLongSilentTailAt2K() throws Exception {
        Path inputs = Path.of("data", "projects", "p67").toAbsolutePath();
        Path voice = inputs.resolve("scene_11_voice.mp3");
        Path source;
        try (var files = Files.list(inputs)) {
            source = files.filter(p -> p.getFileName().toString().matches("scene_11_api_.*\\.mp4"))
                    .findFirst().orElseThrow();
        }
        byte[] voiceHash = digest(voice), videoHash = digest(source);
        var sourceInfo = probe.probe(ffmpeg.toString(), source);
        var voiceInfo = probe.probe(ffmpeg.toString(), voice);
        var scene = scene(1, 6, source, voice);
        scene.setNarration("古老与现代在此刻交融"); scene.setSubtitle(scene.getNarration());
        var plan = timing.plan(scene, timing.inspect(ffmpeg.toString(), voice, voiceInfo.durationSeconds()));
        assertTrue(plan.renderDurationSeconds() < 3.2, "原 6 秒镜头应去掉超过 3 秒的无旁白尾段");
        assertTrue(plan.renderDurationSeconds() - plan.subtitleDurationSeconds() <= 0.8);
        Path result = root.resolve("real-case-2K.mp4");
        var output = new VideoOutputSettings("16:9", "2K", "cover");
        video.createSceneVideo(scene, result.toString(), ffmpeg.toString(), plan,
                sourceInfo.durationSeconds(), sourceInfo.hasAudio(), output);
        video.validateOutputVideo(result.toString(), ffmpeg.toString(), plan.renderDurationSeconds(), output);
        assertArrayEquals(voiceHash, digest(voice)); assertArrayEquals(videoHash, digest(source));
        assertEquals(6, scene.getDuration());
    }

    private Storyboard scene(int no, int duration, Path source, Path voice) {
        Storyboard scene = new Storyboard(); scene.setSceneNo(no); scene.setDuration(duration);
        scene.setShotType("正片"); scene.setNarration("This is a test narration.");
        scene.setSubtitle("This is a test narration."); scene.setTransition("叠化");
        scene.setVideoPath(source.toString()); scene.setVoicePath(voice.toString()); return scene;
    }

    private void run(List<String> args) throws Exception {
        var command = new ArrayList<>(List.of(ffmpeg.toString(), "-loglevel", "error", "-y"));
        command.addAll(args); runner.run(command, Duration.ofSeconds(60), "本地音视频夹具");
    }

    private byte[] digest(Path file) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
    }

    private double audioRms(Path media, double start, double seconds) throws Exception {
        // PCM 保存到测试临时目录，避免把二进制输出交给日志执行器。
        Path pcm = root.resolve("audio-" + java.util.UUID.randomUUID() + ".pcm");
        run(List.of("-ss", String.valueOf(start), "-i", media.toString(), "-t", String.valueOf(seconds),
                "-vn", "-map", "0:a:0", "-f", "s16le", "-ac", "1", "-ar", "8000", pcm.toString()));
        byte[] bytes = Files.readAllBytes(pcm); assertTrue(bytes.length > 500);
        double sum = 0;
        for (int i = 0; i + 1 < bytes.length; i += 2) {
            short sample = (short) ((bytes[i] & 0xff) | (bytes[i + 1] << 8));
            sum += (double) sample * sample;
        }
        return Math.sqrt(sum / (bytes.length / 2));
    }
}
