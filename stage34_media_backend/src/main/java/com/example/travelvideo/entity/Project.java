package com.example.travelvideo.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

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

    /** 首次创建项目时锁定的配音和视频服务。旧项目字段为空时沿用工作台默认值。 */
    private String voiceProvider;

    private String videoProvider;

    @Column(columnDefinition = "TEXT")
    private String customMaterials;

    private String coverPath;

    private String resultVideoPath;

    private Boolean resultVideoReady = false;

    /** 分镜或素材已修改，现有成片仍是上一版。 */
    private Boolean renderOutdated = false;

    /**
     * 项目描述
     */
    @Column(columnDefinition = "TEXT")
    private String description;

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
