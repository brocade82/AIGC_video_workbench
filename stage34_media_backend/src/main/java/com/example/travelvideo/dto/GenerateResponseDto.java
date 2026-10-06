package com.example.travelvideo.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

/**
 * 项目A（浙江文旅AI生成系统）的文案分镜生成响应DTO
 * 对应项目A backend/storyboard_schema.py 中的 GenerateResponse
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class GenerateResponseDto {
    @JsonProperty("generation_mode")
    private String generationMode = "full";

    @JsonProperty("content_plan")
    private com.fasterxml.jackson.databind.JsonNode contentPlan;

    /** Full wire response, retained before DTO mapping can discard unknown fields. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String rawResponseJson;

    /**
     * 视频标题
     */
    @JsonProperty("title")
    private String title;

    /**
     * 总时长
     */
    @JsonProperty("total_duration")
    private String totalDuration;

    /**
     * 目标人群
     */
    @JsonProperty("target_audience")
    private String targetAudience;

    /**
     * 视频风格
     */
    @JsonProperty("style")
    private String style;

    /**
     * 城市
     */
    @JsonProperty("city")
    private String city;

    /**
     * 景区
     */
    @JsonProperty("scenic_spot")
    private String scenicSpot;

    /**
     * 完整宣传文案
     */
    @JsonProperty("copywriting")
    private String copywriting;

    /**
     * 分镜脚本列表
     */
    @JsonProperty("storyboard")
    private List<StoryboardShotDto> storyboard;

    /**
     * RAG参考素材列表
     */
    @JsonProperty("rag_sources")
    private List<RagSourceDto> ragSources;

    /**
     * 单个分镜镜头DTO
     * 对应项目A StoryboardShot
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StoryboardShotDto {
        /**
         * 镜头序号，从1开始
         */
        @JsonProperty("shot_id")
        private Integer shotId;

        @JsonProperty("shot_type")
        private String shotType;
        @JsonProperty("prompt")
        private String prompt;
        @JsonProperty("start_time")
        private String startTime;
        @JsonProperty("end_time")
        private String endTime;

        /**
         * 镜头时长，如"3s"
         */
        @JsonProperty("duration")
        private String duration;

        /** 数值型镜头时长；新接口优先使用。 */
        @JsonProperty("duration_seconds")
        private Double durationSeconds;

        @JsonProperty("timing_warning")
        private String timingWarning;

        /**
         * 景别：远景/全景/中景/近景/特写
         */
        @JsonProperty("scene_type")
        private String sceneType;

        /**
         * 画面描述，包含构图、色彩、动作
         */
        @JsonProperty("visual_description")
        private String visualDescription;

        @JsonProperty("camera_movement")
        private String cameraMovement;

        /** 只属于当前镜头的文案，不再依赖顶层字符串拆分。 */
        @JsonProperty("copywriting")
        private String copywriting;

        /**
         * 旁白/台词/字幕
         */
        @JsonProperty("narration")
        private String narration;

        /** 中文字幕；阶段二未提供时可回退到 narration。 */
        @JsonProperty("subtitle_zh")
        private String subtitleZh;

        /** 英文字幕；与 subtitle_zh 组合后由 FFmpeg 渲染为上下两行。 */
        @JsonProperty("subtitle_en")
        private String subtitleEn;

        /** 兼容旧接口的单字段字幕，支持“中文||English”。 */
        @JsonProperty("subtitle")
        private String subtitle;

        /** 阶段二给出的配音情绪。 */
        @JsonProperty("emotion")
        private String emotion;

        /**
         * 配乐风格描述
         */
        @JsonProperty("bgm_style")
        private String bgmStyle;

        /**
         * 转场方式
         */
        @JsonProperty("transition")
        private String transition = "切";

        /** Stage2 图片向量检索返回的候选素材，按相似度从高到低排列。 */
        @JsonProperty("candidate_images")
        private List<CandidateImageDto> candidateImages;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CandidateImageDto {
        @JsonProperty("source")
        private String source;
        @JsonProperty("photographer_url")
        private String photographerUrl;
        @JsonProperty("local_path")
        private String localPath;
        @JsonProperty("abs_path")
        private String absPath;
        @JsonProperty("image_url")
        private String imageUrl;
        @JsonProperty("alt")
        private String alt;
        @JsonProperty("query")
        private String query;
        @JsonProperty("photographer")
        private String photographer;
        @JsonProperty("url")
        private String sourceUrl;
        @JsonProperty("width")
        private Integer width;
        @JsonProperty("height")
        private Integer height;
        @JsonProperty("score")
        private Double score;
    }

    /**
     * RAG检索来源DTO
     * 对应项目A RagSource
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RagSourceDto {
        @JsonProperty("source_id") private String sourceId;
        @JsonProperty("source_uri") private String sourceUri;
        @JsonProperty("score") private Double score;
        @JsonProperty("search_query") private String searchQuery;
        @JsonProperty("material_name")
        private String materialName;
        @JsonProperty("scene_type")
        private String sceneType;
        @JsonProperty("snippet")
        private String snippet;
    }
}
