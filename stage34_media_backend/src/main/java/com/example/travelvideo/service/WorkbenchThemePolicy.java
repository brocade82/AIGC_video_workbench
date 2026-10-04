package com.example.travelvideo.service;

import java.util.List;

/** 与新阶段二保持一致的主题；继续允许自定义文旅主题。 */
public final class WorkbenchThemePolicy {
    public static final List<String> AVAILABLE_THEMES = List.of("自然风光", "人文历史", "非遗文化", "美食", "综合");

    private WorkbenchThemePolicy() {
    }

    public static String requireGeneratable(String theme) {
        String selected = theme == null || theme.isBlank() ? "综合" : theme.trim();
        return selected;
    }
}
