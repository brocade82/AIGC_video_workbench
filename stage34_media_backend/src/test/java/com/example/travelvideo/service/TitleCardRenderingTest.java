package com.example.travelvideo.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import java.time.Duration;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

class TitleCardRenderingTest {
    Path root;
    @BeforeEach void createWorkspaceTemp() throws Exception {
        root = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "title-card-");
    }
    @AfterEach void cleanWorkspaceTemp() throws Exception {
        assertTrue(root.startsWith(Path.of("target").toAbsolutePath().normalize()));
        try (var paths = Files.walk(root)) { for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path); }
    }
    @ParameterizedTest
    @CsvSource({"片头,16:9", "片尾,16:9", "片尾,9:16", "片尾,1:1"})
    void ffmpegKeepsNarrationSubtitlesWithoutAddingAnotherCentralTitle(String role, String ratio) throws Exception {
        String ffmpeg = new FfmpegLocatorService().findFfmpeg(); assertNotNull(ffmpeg);
        var runner = new FfmpegProcessRunner();
        Path raw = root.resolve("raw.mp4"), voice = root.resolve("voice.wav"), clip = root.resolve("clip.mp4");
        runner.run(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "color=c=black:s=320x180:r=25:d=2", "-f", "lavfi", "-i",
                "sine=frequency=220:sample_rate=48000:duration=2", "-c:v", "libx264", "-preset", "ultrafast",
                "-c:a", "aac", "-shortest", raw.toString()),
                Duration.ofSeconds(30), "片头片尾测试素材");
        runner.run(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "sine=frequency=440:sample_rate=48000:duration=1", "-c:a", "pcm_s16le", voice.toString()),
                Duration.ofSeconds(30), "片头片尾测试配音");
        Project project = new Project(); var format = new VideoOutputSettings(ratio, "720P", "cover");
        format.apply(project); project.setMusicProvider("none");
        Storyboard scene = new Storyboard(); scene.setProject(project); scene.setSceneNo(1); scene.setShotType(role);
        scene.setCopywriting("不能再次叠加在中央的片头片尾标题"); scene.setNarration("晨光");
        scene.setSubtitle("晨光||Morning light"); scene.setVideoPath(raw.toString()); scene.setVoicePath(voice.toString());
        var service = new VideoService(null, null, null, null, new FfmpegMediaProbeService(), new VideoTransitionPlanner(),
                new VideoMotionTailPlanner(), new SubtitleTimelineService(), null, runner, null, new NarrationTimingService(runner));
        service.createSceneVideo(scene, clip.toString(), ffmpeg, 2, 1, 2, true);
        String ass = Files.readString(root.resolve("scene_1.ass"));
        assertFalse(ass.contains("TitleCard")); assertFalse(ass.contains(scene.getCopywriting()));
        assertTrue(ass.contains("BilingualZh")); assertTrue(ass.contains("BilingualEn"));
        Path preview = root.resolve("preview.png");
        runner.run(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-ss", "0.8", "-i", clip.toString(),
                "-frames:v", "1", preview.toString()), Duration.ofSeconds(30), "成片标题叠加检查");
        var image = ImageIO.read(preview.toFile()); int center = 0, captions = 0;
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            if ((image.getRGB(x, y) & 255) > 180) {
                if (y > image.getHeight() * 0.35 && y < image.getHeight() * 0.65) center++;
                if (y > image.getHeight() * 0.7) captions++;
            }
        }
        assertEquals(0, center, "FFmpeg 不得额外绘制居中主标题");
        assertTrue(captions > 100, "普通双语字幕仍应正常显示");
    }
}
