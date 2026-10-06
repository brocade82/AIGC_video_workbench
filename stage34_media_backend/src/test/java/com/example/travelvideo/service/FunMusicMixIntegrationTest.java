package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FunMusicMixIntegrationTest {
    @TempDir Path root;

    @Test
    void makesFunMusicAudibleDuringNarrationWhileKeepingVoiceClearAndPeaksBounded() throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(ffmpeg), "测试需要项目自带的 FFmpeg");
        var runner = new FfmpegProcessRunner();
        Path clip = root.resolve("voice.mkv");
        Path music = root.resolve("music.wav");
        // 将旁白与配乐分别放在左右声道，直接测量成片中的相对音量。
        run(runner, ffmpeg, List.of("-f", "lavfi", "-i", "color=c=black:s=320x180:r=25:d=4",
                "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=4",
                "-af", "pan=stereo|c0=c0|c1=0*c0", "-c:v", "libx264", "-preset", "ultrafast",
                "-pix_fmt", "yuv420p", "-c:a", "pcm_f32le", "-shortest", clip.toString()));
        run(runner, ffmpeg, List.of("-f", "lavfi", "-i", "sine=frequency=220:sample_rate=48000:duration=4",
                "-af", "pan=stereo|c0=0*c0|c1=c0", "-c:a", "pcm_s16le", music.toString()));

        Path standard = root.resolve("standard.mp4");
        Path louder = root.resolve("funmusic.mp4");
        var scenes = List.of(new Storyboard());
        var clips = List.of(clip.toString());
        var planner = new VideoTransitionPlanner();
        new BoundedVideoTimelineComposer(runner, planner, "videodb-music").compose(
                scenes, clips, List.of(4), standard.toString(), ffmpeg.toString(), music.toString(), message -> {});
        new BoundedVideoTimelineComposer(runner, planner, "funmusic").compose(
                scenes, clips, List.of(4), louder.toString(), ffmpeg.toString(), music.toString(), message -> {});

        Levels previous = levels(ffmpeg, standard);
        Levels enhanced = levels(ffmpeg, louder);
        double previousRatio = previous.right() / previous.left();
        double enhancedRatio = enhanced.right() / enhanced.left();
        assertTrue(enhancedRatio > previousRatio * 2,
                "阿里云配乐与旁白的相对音量应明显高于原有混音");
        assertTrue(enhancedRatio >= 0.15 && enhancedRatio <= 0.80,
                "配乐应可听见，同时低于旁白: " + enhancedRatio);
        assertTrue(enhanced.peak() < 0.90, "提高配乐后仍应保留峰值余量");

        Levels muted = renderMix(runner, planner, ffmpeg, scenes, clips, music, 0, false);
        Levels full = renderMix(runner, planner, ffmpeg, scenes, clips, music, 100, false);
        Levels maximum = renderMix(runner, planner, ffmpeg, scenes, clips, music, 200, false);
        Path strongVoice = root.resolve("strong-voice.mkv");
        run(runner, ffmpeg, List.of("-i", clip.toString(), "-af", "volume=4",
                "-c:v", "copy", "-c:a", "pcm_f32le", strongVoice.toString()));
        Levels unduckedVoice = renderMix(runner, planner, ffmpeg, scenes,
                List.of(strongVoice.toString()), music, 100, false);
        Levels ducked = renderMix(runner, planner, ffmpeg, scenes,
                List.of(strongVoice.toString()), music, 100, true);
        assertTrue(muted.right() < muted.left() * 0.005, "0% 应将额外配乐静音并保留旁白");
        double fullRatio = full.right() / full.left();
        double maximumRatio = maximum.right() / maximum.left();
        assertEquals(1.0, fullRatio, 0.04, "100% 关闭压低时两条等响度音轨应等响");
        assertEquals(2.0, maximumRatio / fullRatio, 0.08, "200% 应让配乐相对旁白加倍");
        assertTrue(unduckedVoice.right() / unduckedVoice.left() > ducked.right() / ducked.left() * 1.10,
                "关闭旁白压低应保持配乐音量");
        assertTrue(maximum.peak() < 0.90, "最大音量仍应保留峰值余量");
    }

    private Levels renderMix(FfmpegProcessRunner runner, VideoTransitionPlanner planner, Path ffmpeg,
                             List<Storyboard> scenes, List<String> clips, Path music,
                             int volume, boolean ducking) throws Exception {
        Path output = root.resolve("mix-" + volume + "-" + ducking + ".mp4");
        new BoundedVideoTimelineComposer(runner, planner, new MusicMixSettings("funmusic", volume, ducking))
                .compose(scenes, clips, List.of(4), output.toString(), ffmpeg.toString(), music.toString(), message -> {});
        return levels(ffmpeg, output);
    }

    private void run(FfmpegProcessRunner runner, Path ffmpeg, List<String> arguments) throws Exception {
        var command = new ArrayList<String>();
        command.add(ffmpeg.toString());
        command.addAll(List.of("-loglevel", "error", "-y", "-nostdin"));
        command.addAll(arguments);
        runner.run(command, Duration.ofSeconds(60), "配乐混音测试素材");
    }

    private Levels levels(Path ffmpeg, Path media) throws Exception {
        Process process = new ProcessBuilder(ffmpeg.toString(), "-loglevel", "error", "-nostdin",
                "-ss", "2", "-i", media.toString(), "-t", "0.4", "-map", "0:a:0",
                "-f", "f32le", "-ac", "2", "-ar", "48000", "pipe:1").start();
        byte[] samples = process.getInputStream().readAllBytes();
        String error = new String(process.getErrorStream().readAllBytes());
        assertEquals(0, process.waitFor(), error);
        assertTrue(samples.length >= 8000, "应能解码实际合成音频");
        ByteBuffer buffer = ByteBuffer.wrap(samples).order(ByteOrder.LITTLE_ENDIAN);
        double left = 0, right = 0, peak = 0;
        int frames = samples.length / 8;
        while (buffer.remaining() >= 8) {
            float l = buffer.getFloat(), r = buffer.getFloat();
            left += l * l;
            right += r * r;
            peak = Math.max(peak, Math.max(Math.abs(l), Math.abs(r)));
        }
        return new Levels(Math.sqrt(left / frames), Math.sqrt(right / frames), peak);
    }

    private record Levels(double left, double right, double peak) { }
}
