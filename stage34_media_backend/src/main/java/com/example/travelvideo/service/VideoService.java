package com.example.travelvideo.service;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.JobRepository;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


/**
 * 视频合成服务
 * 调用 FFmpeg 将 API 生成的视频片段（旧项目可回退到图片）、配音、背景音乐合成为最终 MP4 视频。
 * 执行前会验证所有输入素材的有效性。
 */
@Service
@Slf4j
public class VideoService {

    /** 旁白短于镜头时保持原速，不能为了填满画面而放慢配音。 */
    private static final double MAX_VOICE_TEMPO = 1.35;

    @Value("${workbench.audio.preserve-source-when-no-music:true}")
    private boolean preserveSourceWhenNoMusic = true;

    private final StoryboardRepository storyboardRepository;
    private final JobRepository jobRepository;
    private final ProjectRepository projectRepository;
    private final FfmpegLocatorService ffmpegLocatorService;
    private final FfmpegMediaProbeService mediaProbeService;
    private final VideoTransitionPlanner transitionPlanner;
    private final VideoMotionTailPlanner motionTailPlanner;
    private final SubtitleTimelineService subtitleTimelineService;
    private final SafeMediaOutputService safeMediaOutputService;
    private final FfmpegProcessRunner ffmpegProcessRunner;
    private final CopyrightWatermarkService watermarkService;

    public VideoService(
            StoryboardRepository storyboardRepository,
            JobRepository jobRepository,
            ProjectRepository projectRepository,
            FfmpegLocatorService ffmpegLocatorService,
            FfmpegMediaProbeService mediaProbeService,
            VideoTransitionPlanner transitionPlanner,
            VideoMotionTailPlanner motionTailPlanner,
            SubtitleTimelineService subtitleTimelineService,
            SafeMediaOutputService safeMediaOutputService,
            FfmpegProcessRunner ffmpegProcessRunner,
            CopyrightWatermarkService watermarkService
    ) {
        this.storyboardRepository = storyboardRepository;
        this.jobRepository = jobRepository;
        this.projectRepository = projectRepository;
        this.ffmpegLocatorService = ffmpegLocatorService;
        this.mediaProbeService = mediaProbeService;
        this.transitionPlanner = transitionPlanner;
        this.motionTailPlanner = motionTailPlanner;
        this.subtitleTimelineService = subtitleTimelineService;
        this.safeMediaOutputService = safeMediaOutputService;
        this.ffmpegProcessRunner = ffmpegProcessRunner;
        this.watermarkService = watermarkService;
    }

