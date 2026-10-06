package com.example.travelvideo.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 实际用 libass 渲染，检查英文与中文没有重叠、越过安全区；全程离线。 */
class SubtitleLayoutRenderingTest {
    @ParameterizedTest
    @ValueSource(strings = {"16:9", "9:16", "1:1"})
    void bilingualRowsAreReadableAndInsideSafeArea(String ratio) throws Exception {
        var output = new VideoOutputSettings(ratio, "2K", "cover");
        Path root = Path.of("target/subtitle-layout-preview").toAbsolutePath().normalize();
        Files.createDirectories(root);
        String name = ratio.replace(':', '-');
        Path ass = new SubtitleTimelineService().writeAss(root.resolve(name + ".ass"),
                "攀岩者指尖扣住岩壁，徒步者穿越幽洞，航拍掠过山海相连的辽阔视野。",
                "Climbers' fingertips grip the rock face, while hikers explore sun-lit caves "
                        + "and a camera glides over the wide-open coastline beside the East China Sea.", 7.25, output);
        String escaped = ass.toString().replace('\\', '/').replace(":", "\\:").replace("'", "\\'");
        Path imagePath = root.resolve(name + ".png");
        String ffmpeg = new FfmpegLocatorService().findFfmpeg();
        assertNotNull(ffmpeg);
        new FfmpegProcessRunner().run(List.of(ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
                "-f", "lavfi", "-i", "color=c=0x183038:s=" + output.canvasSize() + ":r=25:d=1",
                "-vf", "subtitles=filename='" + escaped + "'", "-ss", "0.4", "-frames:v", "1", imagePath.toString()),
                Duration.ofSeconds(30), "字幕排版预览");
        var image = ImageIO.read(imagePath.toFile());
        assertEquals(output.width(), image.getWidth()); assertEquals(output.height(), image.getHeight());
        int margin = (int) Math.round(output.width() * 80.0 / 1280);
        List<int[]> rows = new ArrayList<>();
        int rowStart = -1, lastTextRow = -1, lightPixels = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            boolean hasText = false;
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                if (((rgb >> 16) & 255) > 180 && ((rgb >> 8) & 255) > 180 && (rgb & 255) > 180) {
                    lightPixels++; hasText = true;
                    assertTrue(x >= margin && x < image.getWidth() - margin, "字幕超出横向安全区");
                }
            }
            if (hasText) {
                if (rowStart < 0) rowStart = y;
                lastTextRow = y;
            } else if (rowStart >= 0 && y - lastTextRow >= 6) {
                rows.add(new int[]{rowStart, lastTextRow});
                rowStart = -1;
            }
        }
        if (rowStart >= 0) rows.add(new int[]{rowStart, lastTextRow});
        assertTrue(lightPixels > 500, "应实际渲染字幕文字");
        assertEquals(2, rows.size(), "中文与英文应占两条分开的物理行");
        assertTrue(rows.get(1)[0] - rows.get(0)[1] >= 12, "两种字幕之间应保留间距");
        assertTrue(image.getHeight() - rows.get(1)[1] >= 60, "字幕应留出底部安全区");
    }
}
