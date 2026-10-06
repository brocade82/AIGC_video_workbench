package com.example.travelvideo.service;

import com.example.travelvideo.config.MiniMaxAIConfigProperties;
import com.example.travelvideo.config.ComfyUiConfigProperties;
import com.example.travelvideo.config.XfyunTtsConfigProperties;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.provider.WorkbenchMusicProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;

/** 首次创建项目时选择媒体服务；新服务接入时在这里注册选项。 */
@Service
public class WorkbenchMediaOptionsService {
    public static final String EDGE = "edge";
    public static final String XFYUN = "xfyun";
    public static final String MINIMAX = "minimax";
    public static final String LOCAL = "local";
    public static final String COMFYUI_CLOUD = "comfyui-cloud";
    public static final String COMFYUI_CLOUD_NEW = "comfyui-cloud-new";
    public static final String FUTURE_VOICE = "future-voice";
    public static final String FUTURE_VIDEO = "future-video";
    public static final String NO_MUSIC = "none";
    public static final String FUTURE_MUSIC = "future-music";

    private final MiniMaxAIConfigProperties minimax;
    private final ComfyUiConfigProperties comfyui;
    private final XfyunTtsConfigProperties xfyun;
    private final String mediaMode;
    private final List<WorkbenchMusicProvider> musicProviders;

    public WorkbenchMediaOptionsService(
            MiniMaxAIConfigProperties minimax,
            ComfyUiConfigProperties comfyui,
            XfyunTtsConfigProperties xfyun,
            @Value("${workbench.media-mode:api}") String mediaMode,
            List<WorkbenchMusicProvider> musicProviders) {
        this.minimax = minimax;
        this.comfyui = comfyui;
        this.xfyun = xfyun;
        this.mediaMode = mediaMode;
        this.musicProviders = List.copyOf(musicProviders);
    }

    public Map<String, Object> options() {
        List<Map<String, Object>> musicOptions = new ArrayList<>();
        musicOptions.add(option(NO_MUSIC, "无额外背景音乐", true,
                "不生成平台音乐；原视频有声音时合成保留原声"));
        for (WorkbenchMusicProvider provider : musicProviders) {
            musicOptions.add(option(provider.id(), provider.label(), provider.isConfigured(),
                    provider.configurationMessage()));
        }
        if (musicProviders.isEmpty()) {
            musicOptions.add(pendingOption(FUTURE_MUSIC, "平台音乐 API", "尚未接入具体平台"));
        }
        musicOptions.addAll(List.of(
                pendingOption("minimax-music", "MiniMax Music", "根据音乐风格与创作描述生成配乐"),
                pendingOption("stable-audio", "Stable Audio", "根据文字描述生成音乐与音效"),
                pendingOption("mubert-music", "Mubert", "面向视频场景的背景音乐与循环音轨")));
        return Map.of(
                "outputFormats", VideoOutputSettings.options(),
                "voiceProviders", List.of(
                        voiceOption(EDGE, "Edge TTS", true, "支持中文和英文配音", List.of("zh", "en")),
                        voiceOption(XFYUN, "科大讯飞语音合成", xfyun.isConfigured(),
                                xfyun.isConfigured() ? "已配置" : "尚未配置讯飞 APPID、APIKey、APISecret",
                                xfyun.getEnglishVoice() == null || xfyun.getEnglishVoice().isBlank()
                                        ? List.of("zh") : List.of("zh", "en")),
                        pendingOption("cosyvoice", "阿里云 CosyVoice", "自然语音合成，支持中文与英文配音"),
                        pendingOption("elevenlabs-tts", "ElevenLabs", "多语言配音与多种音色"),
                        pendingOption("azure-tts", "Azure TTS", "多语言神经网络语音合成")),
                "voiceLanguages", List.of(Map.of("id", "zh", "label", "中文"), Map.of("id", "en", "label", "英文")),
                "defaultVoiceLanguage", VoiceLanguage.CHINESE,
                "videoProviders", List.of(
                        option(LOCAL, "图片合成（无模型）", true, "直接用素材图片合成视频，不调用图生视频模型"),
                        option(MINIMAX, "MiniMax 网页 API（图生视频）", minimaxConfigured(),
                                minimaxConfigured() ? "已配置" : "未配置 MiniMax API Key"),
                        option(COMFYUI_CLOUD, "自部署模型（旧 ComfyUI 实例）", cloudComfyConfigured(),
                                cloudComfyConfigured() ? "已配置旧实例地址" : "未配置 COMFYUI_CLOUD_BASE_URL"),
                        option(COMFYUI_CLOUD_NEW, "自部署模型（新 ComfyUI 实例）", newCloudComfyConfigured(),
                                newCloudComfyConfigured() ? "已配置新实例地址" : "未配置 COMFYUI_NEW_CLOUD_BASE_URL"),
                        pendingOption("wan-video", "阿里云万相", "根据文字或参考图片生成视频"),
                        pendingOption("vidu-video", "Vidu", "支持文生视频与参考图片生成视频")),
                "musicProviders", musicOptions,
                "defaultVoiceProvider", EDGE,
                "defaultVideoProvider", defaultVideoProvider(),
                "defaultMusicProvider", NO_MUSIC);
    }