    @Async
    public void render(Long projectId, Long jobId) {
        Job job = jobRepository.findById(jobId).orElseThrow();
        boolean fullMediaJob = "WORKBENCH_MEDIA".equals(job.getJobType());
        int renderStart = fullMediaJob ? 85 : 5;
        int renderEnd = fullMediaJob ? 95 : 90;
        Path stagingOutput = null;

        try {
            job.setStatus("RUNNING");
            job.setProgress(renderStart);
            job.setCurrentScene(null);
            job.setScenePhase("VALIDATE");
            job.setMessage("开始视频合成");
            jobRepository.save(job);

            // 检查 FFmpeg 是否可用
            String ffmpeg = ffmpegLocatorService.findFfmpeg();
            if (ffmpeg == null) {
                throw new RuntimeException("FFmpeg 未安装或不在系统 PATH 中。请安装 FFmpeg 后重试。");
            }

            // 获取所有分镜
            List<Storyboard> scenes = storyboardRepository
                    .findByProjectIdOrderBySceneNo(projectId);

            if (scenes.isEmpty()) {
                throw new RuntimeException("项目 " + projectId + " 没有分镜数据，无法合成视频");
            }
            job.setTotalScenes(scenes.size());

            Project project = projectRepository.findById(projectId)
                    .orElseThrow(() -> new RuntimeException("项目不存在: " + projectId));

            VideoOutputSettings output = VideoOutputSettings.from(project);
            for (int i = 1; i < scenes.size(); i++) {
                String previous = scenes.get(i - 1).getNarration();
                String current = scenes.get(i).getNarration();
                if (previous != null && !previous.isBlank() && previous.trim().equals(current == null ? "" : current.trim())) {
                    log.warn("项目 {} 连续分镜 {}、{} 的旁白相同，请检查文案",
                            projectId, scenes.get(i - 1).getSceneNo(), scenes.get(i).getSceneNo());
                }
            }

            // 项目级音轨只验证一次；旧项目继续使用各分镜已有的音乐路径。
            boolean legacyMusic = project.getMusicProvider() == null || project.getMusicProvider().isBlank();
            if (!legacyMusic && !WorkbenchMediaOptionsService.NO_MUSIC.equals(project.getMusicProvider())) {
                validateMusicFile(project.getMusicPath(), "项目");
            }
            // 验证所有输入素材
            for (int i = 0; i < scenes.size(); i++) {
                Storyboard scene = scenes.get(i);
                JobProgress.scene(job, i + 1, scenes.size(), "VALIDATE");
                job.setMessage("正在检查分镜素材");
                jobRepository.save(job);
                validateSceneAssets(scene, legacyMusic);
            }

            // 先允许 FFmpeg 在自然范围内加速配音；仍放不下时再延长镜头，
            // 保证台词不被截断，也避免过快、机械化的语速。
            List<Integer> renderDurations = new ArrayList<>();
            List<Double> voiceDurations = new ArrayList<>();
            List<Double> sourceVideoDurations = new ArrayList<>();
            List<Boolean> sourceVideoHasAudio = new ArrayList<>();
            boolean preserveSourceAudio = preserveSourceWhenNoMusic
                    && selectTimelineMusic(project, scenes) == null;
            int extendedSceneCount = 0;
            for (int i = 0; i < scenes.size(); i++) {
                Storyboard scene = scenes.get(i);
                JobProgress.scene(job, i + 1, scenes.size(), "VALIDATE");
                job.setMessage("正在检查视频与配音时长");
                jobRepository.save(job);
                String sourceVideoPath = scene.getVideoPath();
                if (sourceVideoPath != null && !sourceVideoPath.isBlank()) {
                    FfmpegMediaProbeService.MediaInfo videoInfo = mediaProbeService.probe(
                            ffmpeg, Path.of(sourceVideoPath));
                    if (!videoInfo.hasVideo()) {
                        throw new IOException("场景 " + scene.getSceneNo() + " API 文件不包含视频流");
                    }
                    sourceVideoDurations.add(videoInfo.durationSeconds());
                    sourceVideoHasAudio.add(videoInfo.hasAudio());
                } else {
                    sourceVideoDurations.add(0.0);
                    sourceVideoHasAudio.add(false);
                }
                FfmpegMediaProbeService.MediaInfo voiceInfo = mediaProbeService.probe(
                        ffmpeg, Path.of(scene.getVoicePath()));
                if (!voiceInfo.hasAudio()) {
                    throw new IOException("场景 " + scene.getSceneNo() + " 配音文件不包含音频流");
                }
                voiceDurations.add(voiceInfo.durationSeconds());
                int requestedDuration = scene.getDuration() == null || scene.getDuration() <= 0
                        ? 4 : scene.getDuration();
                int minimumDurationForNaturalVoice = (int) Math.ceil(
                        voiceInfo.durationSeconds() / MAX_VOICE_TEMPO);
                int renderDuration = Math.max(requestedDuration, minimumDurationForNaturalVoice);
                renderDurations.add(renderDuration);
                if (renderDuration != requestedDuration) {
                    extendedSceneCount++;
                    double roundedVoiceDuration = Math.round(voiceInfo.durationSeconds() * 100.0) / 100.0;
                    log.warn("场景 {} 配音 {}s 即使按最高 {} 倍语速仍超过目标 {}s，镜头延长为 {}s",
                            scene.getSceneNo(), roundedVoiceDuration, MAX_VOICE_TEMPO,
                            requestedDuration, renderDuration);
                    scene.setDuration(renderDuration);
                }
            }
            if (extendedSceneCount > 0) {
                job.setMessage("检测到配音超时，已自动延长 " + extendedSceneCount + " 个镜头");
                jobRepository.save(job);
            }

            String outputDir = "data/outputs/project_" + projectId;
            File dir = new File(outputDir);
            if (!dir.exists()) {
                boolean created = dir.mkdirs();
                if (!created) {
                    throw new IOException("无法创建输出目录: " + outputDir);
                }
            }

            List<String> clips = new ArrayList<>();

            for (int i = 0; i < scenes.size(); i++) {
                Storyboard scene = scenes.get(i);
                String clip = outputDir + "/scene_" + scene.getSceneNo() + ".mp4";

                JobProgress.scene(job, i + 1, scenes.size(), "RENDER");
                job.setProgress(renderStart + (int) ((renderEnd - renderStart) * (double) i / scenes.size()));
                job.setMessage("正在处理分镜视频、配音与字幕");
                jobRepository.save(job);

                createSceneVideo(
                        scene,
                        clip,
                        ffmpeg,
                        renderDurations.get(i),
                        voiceDurations.get(i),
                        sourceVideoDurations.get(i),
                        preserveSourceAudio && sourceVideoHasAudio.get(i)
                                && sourceVideoDurations.get(i) > 0.04, output);
                clips.add(clip);

                int progress = renderStart + (int) ((renderEnd - renderStart) * (double) (i + 1) / scenes.size());
                job.setProgress(progress);
                job.setMessage("第 " + scene.getSceneNo() + " 幕视频生成完成");
                jobRepository.save(job);

                log.info("场景 {} 视频片段生成完成: {}", scene.getSceneNo(), clip);
            }

            String finalPath = outputDir + "/final.mp4";
            stagingOutput = safeMediaOutputService.stagingPath(Path.of(finalPath), jobId);
            safeMediaOutputService.discardStaging(stagingOutput);
            JobProgress.scene(job, null, scenes.size(), "COMPOSE");
            job.setProgress(fullMediaJob ? 96 : 92);
            job.setMessage("镜头转场与音频衔接处理中");
            jobRepository.save(job);
            double expectedFinalDuration = composeTimeline(
                    project, scenes, clips, renderDurations, stagingOutput.toString(), ffmpeg);

            // 临时成片全部验证通过后才替换正式文件，失败时保留上一版 final.mp4。
            job.setScenePhase("VALIDATE");
            job.setProgress(98);
            job.setMessage("正在验证最终成片");
            jobRepository.save(job);
            validateOutputVideo(stagingOutput.toString(), ffmpeg, expectedFinalDuration, output);
            safeMediaOutputService.promote(stagingOutput, Path.of(finalPath));
            stagingOutput = null;
            if (extendedSceneCount > 0) {
                storyboardRepository.saveAll(scenes);
            }

            List<String> watermarkLines = new ArrayList<>();
            for (Storyboard scene : scenes) {
                String payload = watermarkService.buildPayload(projectId, scene.getSceneNo(),
                        project.getCity() == null ? project.getDestination() : project.getCity(),
                        project.getScenicSpot());
                watermarkLines.add("scene_" + scene.getSceneNo() + "=" + payload
                        + "|" + watermarkService.digest(payload));
            }
            java.nio.file.Files.writeString(Path.of(outputDir, "watermark.txt"),
                    String.join("\n", watermarkLines));

            project.setResultVideoPath(finalPath);
            project.setResultVideoReady(true);
            project.setRenderOutdated(false);
            project.setStatus("COMPLETED");
            projectRepository.save(project);

            job.setProgress(100);
            JobProgress.scene(job, null, scenes.size(), "COMPLETE");
            job.setStatus("COMPLETED");
            job.setMessage("一键成片完成");
            job.setResultPath(finalPath);
            jobRepository.save(job);

            log.info("视频合成完成: {}", finalPath);

        } catch (Exception e) {
            log.error("视频合成失败，项目 {}，任务 {}", projectId, jobId, e);

            if (stagingOutput != null) {
                try {
                    safeMediaOutputService.discardStaging(stagingOutput);
                } catch (IOException cleanupError) {
                    log.warn("清理临时成片失败: {}", stagingOutput, cleanupError);
                }
            }

            job.setStatus("FAILED");
            job.setMessage("视频合成失败: " + e.getMessage());
            job.setErrorMessage(e.getMessage());
            jobRepository.save(job);
        }
    }

