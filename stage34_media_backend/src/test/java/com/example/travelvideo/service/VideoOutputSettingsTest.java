package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import java.awt.Color;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class VideoOutputSettingsTest {
    private Path root;
    @BeforeEach void prepareDirectory() throws Exception {
        Files.createDirectories(Path.of("target"));
        root = Files.createTempDirectory(Path.of("target"), "video-output-unit-");
    }

    @Test void oldProjectsKeepTheirExportSizeAndInvalidValuesAreRejected() {
        assertEquals("1280x720", VideoOutputSettings.from(new Project()).canvasSize());
        assertEquals("854x480", new VideoOutputSettings("16:9", "480p", "cover").canvasSize());
        assertEquals("480x854", new VideoOutputSettings("9:16", "480P", "contain").canvasSize());
        assertEquals("480x480", new VideoOutputSettings("1:1", "480P", "cover").canvasSize());
        assertEquals(java.util.List.of("480P", "720P", "1080P", "2K"), VideoOutputSettings.options().get("resolutions"));
        assertEquals("720x1280", new VideoOutputSettings("9:16", "720P", "cover").canvasSize());
        assertEquals("1080x1920", new VideoOutputSettings("9:16", "1080P", "contain").canvasSize());
        assertEquals("1080x1080", new VideoOutputSettings("1:1", "1080P", "contain").canvasSize());
        assertEquals("2560x1440", new VideoOutputSettings("16:9", "2K", "cover").canvasSize());
        assertEquals("1440x2560", new VideoOutputSettings("9:16", "2k", "contain").canvasSize());
        assertEquals("1440x1440", new VideoOutputSettings("1:1", "2K", "cover").canvasSize());
        assertThrows(IllegalArgumentException.class, () -> new VideoOutputSettings("3:7", "720P", "cover"));
        assertThrows(IllegalArgumentException.class, () -> new VideoOutputSettings("16:9", "4K", "cover"));
        assertThrows(IllegalArgumentException.class, () -> new VideoOutputSettings("16:9", "720P", "stretch"));
    }

    @Test void cropAndContainKeepProportionsAndLeaveTheOriginalIntact() throws Exception {
        BufferedImage original = new BufferedImage(160, 80, BufferedImage.TYPE_INT_RGB);
        var graphics = original.createGraphics();
        graphics.setColor(Color.RED); graphics.fillRect(0, 0, 160, 80); graphics.dispose();
        Path source = root.resolve("source.png"); ImageIO.write(original, "png", source.toFile());
        byte[] before = Files.readAllBytes(source);
        Path contain = root.resolve("contain.png"), cover = root.resolve("cover.png");
        ImageFrameWriter.write(source, contain, 72, 128, "contain");
        ImageFrameWriter.write(source, cover, 72, 128, "cover");
        BufferedImage padded = ImageIO.read(contain.toFile()), cropped = ImageIO.read(cover.toFile());
        assertEquals(72, padded.getWidth()); assertEquals(128, padded.getHeight());
        assertEquals(Color.BLACK.getRGB(), padded.getRGB(36, 1));
        assertEquals(Color.RED.getRGB(), padded.getRGB(36, 64));
        assertEquals(Color.RED.getRGB(), cropped.getRGB(36, 1));
        assertArrayEquals(before, Files.readAllBytes(source));
    }

    @Test void portraitSubtitlesUseTheProjectCanvasAndBothLanguagesStayOnSeparateRows() throws Exception {
        var format = new VideoOutputSettings("9:16", "1080P", "cover");
        Path output = new SubtitleTimelineService().writeAss(root.resolve("portrait.ass"),
                "白天看山势壮阔，夜里看剪影变幻，体验浙江山水。||Explore the landscapes of Zhejiang, from mountains to rivers.", 4, format);
        String text = Files.readString(output);
        assertTrue(text.contains("PlayResX: 1080")); assertTrue(text.contains("PlayResY: 1920"));
        assertTrue(text.contains("Style: BilingualZh,Microsoft YaHei,48"));
        assertTrue(text.contains("Style: BilingualEn,Arial,36"));
        assertTrue(text.lines().anyMatch(line -> line.contains(",BilingualZh,")));
        assertTrue(text.lines().anyMatch(line -> line.contains(",BilingualEn,")));
        assertFalse(text.contains("\\N"));
    }
}
