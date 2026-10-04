package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;

/** 配音语种决定朗读文本和音色；旧项目默认中文。 */
public final class VoiceLanguage {
    public static final String CHINESE = "zh";
    public static final String ENGLISH = "en";

    private VoiceLanguage() { }

    public static String normalize(String value) {
        String language = value == null || value.isBlank() ? CHINESE : value.trim();
        if (!CHINESE.equals(language) && !ENGLISH.equals(language)) {
            throw new IllegalArgumentException("配音语言只支持中文或英文");
        }
        return language;
    }

    public static String forProject(Project project) {
        return normalize(project.getVoiceLanguage());
    }

    public static String label(String value) {
        return ENGLISH.equals(normalize(value)) ? "英文" : "中文";
    }

    public static String textFor(Project project, Storyboard shot) {
        String narration = shot.getNarration() == null ? "" : shot.getNarration().trim();
        if (CHINESE.equals(forProject(project))) {
            return narration.isBlank() ? project.getTitle() : narration;
        }
        // 英文旁白可在分镜工作台直接编辑；首次导入中文分镜时取已有英文字幕。
        if (isEnglish(narration)) return narration;
        String subtitle = shot.getSubtitle();
        if (subtitle != null && subtitle.contains("||")) {
            String english = subtitle.substring(subtitle.indexOf("||") + 2).trim();
            if (isEnglish(english)) return english;
        }
        throw new IllegalArgumentException("第 " + shot.getSceneNo()
                + " 个分镜缺少英文旁白，请补充英文配音文本后重新生成");
    }

    public static boolean isEnglish(String text) {
        return text != null && text.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN)
                && text.codePoints().noneMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
    }
}