    /**
     * 验证单个分镜的所有素材文件
     */
    private void validateSceneAssets(Storyboard scene, boolean legacyMusic) throws IOException {
        // 验证图片
        String imagePath = scene.getImagePath();
        if (imagePath == null || imagePath.trim().isEmpty()) {
            throw new IOException("场景 " + scene.getSceneNo() + " 缺少图片路径");
        }
        Path image = Path.of(imagePath);
        if (!Files.exists(image)) {
            throw new IOException("场景 " + scene.getSceneNo() + " 图片文件不存在: " + imagePath);
        }
        if (Files.size(image) == 0) {
            throw new IOException("场景 " + scene.getSceneNo() + " 图片文件为空: " + imagePath);
        }
        if (Files.size(image) < 1024) {
            throw new IOException("场景 " + scene.getSceneNo() + " 图片文件过小，可能损坏: " + imagePath);
        }

        // 新 API 链路会保存每个分镜的无声视频；旧项目允许没有该字段并回退到图片。
        String videoPath = scene.getVideoPath();
        if (videoPath != null && !videoPath.trim().isEmpty()) {
            Path apiVideo = Path.of(videoPath);
            if (!Files.isRegularFile(apiVideo)) {
                throw new IOException("场景 " + scene.getSceneNo() + " API 视频不存在: " + videoPath);
            }
            if (Files.size(apiVideo) < 10240) {
                throw new IOException("场景 " + scene.getSceneNo() + " API 视频过小，可能损坏: " + videoPath);
            }
        }

        // 验证配音
        String voicePath = scene.getVoicePath();
        if (voicePath == null || voicePath.trim().isEmpty()) {
            throw new IOException("场景 " + scene.getSceneNo() + " 缺少配音路径");
        }
        Path voice = Path.of(voicePath);
        if (!Files.exists(voice)) {
            throw new IOException("场景 " + scene.getSceneNo() + " 配音文件不存在: " + voicePath);
        }
        if (Files.size(voice) == 0) {
            throw new IOException("场景 " + scene.getSceneNo() + " 配音文件为空: " + voicePath);
        }
        if (Files.size(voice) < 1024) {
            throw new IOException("场景 " + scene.getSceneNo() + " 配音文件过小，可能损坏: " + voicePath);
        }

        if (legacyMusic && scene.getMusicPath() != null && !scene.getMusicPath().isBlank()) {
            validateMusicFile(scene.getMusicPath(), "场景 " + scene.getSceneNo());
        }
    }

