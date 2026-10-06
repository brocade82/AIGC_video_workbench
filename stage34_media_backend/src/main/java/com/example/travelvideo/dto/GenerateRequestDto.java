package com.example.travelvideo.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 项目A（浙江文旅AI生成系统）的文案分镜生成请求DTO
 * 对应项目A backend/storyboard_schema.py 中的 GenerateRequest
 */
@Data
public class GenerateRequestDto {

    /**
     * 浙江地级市名称
     * 可选值：["杭州", "宁波", "温州", "嘉兴", "湖州", "绍兴", "金华", "衢州", "舟山", "台州", "丽水"]
     */
    @NotBlank(message = "城市不能为空")
    @JsonProperty("city")
    private String city;

    /**
     * 具体景区名称
     * 可选值：["西湖", "雁荡山", "乌镇", "西塘古镇", "普陀山", "神仙居",
     * "天台山", "仙都", "江郎山", "横店影视城", "南浔古镇",
     * "西溪国家湿地公园", "千岛湖", "台州府城", "云和梯田"]
     */
    @JsonProperty("scenic_spot")
    private String scenicSpot = "";

    /**
     * 主题
     * 可选值：["自然风光", "人文历史", "美食", "综合"]
     */
    @NotBlank(message = "主题不能为空")
    @JsonProperty("theme")
    private String theme;

    /**
     * 目标人群
     * 可选值：["年轻人", "家庭亲子", "老年人", "游客", "商务"]
     */
    @NotBlank(message = "目标人群不能为空")
    @JsonProperty("target_audience")
    private String targetAudience;

    /**
     * 视频风格
     * 可选值：["大气磅礴", "唯美抒情", "活泼快剪", "纪实人文", "科技感"]
     */
    @NotBlank(message = "视频风格不能为空")
    @JsonProperty("video_style")
    private String videoStyle;

    /**
     * 视频时长
     * 可选值：["15s", "30s", "60s", "90s", "3min"]
     */
    @NotBlank(message = "视频时长不能为空")
    @JsonProperty("duration")
    private String duration;

    /**
     * 自定义补充素材
     */
    @JsonProperty("custom_materials")
    private String customMaterials = "";

    /** 与阶段二约定的新可选字段；现有阶段二可忽略，待其负责人接入。 */
    @JsonProperty("aspect_ratio")
    private String aspectRatio = "16:9";

    @JsonProperty("voice_language")
    private String voiceLanguage = "zh";

    @JsonProperty("target_duration_seconds")
    private Integer targetDurationSeconds;

    @JsonProperty("content_plan_override")
    private java.util.Map<String, Object> contentPlanOverride;
    @JsonProperty("copywriting_override")
    private String copywritingOverride;
    @JsonProperty("title_override")
    private String titleOverride;
    @JsonProperty("generation_mode")
    private String generationMode = "full";
}
