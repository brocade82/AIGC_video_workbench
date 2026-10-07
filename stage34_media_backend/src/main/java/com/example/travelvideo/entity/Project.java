package com.example.travelvideo.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "projects")
@Data
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 用户可见的项目序号，删除后会自动重排 */
    private Integer serialNo;

    /**
     * 项目标题
     */
    @Column(nullable = false)
    private String title;

    /**
     * 旅游目的地
     */
    private String destination;

    /**
     * 视频主题
     */
    private String theme;

    private String city;

    private String scenicSpot;

    private String targetAudience;

    private String videoStyle;

    private String duration;

    /** 首次创建项目时锁定的媒体服务。旧项目字段为空时沿用工作台默认值。 */
    private String voiceProvider;

    /** 首次创建时选择的配音语言：zh 中文、en 英文；旧项目为空时使用中文。 */
    private String voiceLanguage;

    /** Edge 声线 ID；auto/空值沿用原有自动选声线逻辑，旧项目无需迁移取值。 */
    @Column(length = 80)
    private String voiceName;

    private String videoProvider;

    /** 项目画幅与最终输出规格；旧项目为空时按 16:9、720P、裁切铺满处理。 */
    private String aspectRatio;
    private String outputResolution;
    private String fitMode;
    private Integer videoFps;
    private Integer videoSteps;
    private Long videoSeed;

    private String musicProvider;

    /** 成片配乐增益百分比；为空时沿用所选服务的默认混音。 */
    private Integer musicVolumePercent;
    private Boolean musicDuckingEnabled;

    /** 用户指定的全片配乐描述；为空时使用阶段二的配乐建议。 */
    @Column(columnDefinition = "TEXT")
    private String musicPrompt;

    @Column(columnDefinition = "TEXT")
    private String musicPath;

    /** 服务、提示词和时长的摘要，用于重试时复用已生成音轨。 */
    private String musicFingerprint;

    @Column(columnDefinition = "TEXT")
    private String customMaterials;

    /** 创建任务时选中的已授权图片；重新生成分镜时沿用。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "project_selected_assets", joinColumns = @JoinColumn(name = "project_id"))
    @Column(name = "asset_id")
    private List<Long> selectedAssetIds = new ArrayList<>();

    private String coverPath;

    private String resultVideoPath;

    private Boolean resultVideoReady = false;

    /** 分镜或素材已修改，现有成片仍是上一版。 */
    private Boolean renderOutdated = false;

    /**
     * 内容策划页独立保存的完整文案；逐镜文案编辑不反向覆盖此字段。
     */
    @Column(columnDefinition = "TEXT")
    private String description;
    @Column(columnDefinition = "LONGTEXT")
    private String ragSourcesJson;

    @Column(columnDefinition = "LONGTEXT")
    private String contentPlanJson;
    private Boolean contentNeedsStoryboard;
    private String contentArchiveId;
    /** 独立于媒体更新时间；旧项目没有可靠记录时保持为空。 */
    private LocalDateTime contentSavedAt;
    private LocalDateTime contentGeneratedAt;
    private LocalDateTime storyboardGeneratedAt;

    /** Current storyboard scheme's Stage2 archive; earlier schemes remain in the project archive. */
    private String stage2ArchiveId;

    /**
     * 项目状态
     */
    private String status;

    /**
     * 创建时间
     */
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
    private LocalDateTime updatedAt;

    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();

        if (createdAt == null) {
            createdAt = now;
        }

        if (status == null || status.isBlank()) {
            status = "DRAFT";
        }

        updatedAt = now;
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
