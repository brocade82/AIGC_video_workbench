package com.example.travelvideo.service;

import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * LSB 隐形溯源水印：对图片右下角区域的最低有效位写入 ZJTV 溯源负载。
 */
@Service
public class CopyrightWatermarkService {

    private static final byte[] MARKER = new byte[]{(byte) 0x5A, (byte) 0x4A};
    private static final int REGION_WIDTH = 160;
    private static final int REGION_HEIGHT = 20;

    public Map<String, Object> embed(byte[] imageBytes, String payload) throws Exception {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (source == null) {
            throw new IllegalArgumentException("无法解析图片");
        }
        BufferedImage target = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        target.getGraphics().drawImage(source, 0, 0, null);

        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
        byte[] data = new byte[MARKER.length + payloadBytes.length + 2];
        System.arraycopy(MARKER, 0, data, 0, MARKER.length);
        System.arraycopy(payloadBytes, 0, data, MARKER.length, payloadBytes.length);

        int regionX = Math.max(0, target.getWidth() - REGION_WIDTH);
        int regionY = Math.max(0, target.getHeight() - REGION_HEIGHT);
        // 每个像素只写入蓝色通道的最低位。
        int capacity = (target.getWidth() - regionX) * (target.getHeight() - regionY);
        int neededBits = data.length * 8;
        if (neededBits > capacity) {
            throw new IllegalArgumentException("水印负载过长");
        }

        int bitIndex = 0;
        for (int y = regionY; y < target.getHeight(); y++) {
            for (int x = regionX; x < target.getWidth(); x++) {
                int rgb = target.getRGB(x, y);
                int blue = rgb & 0xFF;
                int bit = bitIndex < neededBits ? ((data[bitIndex / 8] >> (7 - (bitIndex % 8))) & 1) : 0;
                blue = (blue & 0xFE) | bit;
                target.setRGB(x, y, (rgb & 0xFFFF00) | blue);
                bitIndex++;
            }
        }

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(target, "png", output);

        Map<String, Object> result = new HashMap<>();
        result.put("payload", payload);
        result.put("digest", digest(payload));
        result.put("algorithm", "LSB-PIXEL");
        result.put("image", output.toByteArray());
        return result;
    }

    public Map<String, Object> verify(byte[] imageBytes) throws Exception {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(imageBytes));
        Map<String, Object> result = new HashMap<>();
        if (source == null) {
            result.put("valid", false);
            result.put("payload", "");
            return result;
        }

        int regionX = Math.max(0, source.getWidth() - REGION_WIDTH);
        int regionY = Math.max(0, source.getHeight() - REGION_HEIGHT);
        int bitCount = (source.getWidth() - regionX) * (source.getHeight() - regionY);
        byte[] data = new byte[(bitCount + 7) / 8];
        int bitIndex = 0;
        for (int y = regionY; y < source.getHeight() && bitIndex < bitCount; y++) {
            for (int x = regionX; x < source.getWidth() && bitIndex < bitCount; x++) {
                int blue = source.getRGB(x, y) & 0xFF;
                data[bitIndex / 8] |= (byte) ((blue & 1) << (7 - (bitIndex % 8)));
                bitIndex++;
            }
        }

        if (data.length < MARKER.length + 1) {
            result.put("valid", false);
            result.put("payload", "");
            return result;
        }
        for (int i = 0; i < MARKER.length; i++) {
            if (data[i] != MARKER[i]) {
                result.put("valid", false);
                result.put("payload", "");
                return result;
            }
        }
        int end = data.length;
        while (end > MARKER.length && data[end - 1] == 0) {
            end--;
        }
        if (end <= MARKER.length) {
            result.put("valid", false);
            result.put("payload", "");
            return result;
        }
        String payload = new String(data, MARKER.length, end - MARKER.length, StandardCharsets.UTF_8);
        boolean valid = payload.startsWith("ZJTV|");
        result.put("valid", valid);
        result.put("payload", payload);
        result.put("digest", digest(payload));
        return result;
    }

    public String buildPayload(Long projectId, Integer sceneNo, String city, String scenic) {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
        return "ZJTV|P" + projectId + "|S" + String.format("%02d", sceneNo) + "|"
                + (city == null ? "ZJ" : city) + "|" + (scenic == null ? "" : scenic) + "|" + stamp;
    }

    public String digest(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] bytes = md.digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }
}