    private void validateMusicFile(String musicPath, String owner) throws IOException {
        if (musicPath == null || musicPath.isBlank() || !Files.isRegularFile(Path.of(musicPath))) {
            throw new IOException(owner + " 背景音乐文件不存在: " + musicPath);
        }
        if (Files.size(Path.of(musicPath)) < 1024) {
            throw new IOException(owner + " 背景音乐文件过小: " + musicPath);
        }
    }

    /**
     * 验证最终输出的视频文件
     */
    private void validateOutputVideo(String outputPath, String ffmpeg, double expectedDurationSeconds, VideoOutputSettings settings) throws IOException {
        Path output = Path.of(outputPath);
        if (!Files.exists(output)) {
            throw new IOException("视频生成失败，输出文件不存在: " + outputPath);
        }
        long fileSize = Files.size(output);
        if (fileSize == 0) {
            throw new IOException("视频生成失败，输出文件为空: " + outputPath);
        }
        if (fileSize < 10240) {
            throw new IOException("视频生成失败，输出文件过小: " + outputPath + " (" + fileSize + " bytes)");
        }
        FfmpegMediaProbeService.MediaInfo mediaInfo = mediaProbeService.probe(ffmpeg, output);
        if (!mediaInfo.hasVideo() || !mediaInfo.hasAudio()) {
            throw new IOException("视频生成失败，最终文件缺少视频流或音频流: " + outputPath);
        }
        requireDimensions(mediaInfo, settings);
        double durationDelta = Math.abs(mediaInfo.durationSeconds() - expectedDurationSeconds);
        if (durationDelta > 0.5) {
            throw new IOException("视频生成失败，最终时长与时间线不一致: expected="
                    + expectedDurationSeconds + "s, actual=" + mediaInfo.durationSeconds() + "s");
        }
        if (!mediaProbeService.hasVideoFrameAt(
                ffmpeg, output, Math.max(0, expectedDurationSeconds - 0.25))) {
            throw new IOException("视频生成失败，视频轨在时间线结束前提前终止: " + outputPath);
        }
        log.info("视频文件验证通过: {} ({} bytes)", outputPath, fileSize);
    }

    /**
     * 生成单个场景视频片段。
     * 优先使用 API 图生视频结果，旧项目没有 videoPath 时使用静态图片。
     */
    private void requireDimensions(FfmpegMediaProbeService.MediaInfo info, VideoOutputSettings output) throws IOException {
        if (info.width() != output.width() || info.height() != output.height())
            throw new IOException("视频尺寸不符合项目配置：expected=" + output.canvasSize()
                    + ", actual=" + info.width() + "x" + info.height());
    }

    void createSceneVideo(
            Storyboard scene,
            String outputPath,
            String ffmpeg,
            int renderDuration,
            double voiceDuration,
            double sourceVideoDuration,
            boolean preserveSourceAudio
    ) throws Exception {
        createSceneVideo(scene, outputPath, ffmpeg, renderDuration, voiceDuration, sourceVideoDuration,
                preserveSourceAudio, VideoOutputSettings.from(scene.getProject()));
    }

