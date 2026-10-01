package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SafetyServiceTest {
    private final SafetyService safety = new SafetyService();

    @Test
    void blocksHighRiskTextAndVisualPrompt() {
        assertThrows(IllegalArgumentException.class, () -> safety.requireSafe("文案", "赌博宣传", false));
        assertThrows(IllegalArgumentException.class, () -> safety.requireSafe("画面", "血腥场面", true));
        assertDoesNotThrow(() -> safety.requireSafe("文案", "西湖日出与古街风光", false));
    }
}
