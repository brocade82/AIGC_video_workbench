package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VideoServiceAudioIntegrationTest {

    @Test
    void preservesSourceSoundAfterShortNarrationAndAcceptsSilentSourceVideo() throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(ffmpeg), "测试需要项目自带的 FFmpeg");
        Files.createDirectories(Path.of("target"));
        Path root = Files.createTempDirectory(Path.of("target"), "video-audio-");
        try {
            Path sourceWithAudio = root.resolve("source-with-audio.mp4");
            Path sourceWithoutAudio = root.resolve("source-without-audio.mp4");
            Path voice = root.resolve("voice.wav");
            run(ffmpeg, List.of("-f", "lavfi", "-i", "color=c=black:s=320x180:r=25:d=2",
                    "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-shortest", sourceWithAudio.toString()));
            run(ffmpeg, List.of("-f", "lavfi", "-i", "color=c=black:s=320x180:r=25:d=2",
                    "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
                    sourceWithoutAudio.toString()));
            run(ffmpeg, List.of("-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=0.7",
                    "-c:a", "pcm_s16le", voice.toString()));

            FfmpegMediaProbeService probe = new FfmpegMediaProbeService();
            VideoService service = new VideoService(null, null, null, null, probe,
                    new VideoTransitionPlanner(),
                    new VideoMotionTailPlanner(), new SubtitleTimelineService(), null,
                    new FfmpegProcessRunner(), null, new NarrationTimingService(new FfmpegProcessRunner()));
            assertEquals(1.0, service.voiceTempoFor(0.7, 2.0));

            Storyboard scene = new Storyboard();
            scene.setSceneNo(1);
            scene.setVideoPath(sourceWithAudio.toString());
            scene.setVoicePath(voice.toString());
            Path withAudio = root.resolve("with-audio.mp4");
            service.createSceneVideo(scene, withAudio.toString(), ffmpeg.toString(), 2,
                    0.7, 2.0, probe.probe(ffmpeg.toString(), sourceWithAudio).hasAudio());
            assertTrue(audioRms(ffmpeg, withAudio, 1.25, 0.30) > 80,
                    "旁白结束后仍应听到源视频的音乐");

            scene.setVideoPath(sourceWithoutAudio.toString());
            Path withoutAudio = root.resolve("without-audio.mp4");
            service.createSceneVideo(scene, withoutAudio.toString(), ffmpeg.toString(), 2,
                    0.7, 2.0, probe.probe(ffmpeg.toString(), sourceWithoutAudio).hasAudio());
            assertTrue(probe.probe(ffmpeg.toString(), withoutAudio).hasAudio(),
                    "没有源音轨时仍应输出旁白音轨");

            Storyboard secondScene = new Storyboard();
            secondScene.setSceneNo(2);
            Project project = new Project();
            project.setMusicProvider(WorkbenchMediaOptionsService.NO_MUSIC);
            Path timeline = root.resolve("timeline.mp4");
            double timelineDuration = service.composeTimeline(project,
                    List.of(scene, secondScene), List.of(withAudio.toString(), withAudio.toString()),
                    List.of(2, 2), timeline.toString(), ffmpeg.toString());
            assertEquals(3.64, timelineDuration, 0.01);
            assertTrue(audioRms(ffmpeg, timeline, 2.45, 0.30) > 80,
                    "多镜头合成后仍应保留源视频音乐");
        } finally {
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    private void run(Path ffmpeg, List<String> arguments) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add(ffmpeg.toString());
        command.addAll(List.of("-loglevel", "error", "-y"));
        command.addAll(arguments);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), output);
    }

    private double audioRms(Path ffmpeg, Path media, double start, double duration) throws Exception {
        Process process = new ProcessBuilder(ffmpeg.toString(), "-loglevel", "error",
                "-ss", Double.toString(start), "-i", media.toString(), "-t", Double.toString(duration),
                "-map", "0:a:0", "-f", "s16le", "-ac", "1", "-ar", "8000", "-").start();
        byte[] samples = process.getInputStream().readAllBytes();
        String error = new String(process.getErrorStream().readAllBytes());
        assertEquals(0, process.waitFor(), error);
        assertTrue(samples.length >= 1000, "应能解码合成音频");
        double sum = 0;
        for (int i = 0; i + 1 < samples.length; i += 2) {
            short value = (short) ((samples[i] & 0xff) | (samples[i + 1] << 8));
            sum += (double) value * value;
        }
        return Math.sqrt(sum / (samples.length / 2));
    }
}