    void createSceneVideo(Storyboard scene, String outputPath, String ffmpeg, int renderDuration,
                          double voiceDuration, double sourceVideoDuration, boolean preserveSourceAudio,
                          VideoOutputSettings output) throws Exception {
        String image = scene.getImagePath();
        String apiVideo = scene.getVideoPath();
        String voice = scene.getVoicePath();
        boolean useApiVideo = apiVideo != null && !apiVideo.isBlank();
        double voiceTempo = voiceTempoFor(voiceDuration, renderDuration);
        double spokenDuration = Math.min(renderDuration, voiceDuration / voiceTempo);

        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.add("-loglevel");
        command.add("error");
        command.add("-y");

        // 输入：优先使用 API 视频；旧分镜仍可循环静态图片。
        if (useApiVideo) {
            command.add("-i");
            command.add(apiVideo);
        } else {
            command.add("-loop");
            command.add("1");
            command.add("-i");
            command.add(image);
        }

        // 输入：配音
        command.add("-i");
        command.add(voice);

        // 独立背景音乐仍在最终时间线上铺设；没有独立音乐时保留源视频声音。
        List<String> filterComplex = new ArrayList<>();
        String tempoFilter = Math.abs(voiceTempo - 1.0) > 0.001
                ? "atempo=" + formatSeconds(voiceTempo) + ","
                : "";
        filterComplex.add(
                "[1:a]aresample=48000:async=1:first_pts=0,"
                        + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                        + tempoFilter
                        + "loudnorm=I=-18.0:TP=-2.0:LRA=7,aresample=48000,"
                        + "apad,atrim=0:" + renderDuration
                        + ",asetpts=PTS-STARTPTS[" + (preserveSourceAudio ? "voice" : "a") + "]"
        );
        if (preserveSourceAudio) {
            double audioEnd = Math.min(sourceVideoDuration, renderDuration);
            String sourceAudioFilter = "[0:a]aresample=48000:async=1:first_pts=0,"
                    + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                    + "volume=0.18,atrim=0:" + formatSeconds(audioEnd)
                    + ",asetpts=PTS-STARTPTS";
            if (sourceVideoDuration + 0.04 < renderDuration) {
                double fadeDuration = Math.min(0.35, audioEnd / 4.0);
                sourceAudioFilter += ",afade=t=out:st=" + formatSeconds(audioEnd - fadeDuration)
                        + ":d=" + formatSeconds(fadeDuration);
            }
            sourceAudioFilter += ",apad,atrim=0:" + renderDuration + "[sourceAudio]";
            filterComplex.add(sourceAudioFilter);
            filterComplex.add("[voice]asplit=2[voiceMix][voiceKey]");
            filterComplex.add("[sourceAudio][voiceKey]sidechaincompress="
                    + "threshold=0.020:ratio=8:attack=20:release=350[duckedSource]");
            filterComplex.add("[voiceMix][duckedSource]amix=inputs=2:duration=first:normalize=0,"
                    + "alimiter=limit=0.90:level=false[a]");
            if (sourceVideoDuration + 0.04 < renderDuration) {
                log.warn("场景 {} 原视频声音仅覆盖约 {}s，短于 {}s 镜头，尾部将淡出",
                        scene.getSceneNo(), formatSeconds(sourceVideoDuration), renderDuration);
            }
        }

        // 视频滤镜：缩放 + 按真实配音时长生成的 ASS 分段字幕。
        String subtitleText = scene.getSubtitle();
        if (subtitleText == null || subtitleText.isBlank()) {
            subtitleText = scene.getNarration();
        }
        Path subtitlePath = subtitleTimelineService.writeAss(
                Path.of(outputPath).resolveSibling("scene_" + scene.getSceneNo() + ".ass"),
                subtitleText,
                spokenDuration, output);
        if (Math.abs(voiceTempo - 1.0) > 0.001) {
            log.info("场景 {} 配音从 {}s 以 {} 倍语速校准为约 {}s，贴合 {}s 镜头",
                    scene.getSceneNo(), formatSeconds(voiceDuration), formatSeconds(voiceTempo),
                    formatSeconds(spokenDuration), renderDuration);
        }
        StringBuilder videoFilter = new StringBuilder();
        VideoMotionTailPlanner.MotionTailPlan motionTail = useApiVideo
                ? motionTailPlanner.plan(sourceVideoDuration, renderDuration).orElse(null)
                : null;
        if (motionTail != null) {
            String sourceDuration = formatSeconds(sourceVideoDuration);
            String tailDuration = formatSeconds(motionTail.tailDuration());
            videoFilter.append("[0:v]").append(output.scaleFilter())
                    .append(",fps=25,format=yuv420p,split=2[mainSrc][tailSrc];")
                    .append("[mainSrc]trim=duration=").append(sourceDuration)
                    .append(",settb=1/25,setpts=N,fps=25[main];")
                    .append("[tailSrc]trim=duration=").append(sourceDuration)
                    .append(",reverse,fps=25,select='eq(n,0)',settb=1/25,setpts=0,")
                    .append("loop=loop=-1:size=1:start=0,trim=duration=").append(tailDuration)
                    .append(",setpts=PTS-STARTPTS,")
                    .append("zoompan=z='min(zoom+").append(formatZoomStep(motionTail.zoomStep()))
                    .append(",1.06)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':")
                    .append("d=1:s=").append(output.canvasSize()).append(":fps=25,settb=1/25,setpts=N,fps=25[tailMotion];")
                    .append("[main][tailMotion]xfade=transition=fade:duration=")
                    .append(formatSeconds(motionTail.transitionDuration()))
                    .append(":offset=").append(formatSeconds(motionTail.transitionOffset()))
                    .append(",trim=duration=").append(formatSeconds(renderDuration))
                    .append(",settb=1/25,setpts=N,fps=25[vbase]");
            log.info("场景 {} API 视频 {}s 短于镜头 {}s，使用动态尾帧补齐画面",
                    scene.getSceneNo(), sourceDuration, renderDuration);
        } else {
            videoFilter.append("[0:v]").append(output.scaleFilter())
                    .append(",fps=25,format=yuv420p,")
                    .append("trim=duration=").append(formatSeconds(renderDuration))
                    .append(",settb=1/25,setpts=N,fps=25[vbase]");
        }
        if (subtitlePath != null) {
            videoFilter.append(";[vbase]subtitles=filename='")
                    .append(escapeFilterPath(subtitlePath))
                    .append("'[v]");
        } else {
            videoFilter.append(";[vbase]null[v]");
        }
        filterComplex.add(videoFilter.toString());

        command.add("-filter_complex");
        command.add(String.join(";", filterComplex));
        command.add("-map");
        command.add("[v]");
        command.add("-map");
        command.add("[a]");

        // 时长
        command.add("-t");
        command.add(String.valueOf(renderDuration));

        // 编码
        command.add("-c:v");
        command.add("libx264");
        command.add("-preset");
        command.add("medium");
        command.add("-crf");
        command.add("20");
        command.add("-pix_fmt");
        command.add("yuv420p");
        command.add("-c:a");
        command.add("aac");
        command.add("-ar");
        command.add("48000");
        command.add("-ac");
        command.add("2");
        command.add("-b:a");
        command.add("192k");
        command.add("-movflags");
        command.add("+faststart");

        // 输出文件
        command.add(outputPath);

        log.debug("FFmpeg 命令: {}", String.join(" ", command));
        ffmpegProcessRunner.run(
                command,
                sceneRenderTimeout(renderDuration),
                "场景 " + scene.getSceneNo() + " 视频生成");

        // 验证生成的场景视频
        Path generated = Path.of(outputPath);
        if (!Files.exists(generated) || Files.size(generated) == 0) {
            throw new IOException("场景视频文件生成失败或为空: " + outputPath);
        }
        FfmpegMediaProbeService.MediaInfo generatedInfo = mediaProbeService.probe(ffmpeg, generated);
        if (!generatedInfo.hasVideo() || !generatedInfo.hasAudio()) {
            throw new IOException("场景视频缺少视频流或音频流: " + outputPath);
        }
        requireDimensions(generatedInfo, output);
        if (Math.abs(generatedInfo.durationSeconds() - renderDuration) > 0.5) {
            throw new IOException("场景视频时长异常: expected=" + renderDuration
                    + "s, actual=" + generatedInfo.durationSeconds() + "s");
        }
        if (!mediaProbeService.hasVideoFrameAt(
                ffmpeg, generated, Math.max(0, renderDuration - 0.25))) {
            throw new IOException("场景视频轨提前结束: scene " + scene.getSceneNo());
        }
    }

