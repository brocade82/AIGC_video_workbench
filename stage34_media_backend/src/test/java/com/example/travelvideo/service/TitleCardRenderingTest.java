package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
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
    @Test void rendersChineseTitleAndBilingualSubtitlesOnSameFrame() throws Exception {
        Path ass = new SubtitleTimelineService().writeSceneAss(root.resolve("title.ass"), "晨光||Morning light", 2,
                VideoOutputSettings.from(null), "西湖·晨光", 3);
        String source = Files.readString(ass);
        assertTrue(source.contains("Style: TitleCard")); assertTrue(source.contains("BilingualEn"));
        assertTrue(source.contains("Dialogue: 3,0:00:00.00,0:00:03.00,TitleCard"));
        String escaped = ass.toAbsolutePath().toString().replace('\\','/').replace(":", "\\:").replace("'", "\\'");
        Path preview = root.resolve("preview.png");
        var process = new ProcessBuilder(Path.of("../tools/ffmpeg.exe").toAbsolutePath().toString(),
                "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "color=c=black:s=1280x720:r=25:d=2",
                "-vf", "subtitles=filename='" + escaped + "'", "-ss", "0.8", "-frames:v", "1", "-y", preview.toString())
                .redirectErrorStream(true).redirectOutput(root.resolve("ffmpeg.log").toFile()).start();
        assertTrue(process.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue(), Files.readString(root.resolve("ffmpeg.log")));
        var image = ImageIO.read(preview.toFile()); int light = 0;
        for (int y=300;y<420;y++) for (int x=200;x<1080;x++) if ((image.getRGB(x,y)&255)>180) light++;
        assertTrue(light > 100, "成片中应实际出现居中的片头汉字");
    }
}
