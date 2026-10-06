package com.example.travelvideo.service;

import java.util.List;
import java.util.Map;

/** Edge 声线目录：前端选项和后端校验共用；新增声线只需在此注册。 */
public final class EdgeVoiceCatalog {
    public static final String AUTO = "auto";
    private static final List<Voice> VOICES = List.of(
            new Voice("zh-CN-XiaoxiaoNeural", "晓晓 · 女声", "zh", "温暖亲切", "适合抒情旁白、景区导览与故事叙述。"),
            new Voice("zh-CN-XiaoyiNeural", "晓伊 · 女声", "zh", "活泼轻快", "适合青春旅行、轻松故事与趣味内容。"),
            new Voice("zh-CN-YunxiNeural", "云希 · 男声", "zh", "阳光活泼", "适合旅行叙事、年轻风格与轻松介绍。"),
            new Voice("zh-CN-YunyangNeural", "云扬 · 男声", "zh", "沉稳专业", "适合城市形象、资讯介绍与正式解说。"),
            new Voice("zh-CN-YunjianNeural", "云健 · 男声", "zh", "热情有力", "适合大气宣传、动感旅行与激昂内容。"),
            new Voice("zh-CN-YunxiaNeural", "云夏 · 男声", "zh", "亲切可爱", "适合趣味介绍、轻松故事与卡通内容。"),
            new Voice("en-US-AriaNeural", "Aria · 女声 · 美式英语", "en", "积极自信", "适合英文资讯、旅行介绍与故事叙述。"),
            new Voice("en-US-JennyNeural", "Jenny · 女声 · 美式英语", "en", "友善温柔", "适合英文导览、温暖叙事与日常介绍。"),
            new Voice("en-US-GuyNeural", "Guy · 男声 · 美式英语", "en", "热情有力", "适合英文宣传、动感旅行与激昂内容。"),
            new Voice("en-US-ChristopherNeural", "Christopher · 男声 · 美式英语", "en", "沉稳权威", "适合英文正式解说、纪录片与资讯介绍。"),
            new Voice("en-GB-SoniaNeural", "Sonia · 女声 · 英式英语", "en", "友善积极", "适合英式英语导览、轻松介绍与旅行旁白。"),
            new Voice("en-GB-RyanNeural", "Ryan · 男声 · 英式英语", "en", "友善积极", "适合英式英语旅行介绍、故事叙述与日常旁白。"));

    private EdgeVoiceCatalog() { }

    public static List<Map<String, String>> options() {
        // 特点与用途基于 Edge VoicePersonalities / ContentCategories 标签整理，供选声参考。
        return VOICES.stream().map(v -> Map.of("id", v.id(), "label", v.label(), "language", v.language(),
                "traits", v.traits(), "description", v.description())).toList();
    }

    public static String normalize(String language, String value) {
        String selected = value == null || value.isBlank() ? AUTO : value.trim();
        String normalizedLanguage = VoiceLanguage.normalize(language);
        if (AUTO.equals(selected)) return AUTO;
        Voice voice = VOICES.stream().filter(v -> v.id().equals(selected)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("不支持的 Edge 声线: " + selected));
        if (!voice.language().equals(normalizedLanguage)) {
            throw new IllegalArgumentException("所选 Edge 声线与配音语言不匹配，请重新选择声线");
        }
        return voice.id();
    }

    public static String label(String value) {
        return VOICES.stream().filter(v -> v.id().equals(value)).map(Voice::label).findFirst().orElse("自动选择");
    }

    private record Voice(String id, String label, String language, String traits, String description) { }
}
