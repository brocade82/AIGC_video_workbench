package com.example.travelvideo.service;

import java.util.List;

/** 工作台展示的主题，以及新生成任务需要避开的已下线主题。 */
public final class WorkbenchThemePolicy {
    public static final List<String> AVAILABLE_THEMES = List.of("自然风光", "人文历史", "美食", "综合");
    private static final List<String> RETIRED_THEME_TERMS = List.of(
            "非遗", "非物质文化", "东阳木雕", "杭罗织造技艺", "湖笔制作技艺",
            "金华火腿腌制技艺", "蓝夹缬技艺", "龙泉宝剑锻制技艺", "龙泉青瓷烧制技艺",
            "瓯塑", "青田石雕", "庆元木拱桥传统营造技艺", "绍兴黄酒酿制技艺", "越剧");

    private WorkbenchThemePolicy() {
    }

    public static String requireGeneratable(String theme) {
        String selected = theme == null || theme.isBlank() ? "综合" : theme.trim();
        if (RETIRED_THEME_TERMS.stream().anyMatch(selected::contains)) {
            throw new IllegalArgumentException("该生成主题已下线: " + selected);
        }
        return selected;
    }
}
