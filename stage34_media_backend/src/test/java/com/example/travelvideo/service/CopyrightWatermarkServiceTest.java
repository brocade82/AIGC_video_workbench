package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CopyrightWatermarkServiceTest {
    @Test
    void embedsAndReadsBackendWatermarkWithoutTruncation() throws Exception {
        BufferedImage image = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        CopyrightWatermarkService service = new CopyrightWatermarkService();

        var embedded = service.embed(output.toByteArray(), "ZJTV|SAMPLE|2026");
        var verified = service.verify((byte[]) embedded.get("image"));

        assertTrue((Boolean) verified.get("valid"));
        assertEquals("ZJTV|SAMPLE|2026", verified.get("payload"));
        assertThrows(IllegalArgumentException.class,
                () -> service.embed(output.toByteArray(), "ZJTV|" + "x".repeat(500)));
    }
}
