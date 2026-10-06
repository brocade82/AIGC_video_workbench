package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** 使用本地合成媒体验证尺寸、补尾帧、字幕和镜头转场，不访问任何生成 API。 */
class VideoOutputIntegrationTest {
    @ParameterizedTest
    @CsvSource({"9:16,720P,cover", "1:1,1080P,contain", "16:9,1080P,cover",
            "16:9,480P,cover", "9:16,480P,contain", "1:1,480P,cover",
            "16:9,2K,cover", "9:16,2K,contain", "1:1,2K,cover"})
    void rendersEachOutputShapeWithSubtitlesAndAudio(String ratio, String resolution, String fit) throws Exception {
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(ffmpeg));
        Files.createDirectories(Path.of("target"));
        Path root = Files.createTempDirectory(Path.of("target"), "output-integration-");
        Path source = root.resolve("source.mp4"), voice = root.resolve("voice.wav"), clip = root.resolve("clip.mp4");
        run(ffmpeg, List.of("-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=1",
                "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=1",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", source.toString()));
        run(ffmpeg, List.of("-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=1.2",
                "-c:a", "pcm_s16le", voice.toString()));
        Project project = new Project();
        var format = new VideoOutputSettings(ratio, resolution, fit); format.apply(project);
        project.setMusicProvider("none");
        Storyboard scene = new Storyboard(); scene.setProject(project); scene.setSceneNo(1);
        scene.setVideoPath(source.toString()); scene.setVoicePath(voice.toString());
        scene.setSubtitle("浙江山水欢迎你||Welcome to Zhejiang"); scene.setTransition("dissolve");
        var probe = new FfmpegMediaProbeService();
        var service = new VideoService(null, null, null, null, probe, new VideoTransitionPlanner(),
                new VideoMotionTailPlanner(), new SubtitleTimelineService(), null, new FfmpegProcessRunner(), null, new NarrationTimingService(new FfmpegProcessRunner()));
        service.createSceneVideo(scene, clip.toString(), ffmpeg.toString(), 2, 1.2, 1, true);
        var info = probe.probe(ffmpeg.toString(), clip);
        assertEquals(format.width(), info.width()); assertEquals(format.height(), info.height());
        assertTrue(info.hasAudio()); assertTrue(probe.hasVideoFrameAt(ffmpeg.toString(), clip, 1.75));
        String ass = Files.readString(root.resolve("scene_1.ass"));
        assertTrue(ass.contains("PlayResX: " + format.width())); assertTrue(ass.contains("PlayResY: " + format.height()));
        assertTrue(ass.contains("BilingualZh")); assertTrue(ass.contains("BilingualEn"));
        Storyboard second = new Storyboard(); second.setSceneNo(2);
        Path finalVideo = root.resolve("final.mp4");
        double expectedDuration = service.composeTimeline(project, List.of(scene, second),
                List.of(clip.toString(), clip.toString()), List.of(2, 2), finalVideo.toString(), ffmpeg.toString());
        var result = probe.probe(ffmpeg.toString(), finalVideo);
        assertEquals(format.width(), result.width()); assertEquals(format.height(), result.height());
        assertEquals(expectedDuration, result.durationSeconds(), 0.15);
        assertTrue(result.hasAudio()); assertTrue(probe.hasVideoFrameAt(ffmpeg.toString(), finalVideo, expectedDuration - 0.25));
    }

    private void run(Path ffmpeg, List<String> arguments) throws Exception {
        var command = new ArrayList<String>(); command.add(ffmpeg.toString());
        command.addAll(List.of("-loglevel", "error", "-y")); command.addAll(arguments);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), output);
    }
}
