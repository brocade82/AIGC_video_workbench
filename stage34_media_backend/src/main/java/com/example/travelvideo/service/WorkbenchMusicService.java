package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.WorkbenchMusicProvider;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 生成并缓存项目级背景音乐，复用音轨供试听和成片合成。 */
@Service
public class WorkbenchMusicService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GenerationArchiveService generationArchive;
    private final WorkbenchMediaOptionsService options;
    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final FileValidationService fileValidationService;

    public WorkbenchMusicService(WorkbenchMediaOptionsService options,
                                 ProjectRepository projectRepository,
                                 StoryboardRepository storyboardRepository,
                                 FileValidationService fileValidationService) {
        this.options = options;
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.fileValidationService = fileValidationService;
    }

    public void prepare(Project project, List<Storyboard> shots, Path projectDir) throws Exception {
        prepare(project, shots, projectDir, null);
    }

    public void prepare(Project project, List<Storyboard> shots, Path projectDir, Long jobId) throws Exception {
        prepare(project, shots, projectDir, "background_music.wav", jobId);
    }

    /** 只在新音轨生成成功后保存新选择；失败时恢复原选择和音轨。 */
    public void replace(Project project, List<Storyboard> shots, Path projectDir,
                        String provider, String musicPrompt) throws Exception {
        replace(project, shots, projectDir, provider, musicPrompt, null);
    }

    public void replace(Project project, List<Storyboard> shots, Path projectDir,
                        String provider, String musicPrompt, Long jobId) throws Exception {
        String previousProvider = project.getMusicProvider();
        String previousPrompt = project.getMusicPrompt();
        String previousPath = project.getMusicPath();
        String previousFingerprint = project.getMusicFingerprint();
        Boolean previousOutdated = project.getRenderOutdated();
        List<String> previousShotPaths = shots.stream().map(Storyboard::getMusicPath).toList();
        String filename = "background_music_" + UUID.randomUUID() + ".wav";
        project.setMusicProvider(provider);
        project.setMusicPrompt(musicPrompt);
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        try {
            prepare(project, shots, projectDir, filename, jobId);
            projectRepository.save(project);
        } catch (Exception failure) {
            project.setMusicProvider(previousProvider);
            project.setMusicPrompt(previousPrompt);
            project.setMusicPath(previousPath);
            project.setMusicFingerprint(previousFingerprint);
            project.setRenderOutdated(previousOutdated);
            for (int i = 0; i < shots.size(); i++) shots.get(i).setMusicPath(previousShotPaths.get(i));
            try {
                projectRepository.save(project);
                storyboardRepository.saveAll(shots);
                Files.deleteIfExists(projectDir.resolve(filename));
            } catch (Exception restorationError) { failure.addSuppressed(restorationError); }
            throw failure;
        }
    }

    private void prepare(Project project, List<Storyboard> shots, Path projectDir, String filename, Long jobId) throws Exception {
        String selected = options.musicForProject(project);
        if (WorkbenchMediaOptionsService.NO_MUSIC.equals(selected)) {
            project.setMusicPath(null);
            project.setMusicFingerprint(null);
            for (Storyboard shot : shots) shot.setMusicPath(null);
            projectRepository.save(project);
            storyboardRepository.saveAll(shots);
            return;
        }

        Map<String, Object> basis = new java.util.LinkedHashMap<>();
        basis.put("originalPrompt", project.getMusicPrompt());
        basis.put("preparedPrompt", prompt(project, shots));
        basis.put("targetDurationSeconds", duration(project, shots));
        try (var trace = GenerationInputRecorder.open(generationArchive, project.getId(), null, null,
                jobId, "MUSIC", selected, basis)) {
        String fingerprint = fingerprint(selected, prompt(project, shots), duration(project, shots));
        if (Objects.equals(fingerprint, project.getMusicFingerprint())
                && validMusic(project.getMusicPath())) {
            attach(shots, project.getMusicPath());
            trace.reused(project.getMusicPath());
            return;
        }

        WorkbenchMusicProvider provider = options.musicProvider(selected);
        Files.createDirectories(projectDir);
        Path destination = projectDir.resolve(filename).toAbsolutePath().normalize();
        Path staging = projectDir.resolve("background_music_" + UUID.randomUUID() + ".wav")
                .toAbsolutePath().normalize();
        try {
            provider.generate(prompt(project, shots), duration(project, shots), staging);
            fileValidationService.validateAudioFile(staging.toString());
            Files.move(staging, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staging);
        }

        project.setMusicPath(destination.toString());
        project.setMusicFingerprint(fingerprint);
        if (Boolean.TRUE.equals(project.getResultVideoReady())) project.setRenderOutdated(true);
        projectRepository.save(project);
        attach(shots, destination.toString());
        trace.complete(destination.toString());
        }
    }

    /** “仅重新合成”不得触发平台调用，也不得把过期音轨当成当前素材。 */
    public void requireExisting(Project project) {
        String selected = project.getMusicProvider();
        if (selected == null || selected.isBlank()
                || WorkbenchMediaOptionsService.NO_MUSIC.equals(selected)) return;
        List<Storyboard> shots = storyboardRepository.findByProjectIdOrderBySceneNo(project.getId());
        String expected = fingerprint(selected, prompt(project, shots), duration(project, shots));
        // 历史自动配乐可继续仅合成；主动更新配乐时会采用新的全片描述。
        boolean legacyTrack = (project.getMusicPrompt() == null || project.getMusicPrompt().isBlank())
                && Objects.equals(fingerprint(selected, legacyPrompt(project, shots), duration(project, shots)), project.getMusicFingerprint());
        if ((!Objects.equals(expected, project.getMusicFingerprint()) && !legacyTrack)
                || !validMusic(project.getMusicPath())) {
            throw new IllegalArgumentException("背景音乐待生成，请选择按修改重新生成并成片");
        }
    }

    private void attach(List<Storyboard> shots, String path) {
        for (Storyboard shot : shots) shot.setMusicPath(path);
        storyboardRepository.saveAll(shots);
    }

    private boolean validMusic(String path) {
        if (path == null || path.isBlank()) return false;
        try {
            if (!Files.isRegularFile(Path.of(path))) return false;
            fileValidationService.validateAudioFile(path);
            return true;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    private String prompt(Project project, List<Storyboard> shots) {
        String base = project.getMusicPrompt();
        if (base == null || base.isBlank()) base = automaticPrompt(project, shots);
        return base.trim() + "。纯器乐，无人声，适合作为旁白背景。";
    }

    private String automaticPrompt(Project project, List<Storyboard> shots) {
        String style = compact(project.getVideoStyle(), 40);
        if (style.isBlank()) style = "舒缓器乐";
        String location = compact((Objects.toString(project.getCity(), "") + " "
                + Objects.toString(project.getScenicSpot(), "")).trim(), 60);
        String header = "全片连贯配乐；目标 " + duration(project, shots) + " 秒；风格：" + style
                + (location.isBlank() ? "" : "；场景：" + location) + "。分镜配乐与情绪走向（计划时间段）：";
        String ending = "保持统一音乐主题，随镜头自然变化，段间平滑衔接，避免每段重新起奏，结尾自然收束";
        List<Storyboard> ordered = shots.stream().sorted(Comparator.comparing(Storyboard::getSceneNo,
                Comparator.nullsLast(Comparator.naturalOrder()))).toList();
        // 逐步精简每条建议，仍保留所有镜头；给平台描述转换和通用约束留出空间。
        for (int fieldLimit : new int[]{80, 48, 28, 16, 8}) {
            StringBuilder description = new StringBuilder(header);
            long start = 0;
            for (int i = 0; i < ordered.size(); i++) {
                Storyboard shot = ordered.get(i);
                long length = shot.getDuration() == null ? 0 : Math.max(0, shot.getDuration());
                String music = compact(shot.getBgmStyle(), fieldLimit);
                String emotion = compact(shot.getEmotion(), Math.min(fieldLimit, 16));
                description.append(i + 1).append('（').append(start).append('–').append(start + length).append("秒）：");
                description.append(music.isBlank() ? "沿用全片音乐主题" : music);
                if (!emotion.isBlank()) description.append("，情绪：").append(emotion);
                description.append('；');
                start += length;
            }
            description.append(ending);
            if (description.length() <= 1600) return description.toString();
        }
        throw new IllegalArgumentException("分镜配乐建议过多，请填写简洁的全片背景音乐描述");
    }

    private static String compact(String value, int limit) {
        String text = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (text.codePointCount(0, text.length()) <= limit) return text;
        return text.substring(0, text.offsetByCodePoints(0, limit - 1)) + "…";
    }

    private String legacyPrompt(Project project, List<Storyboard> shots) {
        String base = shots.stream().map(Storyboard::getBgmStyle).filter(value -> value != null && !value.isBlank())
                .findFirst().orElse(project.getVideoStyle());
        if (base == null || base.isBlank()) base = "舒缓器乐";
        return base.trim() + "。纯器乐，无人声，适合作为旁白背景。";
    }

    private int duration(Project project, List<Storyboard> shots) {
        String target = project.getDuration();
        if (target != null) {
            if (target.equalsIgnoreCase("3min")) return 180;
            if (target.matches("\\d+s")) return Integer.parseInt(target.substring(0, target.length() - 1));
        }
        return Math.max(1, shots.stream().map(Storyboard::getDuration)
                .filter(Objects::nonNull).mapToInt(value -> Math.max(0, value)).sum());
    }

    private String fingerprint(String provider, String prompt, int duration) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((provider + "\n" + prompt + "\n" + duration)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前环境不支持 SHA-256", e);
        }
    }
}
