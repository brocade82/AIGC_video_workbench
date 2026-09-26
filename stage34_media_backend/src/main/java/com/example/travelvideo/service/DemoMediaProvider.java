package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.Locale;

/**
 * 本地离线媒体生成器：生成统一 16:9 演示画面、演示配音与背景音乐，
 * 用于无百度 Key、无 MusicGen 模型时的完整链路演示。
 */
@Service
public class DemoMediaProvider {

    public String generateImage(String prompt, String outputPath) throws IOException {
        int width = 1280;
        int height = 720;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        Color top = new Color(199, 224, 232);
        Color bottom = new Color(136, 183, 190);
        g.setPaint(new GradientPaint(0, 0, top, 0, height, bottom));
        g.fillRect(0, 0, width, height);

        g.setColor(new Color(248, 196, 113, 190));
        g.fillOval(width - 240, 70, 110, 110);

        int[] hillX = {-40, 200, 420, 640, 880, 1100, 1320};
        int[] hillY = {420, 300, 380, 260, 360, 290, 420};
        g.setColor(new Color(92, 126, 112));
        drawHill(g, hillX, hillY, width, height);
        g.setColor(new Color(68, 101, 91));
        drawHill(g, new int[]{-60, 260, 560, 820, 1100, 1330}, new int[]{500, 400, 470, 390, 460, 500}, width, height);

        g.setColor(new Color(222, 241, 242));
        g.fillRect(0, height - 140, width, 140);
        g.setColor(new Color(190, 218, 222, 170));
        for (int i = 0; i < 8; i++) {
            int x = i * 170 - 40;
            g.fillOval(x, height - 86, 18, 8);
            g.fillOval(x + 52, height - 104, 14, 7);
        }
        g.setColor(new Color(61, 85, 75));
        for (int i = 0; i < 4; i++) {
            int x = 130 + i * 320;
            g.fillRect(x, 90, 5, 190);
            g.fillOval(x - 26, 80, 58, 30);
        }

        g.setColor(new Color(20, 34, 32, 130));
        g.fillRect(0, height - 128, width, 128);
        g.setColor(Color.WHITE);
        g.setFont(new Font("Microsoft YaHei", Font.BOLD, 30));
        String title = prompt == null || prompt.isBlank() ? "浙江文旅 · 诗画山水" : prompt.trim();
        drawWrappedText(g, title, 46, height - 88, width - 100, 42, 2);
        g.setFont(new Font("Microsoft YaHei", Font.PLAIN, 20));
        g.setColor(new Color(255, 255, 255, 210));
        g.drawString("AI 生成 · 画风统一 · 16:9 高清构图", 46, height - 42);
        g.drawString("ZJTV-LOCAL-DEMO", width - 260, height - 42);
        g.dispose();

        File file = new File(outputPath);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String name = file.getName().toLowerCase(Locale.ROOT);
        String format = name.endsWith(".png") ? "png" : "jpg";
        ImageIO.write(image, format, file);
        return outputPath;
    }

    public String generateVoice(String text, String emotion, String outputPath) throws IOException {
        double duration = Math.max(2.0, Math.min(10.0, (text == null ? 0 : text.length()) * 0.16));
        double frequency = emotionFrequency(emotion, false);
        writeWav(outputPath, duration, frequency, 0.42, false);
        return outputPath;
    }

    public String generateMusic(String emotion, double duration, String outputPath) throws IOException {
        double safeDuration = Math.max(1.0, Math.min(duration, 30.0));
        writeWav(outputPath, safeDuration, emotionFrequency(emotion, true), 0.2, true);
        return outputPath;
    }

    private double emotionFrequency(String emotion, boolean lower) {
        if (emotion == null) {
            return lower ? 196.0 : 262.0;
        }
        String e = emotion.toLowerCase(Locale.ROOT);
        if (e.contains("宁静") || e.contains("calm")) {
            return lower ? 174.0 : 220.0;
        }
        if (e.contains("欢快") || e.contains("happy")) {
            return lower ? 233.0 : 330.0;
        }
        if (e.contains("激昂") || e.contains("grand") || e.contains("excit")) {
            return lower ? 220.0 : 392.0;
        }
        if (e.contains("庄重") || e.contains("warm")) {
            return lower ? 147.0 : 196.0;
        }
        return lower ? 196.0 : 262.0;
    }

    private void drawHill(Graphics2D g, int[] xs, int[] ys, int width, int height) {
        Polygon p = new Polygon();
        for (int i = 0; i < xs.length; i++) {
            p.addPoint(xs[i], ys[i]);
        }
        p.addPoint(width, height);
        p.addPoint(0, height);
        g.fillPolygon(p);
    }

    private void drawWrappedText(Graphics2D g, String text, int x, int y, int maxWidth, int lineHeight, int maxLines) {
        StringBuilder line = new StringBuilder();
        int lines = 0;
        for (int i = 0; i < text.length(); i++) {
            line.append(text.charAt(i));
            if (g.getFontMetrics().stringWidth(line.toString()) > maxWidth || text.charAt(i) == '\n') {
                String output = line.toString().replace("\n", "").trim();
                if (!output.isEmpty()) {
                    g.drawString(output, x, y + lines * lineHeight);
                    lines++;
                }
                line.setLength(0);
                if (lines >= maxLines) {
                    break;
                }
            }
        }
        if (lines < maxLines && line.length() > 0) {
            g.drawString(line.toString(), x, y + lines * lineHeight);
        }
    }

    private void writeWav(String outputPath, double seconds, double baseFrequency, double amplitude, boolean chord) throws IOException {
        File file = new File(outputPath);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        int sampleRate = 22050;
        int sampleCount = (int) (sampleRate * seconds);
        short[] samples = new short[sampleCount];
        for (int i = 0; i < sampleCount; i++) {
            double t = (double) i / sampleRate;
            double envelope = Math.min(1.0, Math.min(t / 0.15, (seconds - t) / 0.35));
            envelope = Math.max(0.04, envelope);
            double value = Math.sin(2 * Math.PI * baseFrequency * t);
            if (chord) {
                value += 0.35 * Math.sin(2 * Math.PI * baseFrequency * 1.25 * t);
                value += 0.22 * Math.sin(2 * Math.PI * baseFrequency * 1.5 * t);
            }
            samples[i] = (short) (value * envelope * amplitude * Short.MAX_VALUE);
        }

        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            int dataSize = sampleCount * 2;
            raf.writeBytes("RIFF");
            writeInt(raf, 36 + dataSize);
            raf.writeBytes("WAVE");
            raf.writeBytes("fmt ");
            writeInt(raf, 16);
            writeLE16(raf, 1);
            writeLE16(raf, 1);
            writeInt(raf, sampleRate);
            writeInt(raf, sampleRate * 2);
            writeLE16(raf, 2);
            writeLE16(raf, 16);
            raf.writeBytes("data");
            writeInt(raf, dataSize);
            for (short sample : samples) {
                raf.writeShort(sample);
            }
        }
    }

    private void writeInt(RandomAccessFile raf, int value) throws IOException {
        raf.write(value & 0xFF);
        raf.write((value >> 8) & 0xFF);
        raf.write((value >> 16) & 0xFF);
        raf.write((value >> 24) & 0xFF);
    }

    private void writeLE16(RandomAccessFile raf, int value) throws IOException {
        raf.write(value & 0xFF);
        raf.write((value >> 8) & 0xFF);
    }

    public static void ensureParent(File file) throws IOException {
        if (file.getParentFile() != null) {
            Files.createDirectories(file.getParentFile().toPath());
        }
    }
}