    public String voiceForProject(Project project) {
        return validateVoice(project.getVoiceProvider());
    }

    /** 仅生成分镜时保存服务选择，实际生成媒体时再检查平台配置。 */
    public String scriptVoiceChoice(String value) {
        String id = value == null || value.isBlank() ? EDGE : value.trim();
        if (!List.of(EDGE, XFYUN).contains(id)) throw new IllegalArgumentException("不支持的配音服务: " + id);
        return id;
    }
    public String scriptVideoChoice(String value) {
        String id = value == null || value.isBlank() ? defaultVideoProvider() : value.trim();
        if (!List.of(LOCAL, MINIMAX, COMFYUI_CLOUD, COMFYUI_CLOUD_NEW).contains(id)) throw new IllegalArgumentException("不支持的视频服务: " + id);
        return id;
    }
    public String scriptMusicChoice(String value) {
        String id = value == null || value.isBlank() ? NO_MUSIC : value.trim();
        if (!NO_MUSIC.equals(id) && musicProviders.stream().noneMatch(p -> p.id().equals(id)))
            throw new IllegalArgumentException("不支持的配乐服务: " + id);
        return id;
    }

    public String videoForProject(Project project) {
        String saved = project.getVideoProvider();
        // 早期项目未保存服务时继续沿用原有规则；新建项目使用新的默认选项。
        return validateVideo(saved == null || saved.isBlank() ? legacyVideoProvider() : saved);
    }

    public String musicForProject(Project project) {
        String saved = project.getMusicProvider();
        if (saved == null || saved.isBlank()) return NO_MUSIC;
        if (FUTURE_MUSIC.equals(saved.trim())) {
            throw new IllegalArgumentException("平台音乐 API 尚未接入，当前不可选择");
        }
        // 已生成音轨的重试可以复用本地文件；只有需要重新生成时才检查平台配置。
        return saved.trim();
    }

    public String validateMusic(String value) {
        String selected = value == null || value.isBlank() ? NO_MUSIC : value.trim();
        if (NO_MUSIC.equals(selected)) return NO_MUSIC;
        if (FUTURE_MUSIC.equals(selected)) {
            throw new IllegalArgumentException("平台音乐 API 尚未接入，当前不可选择");
        }
        return musicProvider(selected).id();
    }

