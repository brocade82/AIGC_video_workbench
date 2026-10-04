package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VideoDurationSettingsTest {
    @Test
    void keepsAllTwelveFifteenSecondChoicesWithoutRounding() {
        assertEquals(List.of("15s", "30s", "45s", "60s", "75s", "90s",
                "105s", "120s", "135s", "150s", "165s", "3min"), VideoDurationSettings.choices());
        for (int seconds = 15; seconds <= 180; seconds += 15) {
            assertEquals(seconds, VideoDurationSettings.seconds(VideoDurationSettings.label(seconds)));
        }
        assertEquals(30, VideoDurationSettings.seconds(null));
        assertEquals("3min", VideoDurationSettings.normalize("180s"));
        assertThrows(IllegalArgumentException.class, () -> VideoDurationSettings.normalize("40s"));
        assertThrows(IllegalArgumentException.class, () -> VideoDurationSettings.normalize("195s"));
    }

    @Test
    void preservesUserTargetWhileAdaptingToUnchangedStage2() {
        assertEquals("60s", VideoDurationSettings.stage2Duration("45s"));
        assertEquals("90s", VideoDurationSettings.stage2Duration("105s"));
        assertEquals("3min", VideoDurationSettings.stage2Duration("165s"));
        assertEquals("原有要求", VideoDurationSettings.stage2Materials("60s", "原有要求"));
        assertTrue(VideoDurationSettings.stage2Materials("45s", "原有要求").startsWith("原有要求\n\n"));
        assertTrue(VideoDurationSettings.stage2Materials("45s", "原有要求").contains("45 秒"));
        var first = new Storyboard(); first.setDuration(30);
        var second = new Storyboard(); second.setDuration(30);
        VideoDurationSettings.fitGeneratedShots("45s", List.of(first, second));
        assertEquals(23, first.getDuration());
        assertEquals(22, second.getDuration());
        assertEquals(45, first.getDuration() + second.getDuration());
    }
}
