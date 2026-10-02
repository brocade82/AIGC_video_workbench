package com.example.travelvideo.service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 从原始图片生成首帧或项目预览图，保持比例并居中裁切/补边。 */
public final class ImageFrameWriter {
    private ImageFrameWriter() {}

    public static void write(Path source, Path target, int width, int height, String fitMode) throws IOException {
        BufferedImage original = ImageIO.read(source.toFile());
        if (original == null) throw new IOException("不支持或已损坏的图片：" + source);
        BufferedImage frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale = "contain".equals(fitMode)
                    ? Math.min((double) width / original.getWidth(), (double) height / original.getHeight())
                    : Math.max((double) width / original.getWidth(), (double) height / original.getHeight());
            int w = Math.max(1, (int) Math.round(original.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(original.getHeight() * scale));
            graphics.setColor(Color.BLACK);
            graphics.fillRect(0, 0, width, height);
            graphics.drawImage(original, (width - w) / 2, (height - h) / 2, w, h, null);
        } finally { graphics.dispose(); }
        Files.createDirectories(target.toAbsolutePath().getParent());
        if (!ImageIO.write(frame, "png", target.toFile())) throw new IOException("无法保存项目图片：" + target);
    }
}