    public WorkbenchMusicProvider musicProvider(String id) {
        WorkbenchMusicProvider provider = musicProviders.stream()
                .filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("不支持的背景音乐服务: " + id));
        if (!provider.isConfigured()) {
            throw new IllegalArgumentException("背景音乐服务尚未配置: " + provider.label()
                    + "，" + provider.configurationMessage());
        }
        return provider;
    }

    public String validateVoice(String value) {
        String selected = value == null || value.isBlank() ? EDGE : value.trim();
        if (EDGE.equals(selected)) return EDGE;
        if (XFYUN.equals(selected)) {
            if (!xfyun.isConfigured()) {
                throw new IllegalArgumentException("讯飞语音合成未配置，当前不可选择");
            }
            return XFYUN;
        }
        if (FUTURE_VOICE.equals(selected)) {
            throw new IllegalArgumentException("新配音 API 尚未接入，当前不可选择");
        }
        throw new IllegalArgumentException("不支持的配音服务: " + selected);
    }

    public String validateVoiceLanguage(String provider, String value) {
        String language = VoiceLanguage.normalize(value);
        if (XFYUN.equals(validateVoice(provider)) && VoiceLanguage.ENGLISH.equals(language)
                && (xfyun.getEnglishVoice() == null || xfyun.getEnglishVoice().isBlank())) {
            throw new IllegalArgumentException("讯飞尚未配置英文音色，请选择 Edge TTS 或配置 XFYUN_TTS_ENGLISH_VOICE");
        }
        return language;
    }

    /** 声线在创建项目时保存；仅生成文案时也校验类型，但不要求平台已配置。 */
    public String validateVoiceName(String provider, String language, String value) {
        String selectedProvider = scriptVoiceChoice(provider);
        if (EDGE.equals(selectedProvider)) return EdgeVoiceCatalog.normalize(language, value);
        VoiceLanguage.normalize(language);
        if (value != null && !value.isBlank() && !EdgeVoiceCatalog.AUTO.equals(value.trim())) {
            throw new IllegalArgumentException("当前配音服务仅支持平台默认声线，Edge 声线只能用于 Edge TTS");
        }
        return EdgeVoiceCatalog.AUTO;
    }

    public String validateVideo(String value) {
        String selected = value == null || value.isBlank() ? defaultVideoProvider() : value.trim();
        if (LOCAL.equals(selected)) return LOCAL;
        if (MINIMAX.equals(selected)) {
            if (!minimaxConfigured()) {
                throw new IllegalArgumentException("MiniMax API Key 未配置，当前不可选择");
            }
            return MINIMAX;
        }
        if (COMFYUI_CLOUD.equals(selected)) {
            if (!cloudComfyConfigured()) throw new IllegalArgumentException("云端 ComfyUI 地址未配置");
            return COMFYUI_CLOUD;
        }
        if (COMFYUI_CLOUD_NEW.equals(selected)) {
            if (!newCloudComfyConfigured()) throw new IllegalArgumentException("新实例 ComfyUI 地址未配置");
            return COMFYUI_CLOUD_NEW;
        }
        if (FUTURE_VIDEO.equals(selected)) {
            throw new IllegalArgumentException("新视频 API 尚未接入，当前不可选择");
        }
        throw new IllegalArgumentException("不支持的视频服务: " + selected);
    }

    private String defaultVideoProvider() {
        boolean apiMode = "api".equalsIgnoreCase(mediaMode) || "real".equalsIgnoreCase(mediaMode);
        if (apiMode && newCloudComfyConfigured()) return COMFYUI_CLOUD_NEW;
        return legacyVideoProvider();
    }

    private String legacyVideoProvider() {
        boolean apiMode = "api".equalsIgnoreCase(mediaMode) || "real".equalsIgnoreCase(mediaMode);
        return apiMode && minimaxConfigured() ? MINIMAX : LOCAL;
    }

    private boolean minimaxConfigured() {
        return minimax.getApiKey() != null && !minimax.getApiKey().isBlank();
    }

    public boolean isGeneratedVideo(String provider) {
        return MINIMAX.equals(provider) || COMFYUI_CLOUD.equals(provider)
                || COMFYUI_CLOUD_NEW.equals(provider);
    }

    private boolean cloudComfyConfigured() {
        return comfyui.getCloudBaseUrl() != null && !comfyui.getCloudBaseUrl().isBlank();
    }

    private boolean newCloudComfyConfigured() {
        return comfyui.getNewCloudBaseUrl() != null && !comfyui.getNewCloudBaseUrl().isBlank();
    }

    private Map<String, Object> option(String id, String label, boolean available, String description) {
        return Map.of("id", id, "label", label, "available", available, "description", description,
                "status", available ? "available" : "unconfigured");
    }

    /** 展示预留平台；填入预留配置也不会启用尚未实现的适配器。 */
    private Map<String, Object> pendingOption(String id, String label, String description) {
        return Map.of("id", id, "label", label, "available", false, "description", description,
                "status", "pending");
    }

    private Map<String, Object> voiceOption(String id, String label, boolean available,
                                           String description, List<String> languages) {
        var result = new java.util.LinkedHashMap<>(option(id, label, available, description));
        result.put("languages", languages);
        if (EDGE.equals(id)) result.put("voices", EdgeVoiceCatalog.options());
        return result;
    }
}
