package com.example.travelvideo.entity;

import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.*;

@Entity
@Table(name = "storyboards")
public class Storyboard {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 第几幕
     */
    private Integer sceneNo;

    /** 阶段二镜头角色与英文生成提示词。旧项目无值时按正片处理。 */
    private String shotType;
    @Column(columnDefinition = "TEXT")
    private String generationPrompt;
    private String startTime;
    private String endTime;
    /** 阶段二候选配图及出处；只由后端生成或选材流程写入。 */
    @Column(columnDefinition = "LONGTEXT")
    private String candidateImagesJson;

    /** 景别：远景/全景/中景/近景/特写 */
    private String sceneType;

    /** 转场方式 */
    private String transition;

    @Column(columnDefinition = "TEXT")
    private String cameraMovement;

    /**
     * 画面提示词
     */
    @Column(columnDefinition = "TEXT")
    private String visualPrompt;

    /**
     * 阶段二宣传文案中与当前镜头对应的段落，用于素材匹配与画面生成。
     */
    @Column(columnDefinition = "TEXT")
    private String copywriting;

    /**
     * 配音文本
     */
    @Column(columnDefinition = "TEXT")
    private String narration;

    /**
     * 情绪
     */
    private String emotion;

    /** 阶段二给出的当前镜头配乐建议。工作台默认取首条非空建议生成全片音轨。 */
    @Column(columnDefinition = "TEXT")
    private String bgmStyle;

    /**
     * 字幕
     */
    @Column(columnDefinition = "TEXT")
    private String subtitle;

    /**
     * 场景持续时间
     */
    private Integer duration;

    /** 上次成功成片的实际时长；duration/startTime/endTime 仍为原分镜计划。 */
    private Double voiceDurationSeconds;
    private Double voiceSpeechEndSeconds;
    private Double renderedDurationSeconds;
    private String timingAdjustment;
    @Column(columnDefinition = "TEXT")
    private String timingWarning;

    /**
     * 生成的图片路径
     */
    @Column(columnDefinition = "TEXT")
    private String imagePath;

    /** 未裁切的图片来源，避免重试时反复裁切生成图。仅由后端素材流程设置。 */
    @Column(columnDefinition = "TEXT")
    private String imageSourcePath;
    private String sourceAssetKey;
    private String imageOrigin;

    private String videoFingerprint;

    /** 用户选定的画面应在修改文案及转换为项目图片后继续保留。 */
    private Boolean imageUserSelected = false;

    /**
     * MiniMax 图生视频生成的分镜视频路径（最终合成时仅使用视频轨）
     */
    @Column(columnDefinition = "TEXT")
    private String videoPath;

    /**
     * 生成的配音路径
     */
    @Column(columnDefinition = "TEXT")
    private String voicePath;

    /**
     * 生成的背景音乐路径
     */
    @Column(columnDefinition = "TEXT")
    private String musicPath;


    /**
     * 所属项目
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id")
    @JsonBackReference
    private Project project;


    // =========================
    // Getter / Setter
    // =========================

    public Long getId() {
        return id;
    }

    public String getShotType() { return shotType; }
    public void setShotType(String value) { shotType = value; }
    public String getGenerationPrompt() { return generationPrompt; }
    public void setGenerationPrompt(String value) { generationPrompt = value; }
    public String getStartTime() { return startTime; }
    public void setStartTime(String value) { startTime = value; }
    public String getEndTime() { return endTime; }
    public void setEndTime(String value) { endTime = value; }
    public String getCandidateImagesJson() { return candidateImagesJson; }
    public void setCandidateImagesJson(String value) { candidateImagesJson = value; }

    public void setId(Long id) {
        this.id = id;
    }


    public Integer getSceneNo() {
        return sceneNo;
    }

    public void setSceneNo(Integer sceneNo) {
        this.sceneNo = sceneNo;
    }

    public String getSceneType() {
        return sceneType;
    }

    public void setSceneType(String sceneType) {
        this.sceneType = sceneType;
    }

    public String getTransition() {
        return transition;
    }

    public void setTransition(String transition) {
        this.transition = transition;
    }


    public String getVisualPrompt() {
        return visualPrompt;
    }

    public String getCameraMovement() { return cameraMovement; }
    public void setCameraMovement(String value) { cameraMovement = value; }
    public String getImageSourcePath() { return imageSourcePath; }
    public void setImageSourcePath(String value) { imageSourcePath = value; }
    public String getSourceAssetKey() { return sourceAssetKey; }
    public void setSourceAssetKey(String value) { sourceAssetKey = value; }
    public String getImageOrigin() { return imageOrigin; }
    public void setImageOrigin(String value) { imageOrigin = value; }
    public String getVideoFingerprint() { return videoFingerprint; }
    public void setVideoFingerprint(String value) { videoFingerprint = value; }

    public void setVisualPrompt(String visualPrompt) {
        this.visualPrompt = visualPrompt;
    }

    public String getCopywriting() {
        return copywriting;
    }

    public void setCopywriting(String copywriting) {
        this.copywriting = copywriting;
    }


    public String getNarration() {
        return narration;
    }

    public void setNarration(String narration) {
        this.narration = narration;
    }


    public String getEmotion() {
        return emotion;
    }

    public void setEmotion(String emotion) {
        this.emotion = emotion;
    }

    public String getBgmStyle() {
        return bgmStyle;
    }

    public void setBgmStyle(String bgmStyle) {
        this.bgmStyle = bgmStyle;
    }


    public String getSubtitle() {
        return subtitle;
    }

    public void setSubtitle(String subtitle) {
        this.subtitle = subtitle;
    }


    public Integer getDuration() {
        return duration;
    }

    public void setDuration(Integer duration) {
        this.duration = duration;
    }

    public Double getVoiceDurationSeconds() { return voiceDurationSeconds; }
    public void setVoiceDurationSeconds(Double value) { voiceDurationSeconds = value; }
    public Double getVoiceSpeechEndSeconds() { return voiceSpeechEndSeconds; }
    public void setVoiceSpeechEndSeconds(Double value) { voiceSpeechEndSeconds = value; }
    public Double getRenderedDurationSeconds() { return renderedDurationSeconds; }
    public void setRenderedDurationSeconds(Double value) { renderedDurationSeconds = value; }
    public String getTimingAdjustment() { return timingAdjustment; }
    public void setTimingAdjustment(String value) { timingAdjustment = value; }
    public String getTimingWarning() { return timingWarning; }
    public void setTimingWarning(String value) { timingWarning = value; }


    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public boolean isImageUserSelected() {
        return Boolean.TRUE.equals(imageUserSelected);
    }

    public void setImageUserSelected(boolean imageUserSelected) {
        this.imageUserSelected = imageUserSelected;
    }

    public String getVideoPath() {
        return videoPath;
    }

    public void setVideoPath(String videoPath) {
        this.videoPath = videoPath;
    }


    public String getVoicePath() {
        return voicePath;
    }

    public void setVoicePath(String voicePath) {
        this.voicePath = voicePath;
    }


    public String getMusicPath() {
        return musicPath;
    }

    public void setMusicPath(String musicPath) {
        this.musicPath = musicPath;
    }


    public Project getProject() {
        return project;
    }

    public void setProject(Project project) {
        this.project = project;
    }
}