    /**
     * 将分镜放入统一时间线，用 xfade/acrossfade 完成画面和声音的衔接。
     * 每次转场都会形成时间重叠，因此最终时长为分镜总时长减去转场总时长。
     */
    double composeTimeline(
            Project project,
            List<Storyboard> scenes,
            List<String> clips,
            List<Integer> sceneDurations,
            String outputPath,
            String ffmpeg
    ) throws Exception {
        if (clips.isEmpty() || scenes.size() != clips.size() || clips.size() != sceneDurations.size()) {
            throw new IllegalArgumentException("分镜、片段和时长数量不一致");
        }

        for (String clip : clips) {
            Path clipPath = Path.of(clip);
            if (!Files.isRegularFile(clipPath) || Files.size(clipPath) == 0) {
                throw new IOException("待合成的视频片段不存在或为空: " + clip);
            }
        }

        List<VideoTransitionPlanner.TransitionSpec> transitions = new ArrayList<>();
        for (int i = 1; i < clips.size(); i++) {
            transitions.add(transitionPlanner.plan(
                    scenes.get(i - 1).getTransition(),
                    sceneDurations.get(i - 1),
                    sceneDurations.get(i)));
        }
        double expectedDuration = transitionPlanner.timelineDuration(sceneDurations, transitions);
        String timelineMusic = selectTimelineMusic(project, scenes);

        List<String> command = new ArrayList<>();
        command.add(ffmpeg);
        command.addAll(List.of("-loglevel", "error", "-y"));
        for (String clip : clips) {
            command.add("-i");
            command.add(clip);
        }
        int musicInputIndex = clips.size();
        if (timelineMusic != null) {
            command.add("-stream_loop");
            command.add("-1");
            command.add("-i");
            command.add(timelineMusic);
        }

        List<String> filters = new ArrayList<>();
        for (int i = 0; i < clips.size(); i++) {
            String duration = formatSeconds(sceneDurations.get(i));
            // FFmpeg 7.1 的 xfade 要求输入链末端带有明确恒定帧率；fps 必须放在
            // trim/settb/setpts 之后，否则可能被识别为 1/0 的未知帧率。
            filters.add("[" + i + ":v]trim=duration=" + duration
                    + ",settb=1/25,setpts=N,fps=25,format=yuv420p[v" + i + "]");
            filters.add("[" + i + ":a]aresample=48000:async=1:first_pts=0,"
                    + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                    + "apad,atrim=0:" + duration + ",asetpts=PTS-STARTPTS[a" + i + "]");
        }

        String currentVideo = "v0";
        String currentAudio = "a0";
        double currentDuration = sceneDurations.get(0);
        for (int i = 1; i < clips.size(); i++) {
            VideoTransitionPlanner.TransitionSpec transition = transitions.get(i - 1);
            double offset = currentDuration - transition.durationSeconds();
            String nextVideo = "vx" + i;
            String nextAudio = "ax" + i;
            filters.add("[" + currentVideo + "][v" + i + "]xfade=transition="
                    + transition.ffmpegType() + ":duration=" + formatSeconds(transition.durationSeconds())
                    + ":offset=" + formatSeconds(offset) + "[" + nextVideo + "]");
            filters.add("[" + currentAudio + "][a" + i + "]acrossfade=d="
                    + formatSeconds(transition.durationSeconds()) + ":c1=tri:c2=tri[" + nextAudio + "]");
            currentDuration += sceneDurations.get(i) - transition.durationSeconds();
            currentVideo = nextVideo;
            currentAudio = nextAudio;
        }

        String finalAudio = currentAudio;
        if (timelineMusic != null) {
            double fadeInDuration = Math.min(1.20, expectedDuration / 4.0);
            double fadeOutDuration = Math.min(1.50, expectedDuration / 4.0);
            double fadeOutStart = Math.max(0, expectedDuration - fadeOutDuration);
            filters.add("[" + musicInputIndex + ":a]aresample=48000:async=1:first_pts=0,"
                    + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                    + "volume=0.18,atrim=0:" + formatSeconds(expectedDuration)
                    + ",asetpts=PTS-STARTPTS,afade=t=in:st=0:d=" + formatSeconds(fadeInDuration)
                    + ",afade=t=out:st=" + formatSeconds(fadeOutStart)
                    + ":d=" + formatSeconds(fadeOutDuration) + "[bgm]");
            filters.add("[" + currentAudio + "]asplit=2[voiceMix][voiceKey]");
            filters.add("[bgm][voiceKey]sidechaincompress=threshold=0.020:ratio=8:attack=20:release=350"
                    + "[duckedBgm]");
            filters.add("[voiceMix][duckedBgm]amix=inputs=2:duration=first:normalize=0,"
                    + "aresample=48000[mixedAudio]");
            finalAudio = "mixedAudio";
        }

        // 统一整片交付响度；loudnorm 内部可能提升采样率，因此显式重采样回 48kHz。
        // 为 AAC 编码的真峰值回弹预留约 0.5 dB 余量。
        filters.add("[" + finalAudio + "]loudnorm=I=-16.0:TP=-2.0:LRA=11,"
                + "aresample=48000,alimiter=limit=0.80:level=false[masterAudio]");
        finalAudio = "masterAudio";

        command.add("-filter_complex");
        command.add(String.join(";", filters));
        command.addAll(List.of(
                "-map", "[" + currentVideo + "]",
                "-map", "[" + finalAudio + "]",
                "-t", formatSeconds(expectedDuration),
                "-c:v", "libx264",
                "-preset", "medium",
                "-crf", "18",
                "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                "-ar", "48000",
                "-ac", "2",
                "-b:a", "192k",
                "-movflags", "+faststart",
                outputPath
        ));

        log.debug("FFmpeg 时间线合成命令: {}", String.join(" ", command));
        ffmpegProcessRunner.run(
                command,
                timelineRenderTimeout(expectedDuration),
                "最终时间线合成");
        if (!Files.isRegularFile(Path.of(outputPath)) || Files.size(Path.of(outputPath)) == 0) {
            throw new IOException("FFmpeg 时间线输出不存在或为空: " + outputPath);
        }
        return expectedDuration;
    }

