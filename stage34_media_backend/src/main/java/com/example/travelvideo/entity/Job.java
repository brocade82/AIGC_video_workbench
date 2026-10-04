package com.example.travelvideo.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "jobs")
public class Job {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 项目ID
     */
    private Long projectId;

    /**
     * 任务类型
     */
    private String jobType;

    /** 单镜头媒体任务的目标分镜；整项目任务为空。 */
    private Long storyboardId;

    /**
     * 任务状态
     * PENDING / RUNNING / COMPLETED / FAILED
     */
    private String status;

    /**
     * 任务进度 0-100
     */
    private Integer progress;

    /** 当前处理的分镜在项目中的顺序，从 1 开始；项目级阶段为空。 */
    private Integer currentScene;
    private Integer totalScenes;
    /** IMAGE / VOICE / VIDEO / SCENE_READY / MUSIC / VALIDATE / RENDER / COMPOSE / COMPLETE */
    private String scenePhase;

    /**
     * 当前任务提示信息
     */
    @Column(columnDefinition = "TEXT")
    private String message;

    /**
     * 错误信息
     */
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    /**
     * 最终生成文件路径
     */
    @Column(columnDefinition = "TEXT")
    private String resultPath;


    // =========================
    // Getter / Setter
    // =========================

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }


    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }


    public String getJobType() {
        return jobType;
    }

    public void setJobType(String jobType) {
        this.jobType = jobType;
    }

    public Long getStoryboardId() { return storyboardId; }
    public void setStoryboardId(Long storyboardId) { this.storyboardId = storyboardId; }


    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }


    public Integer getProgress() {
        return progress;
    }

    public void setProgress(Integer progress) {
        this.progress = progress;
    }

    public Integer getCurrentScene() { return currentScene; }
    public void setCurrentScene(Integer currentScene) { this.currentScene = currentScene; }
    public Integer getTotalScenes() { return totalScenes; }
    public void setTotalScenes(Integer totalScenes) { this.totalScenes = totalScenes; }
    public String getScenePhase() { return scenePhase; }
    public void setScenePhase(String scenePhase) { this.scenePhase = scenePhase; }


    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }


    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }


    public String getResultPath() {
        return resultPath;
    }

    public void setResultPath(String resultPath) {
        this.resultPath = resultPath;
    }
}
