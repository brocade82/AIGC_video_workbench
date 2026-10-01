package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WenlvAIProvider;
import com.example.travelvideo.dto.GenerateResponseDto;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class AssetGenerationService {

    private final WenlvAIProvider wenlvAIProvider;
    private final ProjectRepository projectRepository;
    private final JobRepository jobRepository;
    private final StoryboardRepository storyboardRepository;

    public AssetGenerationService(
            WenlvAIProvider wenlvAIProvider,
            ProjectRepository projectRepository,
            JobRepository jobRepository,
            StoryboardRepository storyboardRepository
    ) {
        this.wenlvAIProvider = wenlvAIProvider;
        this.projectRepository = projectRepository;
        this.jobRepository = jobRepository;
        this.storyboardRepository = storyboardRepository;
    }

    /**
     * 生成项目素材
     *
     * @param projectId 项目 ID
     * @param jobId     任务 ID
     */
    @Transactional
    public void generateAssets(Long projectId, Long jobId) {

        Job job = null;

        try {

            // =========================
            // 1. 检查项目
            // =========================

            Project project = projectRepository
                    .findById(projectId)
                    .orElseThrow(() ->
                            new RuntimeException(
                                    "项目不存在，projectId=" + projectId
                            )
                    );

            // =========================
            // 2. 查询任务
            // =========================

            if (jobId != null) {

                job = jobRepository
                        .findById(jobId)
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "任务不存在，jobId=" + jobId
                                )
                        );

                job.setStatus("RUNNING");
                job.setProgress(10);
                job.setMessage("开始生成旅游视频素材");

                jobRepository.save(job);
            }

            // =========================
            // 3. 获取项目基本信息
            // =========================

            String destination = getProjectDestination(project);
            String theme = WorkbenchThemePolicy.requireGeneratable(getProjectTheme(project));

            // 暂时默认 60 秒
            int duration = 60;

            // =========================
            // 4. 更新任务进度
            // =========================

            updateJob(
                    job,
                    20,
                    "正在调用项目A API生成旅游视频文案和分镜"
            );

            // =========================
            // 5. 调用项目A API生成完整文案分镜
            // =========================

            log.info("调用项目A API生成文案分镜，目的地：{}，主题：{}", destination, theme);

            GenerateResponseDto response = wenlvAIProvider.generateFullStoryboard(
                    destination,          // city
                    "",                  // scenicSpot（暂无）
                    theme,               // theme
                    "年轻人",             // targetAudience（默认）
                    "唯美抒情",          // videoStyle（默认）
                    "60s",               // duration（默认60秒）
                    ""                   // customMaterials
            );

            updateJob(
                    job,
                    50,
                    "文案分镜生成完成，正在保存到数据库"
            );

            // =========================
            // 6. 更新项目信息
            // =========================

            // 更新项目标题和描述
            project.setTitle(response.getTitle());
            project.setDescription(response.getCopywriting());
            project.setUpdatedAt(LocalDateTime.now());
            projectRepository.save(project);

            // =========================
            // 7. 保存分镜到数据库
            // =========================

            // 删除已存在的分镜（如果有）
            List<Storyboard> existingStoryboards = storyboardRepository.findByProjectIdOrderBySceneNo(projectId);
            if (!existingStoryboards.isEmpty()) {
                storyboardRepository.deleteAll(existingStoryboards);
                storyboardRepository.flush();
            }

            List<Storyboard> storyboards = new ArrayList<>();
            List<GenerateResponseDto.StoryboardShotDto> shotDtos = response.getStoryboard();
            List<String> copywritingSegments = splitCopywriting(response.getCopywriting());
            int shotIndex = 0;

            for (GenerateResponseDto.StoryboardShotDto shotDto : shotDtos) {
                Storyboard storyboard = new Storyboard();
                storyboard.setProject(project);
                storyboard.setSceneNo(shotDto.getShotId());
                storyboard.setVisualPrompt(shotDto.getVisualDescription());
                storyboard.setCopywriting(shotIndex < copywritingSegments.size()
                        ? copywritingSegments.get(shotIndex) : shotDto.getNarration());
                storyboard.setNarration(shotDto.getNarration());
                storyboard.setEmotion(shotDto.getBgmStyle()); // 使用配乐风格作为情绪
                storyboard.setSubtitle(subtitleFor(shotDto));
                storyboard.setDuration(parseDurationToSeconds(shotDto.getDuration())); // 转换"3s"为秒数
                // imagePath, voicePath, musicPath 将在后续生成步骤中填充
                storyboards.add(storyboard);
                shotIndex++;
            }

            storyboardRepository.saveAll(storyboards);

            updateJob(
                    job,
                    80,
                    "分镜保存完成，共生成" + storyboards.size() + "个分镜"
            );

            // =========================
            // 8. 保存RAG参考素材信息到Job的resultPath
            // =========================

            StringBuilder resultBuilder = new StringBuilder();
            resultBuilder.append("文案分镜生成完成\n");
            resultBuilder.append("标题：").append(response.getTitle()).append("\n");
            resultBuilder.append("城市：").append(response.getCity()).append("\n");
            resultBuilder.append("主题：").append(response.getStyle()).append("\n");
            resultBuilder.append("分镜数量：").append(storyboards.size()).append("\n");
            resultBuilder.append("RAG参考素材数量：").append(response.getRagSources() != null ? response.getRagSources().size() : 0).append("\n");

            // =========================
            // 9. 完成任务
            // =========================

            if (job != null) {

                job.setStatus("COMPLETED");
                job.setProgress(100);
                job.setMessage("旅游视频文案分镜生成完成");
                job.setResultPath(resultBuilder.toString());

                jobRepository.save(job);
            }

            log.info("项目 {} 的文案分镜生成完成，生成 {} 个分镜", projectId, storyboards.size());

        } catch (Exception e) {

            // =========================
            // 10. 任务失败处理
            // =========================

            log.error("项目 {} 素材生成失败", projectId, e);

            if (job != null) {

                job.setStatus("FAILED");
                job.setMessage("素材生成失败：" + e.getMessage());
                job.setErrorMessage(e.getMessage());

                jobRepository.save(job);
            }

            throw new RuntimeException(
                    "旅游视频素材生成失败：" + e.getMessage(),
                    e
            );
        }
    }

    /**
     * 按阶段二约定的 /shot/ 分隔符拆分完整宣传文案。
     */
    private List<String> splitCopywriting(String copywriting) {
        List<String> segments = new ArrayList<>();
        if (copywriting == null || copywriting.isBlank()) {
            return segments;
        }
        for (String segment : copywriting.split("(?i)\\s*/shot/\\s*")) {
            String value = segment.trim();
            if (!value.isBlank()) {
                segments.add(value);
            }
        }
        return segments;
    }

    /**
     * 解析时长字符串为秒数，如 "3s" -> 3
     */
    private Integer parseDurationToSeconds(String durationStr) {
        if (durationStr == null || durationStr.isEmpty()) {
            return 3; // 默认3秒
        }

        try {
            // 移除"s"后缀
            String numericPart = durationStr.replaceAll("[^0-9]", "").trim();
            if (numericPart.isEmpty()) {
                return 3;
            }
            return Integer.parseInt(numericPart);
        } catch (NumberFormatException e) {
            return 3;
        }
    }

    private String subtitleFor(GenerateResponseDto.StoryboardShotDto shotDto) {
        String chinese = shotDto.getSubtitleZh();
        String english = shotDto.getSubtitleEn();
        if (chinese != null && !chinese.isBlank() && english != null && !english.isBlank()) {
            return chinese.trim() + "||" + english.trim();
        }
        if (shotDto.getSubtitle() != null && !shotDto.getSubtitle().isBlank()) {
            return shotDto.getSubtitle();
        }
        return shotDto.getNarration();
    }

    /**
     * 获取项目目的地
     */
    private String getProjectDestination(Project project) {
        /*
         * 这里根据你的 Project 实体实际字段获取。
         *
         * 如果你的 Project 有 destination 字段，
         * 直接使用 project.getDestination()。
         */
        try {
            return project.getDestination();
        } catch (Exception e) {
            return "杭州"; // 默认杭州
        }
    }

    /**
     * 获取项目主题
     */
    private String getProjectTheme(Project project) {
        /*
         * 如果你的 Project 有 theme 字段，
         * 直接使用 project.getTheme()。
         */
        try {
            return project.getTheme();
        } catch (Exception e) {
            return "自然风光"; // 默认主题
        }
    }

    /**
     * 更新任务进度
     */
    private void updateJob(Job job, int progress, String message) {
        if (job == null) {
            return;
        }

        job.setProgress(progress);
        job.setMessage(message);
        jobRepository.save(job);
    }
}