    /**
     * 当前素材生成链会把同一个 BGM 路径写入各分镜。最终合成只选第一条有效路径，
     * 若发现多个不同路径则记录告警，避免在镜头边界突然切歌。
     */
    private String selectTimelineMusic(Project project, List<Storyboard> scenes) {
        if (WorkbenchMediaOptionsService.NO_MUSIC.equals(project.getMusicProvider())) return null;
        if (project.getMusicProvider() != null && !project.getMusicProvider().isBlank()) {
            if (project.getMusicPath() == null || project.getMusicPath().isBlank()) {
                throw new IllegalStateException("项目背景音乐尚未生成");
            }
            return Path.of(project.getMusicPath()).toAbsolutePath().normalize().toString();
        }
        String selected = null;
        for (Storyboard scene : scenes) {
            String musicPath = scene.getMusicPath();
            if (musicPath == null || musicPath.isBlank()) {
                continue;
            }
            String candidate = Path.of(musicPath).toAbsolutePath().normalize().toString();
            if (selected == null) {
                selected = candidate;
            } else if (!selected.equalsIgnoreCase(candidate)) {
                log.warn("项目包含多个背景音乐文件，当前全片使用第一条，忽略场景 {} 的音乐: {}",
                        scene.getSceneNo(), candidate);
            }
        }
        return selected;
    }

