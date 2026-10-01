package com.example.travelvideo.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkbenchThemePolicyTest {
    @Test
    void removesHeritageThemesWhileKeepingOtherCustomThemes() {
        assertEquals(List.of("自然风光", "人文历史", "美食", "综合"),
                WorkbenchThemePolicy.AVAILABLE_THEMES);
        assertEquals("综合", WorkbenchThemePolicy.requireGeneratable(null));
        assertEquals("自然风光", WorkbenchThemePolicy.requireGeneratable(" 自然风光 "));
        assertEquals("山水人文", WorkbenchThemePolicy.requireGeneratable("山水人文"));
        assertEquals("乡村共富", WorkbenchThemePolicy.requireGeneratable("乡村共富"));
        assertThrows(IllegalArgumentException.class,
                () -> WorkbenchThemePolicy.requireGeneratable("非遗文化"));
        assertThrows(IllegalArgumentException.class,
                () -> WorkbenchThemePolicy.requireGeneratable("东阳木雕"));
    }
}