    private String formatSeconds(double seconds) {
        return String.format(Locale.ROOT, "%.3f", seconds);
    }

    double voiceTempoFor(double voiceDuration, double renderDuration) {
        if (voiceDuration <= 0 || renderDuration <= 0) {
            return 1.0;
        }
        return Math.max(1.0,
                Math.min(MAX_VOICE_TEMPO, voiceDuration / renderDuration));
    }

    private String formatZoomStep(double zoomStep) {
        return String.format(Locale.ROOT, "%.7f", zoomStep);
    }

    private Duration sceneRenderTimeout(int renderDurationSeconds) {
        long timeoutSeconds = Math.max(120L, renderDurationSeconds * 20L);
        return Duration.ofSeconds(Math.min(timeoutSeconds, 1_800L));
    }

    private Duration timelineRenderTimeout(double expectedDurationSeconds) {
        long estimatedSeconds = (long) Math.ceil(expectedDurationSeconds) * 20L;
        return Duration.ofSeconds(Math.min(Math.max(300L, estimatedSeconds), 3_600L));
    }

    /**
     * 检查 FFmpeg 是否可用
     * 同时检查系统 PATH 和常见安装路径
     */
    private boolean isFfmpegAvailable() {
        return ffmpegLocatorService.findFfmpeg() != null;
    }

    private String escapeFilterPath(Path path) {
        return path.toAbsolutePath().normalize().toString()
                .replace('\\', '/')
                .replace(":", "\\:")
                .replace("'", "\\'");
    }
}
