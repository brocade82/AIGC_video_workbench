package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 检查独立旁白的尾部静音；计划时长与实际剪辑时长分别保留。 */
@Service
@Slf4j
public class NarrationTimingService {
    private static final Pattern SILENCE = Pattern.compile(
            "silence_(start|end):\\s*(-?\\d+(?:\\.\\d+)?)");
    private final FfmpegProcessRunner runner;

    @Value("${workbench.audio.timing.mode:adaptive}")
    private String mode = "adaptive";
    @Value("${workbench.audio.timing.body-tail-seconds:0.5}")
    private double bodyTailSeconds = 0.5;
    @Value("${workbench.audio.timing.card-tail-seconds:1.0}")
    private double cardTailSeconds = 1.0;
    @Value("${workbench.audio.timing.silence-threshold-db:-50}")
    private double silenceThresholdDb = -50;
    @Value("${workbench.audio.timing.silence-window-seconds:0.2}")
    private double silenceWindowSeconds = 0.2;
    @Value("${workbench.audio.timing.speech-guard-seconds:0.12}")
    private double speechGuardSeconds = 0.12;
    @Value("${workbench.audio.timing.minimum-scene-seconds:2.0}")
    private double minimumSceneSeconds = 2.0;
    @Value("${workbench.audio.timing.max-voice-tempo:1.35}")
    private double maxVoiceTempo = 1.35;

    public NarrationTimingService(FfmpegProcessRunner runner) {
        this.runner = runner;
    }

    public VoiceTiming inspect(String ffmpeg, Path voice, double mediaDuration) throws IOException {
        validateSettings();
        if (!Double.isFinite(mediaDuration) || mediaDuration <= 0) {
            throw new IOException("配音时长无效: " + voice);
        }
        String output;
        try {
            output = runner.run(List.of(ffmpeg, "-hide_banner", "-nostdin", "-nostats",
                            "-i", voice.toAbsolutePath().normalize().toString(), "-map", "0:a:0", "-vn",
                            "-af", "silencedetect=noise=" + format(silenceThresholdDb)
                                    + "dB:d=" + format(silenceWindowSeconds),
                            "-f", "null", "-"),
                    Duration.ofSeconds((long) Math.min(300, Math.max(30, mediaDuration * 2))),
                    "配音尾部静音检查");
        } catch (IOException e) {
            if (Thread.currentThread().isInterrupted()) throw e;
            log.warn("配音尾部检测失败，保留完整音频及计划镜头时长: {}", voice, e);
            return new VoiceTiming(mediaDuration, mediaDuration, false);
        }
        return parseInspection(output, mediaDuration);
    }

    static VoiceTiming parseInspection(String output, double mediaDuration) throws IOException {
        if (output == null || output.contains("<无法读取 FFmpeg 输出")) {
            return new VoiceTiming(mediaDuration, mediaDuration, false);
        }
        Matcher matcher = SILENCE.matcher(output);
        Double start = null;
        Double end = null;
        while (matcher.find()) {
            double value = Math.max(0, Double.parseDouble(matcher.group(2)));
            if ("start".equals(matcher.group(1))) {
                start = value;
                end = null;
            } else {
                end = value;
            }
        }
        // 只去掉抵达音频末端的静音，句中停顿和开头停顿完整保留。
        if (start != null && end != null && end >= start
                && Math.abs(end - mediaDuration) <= 0.20 && start < mediaDuration) {
            if (start < 0.02) throw new IOException("配音文件全程静音，请重新生成或更换配音");
            return new VoiceTiming(mediaDuration, start, true);
        }
        return new VoiceTiming(mediaDuration, mediaDuration, true);
    }

    public SceneTiming plan(Storyboard scene, VoiceTiming voice) {
        validateSettings();
        if (!Double.isFinite(voice.mediaDurationSeconds()) || voice.mediaDurationSeconds() <= 0
                || !Double.isFinite(voice.speechEndSeconds()) || voice.speechEndSeconds() <= 0
                || voice.speechEndSeconds() > voice.mediaDurationSeconds()) {
            throw new IllegalArgumentException("配音时间信息无效");
        }
        double planned = scene.getDuration() == null || scene.getDuration() <= 0 ? 4 : scene.getDuration();
        boolean card = "片头".equals(scene.getShotType()) || "片尾".equals(scene.getShotType());
        double pause = card ? cardTailSeconds : bodyTailSeconds;
        double trimEnd = Math.min(voice.mediaDurationSeconds(), voice.speechEndSeconds() + speechGuardSeconds);
        double budget = Math.max(0.1, planned - pause);
        double tempo = Math.max(1.0, Math.min(maxVoiceTempo, trimEnd / budget));
        double needed = Math.max(minimumSceneSeconds, trimEnd / tempo + pause);
        boolean shorten = "adaptive".equals(mode) && voice.verified();
        double duration = ceilToFrame(shorten ? needed : Math.max(planned, needed));
        String adjustment = duration < planned - 0.02 ? "SHORTENED"
                : duration > planned + 0.02 ? "EXTENDED" : "PLANNED";
        String warning = !voice.verified() ? "尾部静音检测未完成，已保留完整配音和计划画面"
                : "SHORTENED".equals(adjustment) ? "旁白短于计划镜头，已缩短过长尾段；目标总长需与阶段二台词编排协调"
                : "EXTENDED".equals(adjustment) ? "为保留完整旁白和收尾画面，已延长当前镜头" : null;
        return new SceneTiming(duration, trimEnd, tempo, voice.speechEndSeconds() / tempo,
                voice.mediaDurationSeconds(), voice.speechEndSeconds(), adjustment, warning);
    }

    public void apply(Storyboard scene, SceneTiming timing) {
        scene.setVoiceDurationSeconds(timing.voiceDurationSeconds());
        scene.setVoiceSpeechEndSeconds(timing.speechEndSeconds());
        scene.setRenderedDurationSeconds(timing.renderDurationSeconds());
        scene.setTimingAdjustment(timing.adjustment());
        scene.setTimingWarning(timing.warning());
    }

    /** 有目标总长时统一安排镜头：保留语音和收尾，并补偿转场重叠所占的帧。 */
    public List<SceneTiming> fitTimeline(List<Storyboard> scenes, List<SceneTiming> inspected,
                                       double targetSeconds, VideoTransitionPlanner planner) {
        validateSettings();
        if (scenes.isEmpty() || scenes.size() != inspected.size()) {
            throw new IllegalArgumentException("分镜与配音时长数量不一致");
        }
        long targetFrames = planner.sceneFrameCount(targetSeconds);
        long[] minimum = new long[scenes.size()], baseline = new long[scenes.size()];
        for (int i = 0; i < scenes.size(); i++) {
            double pause = tailSeconds(scenes.get(i));
            minimum[i] = (long) Math.ceil(Math.max(minimumSceneSeconds,
                    inspected.get(i).audioTrimEndSeconds() / maxVoiceTempo + pause)
                    * VideoTransitionPlanner.FRAMES_PER_SECOND - 1e-9);
            int authored = scenes.get(i).getDuration() == null || scenes.get(i).getDuration() <= 0
                    ? 4 : scenes.get(i).getDuration();
            baseline[i] = Math.max(minimum[i], planner.sceneFrameCount(authored));
        }
        long minimumTimeline = Arrays.stream(minimum).sum() - overlapFrames(scenes, minimum, planner);
        if (minimumTimeline > targetFrames) {
            throw new IllegalArgumentException("目标 " + format(targetSeconds) + " 秒不足以容纳完整旁白与收尾，"
                    + "至少需要 " + format(VideoTransitionPlanner.secondsForFrames(minimumTimeline))
                    + " 秒；请精简阶段二台词或增加目标时长");
        }
        long overlap = overlapFrames(scenes, baseline, planner);
        long[] frames = baseline;
        boolean matched = false;
        for (int attempt = 0; attempt < 1024; attempt++) {
            frames = allocateFrames(scenes, baseline, minimum, targetFrames + overlap);
            long nextOverlap = overlapFrames(scenes, frames, planner);
            if (nextOverlap == overlap) { matched = true; break; }
            overlap = nextOverlap;
        }
        if (!matched) throw new IllegalArgumentException("无法在目标时长内安排镜头和转场，请调整分镜时长");
        List<SceneTiming> result = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            SceneTiming original = inspected.get(i);
            double duration = VideoTransitionPlanner.secondsForFrames(frames[i]);
            double tempo = Math.max(1, original.audioTrimEndSeconds() / (duration - tailSeconds(scenes.get(i))));
            if (tempo > maxVoiceTempo + 1e-6) throw new IllegalArgumentException("旁白无法在镜头内完整读完");
            tempo = Math.min(maxVoiceTempo, tempo);
            double authored = scenes.get(i).getDuration() == null ? 4 : scenes.get(i).getDuration();
            String adjustment = duration < authored - 0.02 ? "SHORTENED"
                    : duration > authored + 0.02 ? "EXTENDED" : "PLANNED";
            String warning = original.warning() != null && original.warning().startsWith("尾部静音检测")
                    ? original.warning() : "PLANNED".equals(adjustment) ? null : "已按项目目标总长协调镜头和转场，完整旁白保留";
            result.add(new SceneTiming(duration, original.audioTrimEndSeconds(), tempo,
                    original.speechEndSeconds() / tempo, original.voiceDurationSeconds(),
                    original.speechEndSeconds(), adjustment, warning));
        }
        log.info("目标总长 {}s，镜头总长 {}s，转场重叠 {}s，最终时间线 {}s",
                format(targetSeconds), format(VideoTransitionPlanner.secondsForFrames(Arrays.stream(frames).sum())),
                format(VideoTransitionPlanner.secondsForFrames(overlap)),
                format(VideoTransitionPlanner.secondsForFrames(Arrays.stream(frames).sum() - overlap)));
        return result;
    }

    private double tailSeconds(Storyboard scene) {
        return isCard(scene) ? cardTailSeconds : bodyTailSeconds;
    }

    private boolean isCard(Storyboard scene) {
        return "片头".equals(scene.getShotType()) || "片尾".equals(scene.getShotType());
    }

    private long overlapFrames(List<Storyboard> scenes, long[] frames, VideoTransitionPlanner planner) {
        long overlap = 0;
        for (int i = 1; i < scenes.size(); i++) {
            overlap += planner.plan(scenes.get(i - 1).getTransition(),
                    VideoTransitionPlanner.secondsForFrames(frames[i - 1]),
                    VideoTransitionPlanner.secondsForFrames(frames[i])).durationFrames();
        }
        return overlap;
    }

    private long[] allocateFrames(List<Storyboard> scenes, long[] baseline, long[] minimum, long total) {
        long[] frames = baseline.clone();
        long delta = total - Arrays.stream(frames).sum();
        boolean anyBody = scenes.stream().anyMatch(scene -> !isCard(scene));
        while (delta != 0) {
            boolean adding = delta > 0;
            boolean bodyCanShrink = !adding && java.util.stream.IntStream.range(0, frames.length)
                    .anyMatch(i -> !isCard(scenes.get(i)) && frames[i] > minimum[i]);
            int selected = -1;
            double best = Double.POSITIVE_INFINITY;
            for (int i = 0; i < frames.length; i++) {
                if (adding && anyBody && isCard(scenes.get(i))) continue;
                if (!adding && (frames[i] <= minimum[i] || bodyCanShrink && isCard(scenes.get(i)))) continue;
                double weight = Math.max(1, baseline[i]);
                double changed = Math.abs(frames[i] - baseline[i]);
                if (changed / weight < best) { best = changed / weight; selected = i; }
            }
            if (selected < 0) throw new IllegalArgumentException("目标时长不足以容纳全部旁白");
            frames[selected] += adding ? 1 : -1;
            delta += adding ? -1 : 1;
        }
        return frames;
    }

    private void validateSettings() {
        if (!List.of("adaptive", "planned").contains(mode)) {
            throw new IllegalArgumentException("配音时间模式必须是 adaptive 或 planned");
        }
        check(bodyTailSeconds, 0.45, 3, "正片收尾时长");
        check(cardTailSeconds, 0.45, 5, "片头片尾收尾时长");
        check(silenceThresholdDb, -90, -30, "静音阈值");
        check(silenceWindowSeconds, 0.1, 1, "静音检测窗口");
        check(speechGuardSeconds, 0.04, 0.5, "语音结束保护时长");
        check(minimumSceneSeconds, 1, 10, "最短镜头时长");
        check(maxVoiceTempo, 1, 1.35, "最高配音加速倍率");
    }

    private void check(double value, double min, double max, String label) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(label + "必须在 " + min + " 至 " + max + " 之间");
        }
    }

    private double ceilToFrame(double seconds) {
        return Math.ceil(seconds * VideoTransitionPlanner.FRAMES_PER_SECOND - 1e-9)
                / VideoTransitionPlanner.FRAMES_PER_SECOND;
    }

    private String format(double value) { return String.format(Locale.ROOT, "%.3f", value); }

    public record VoiceTiming(double mediaDurationSeconds, double speechEndSeconds, boolean verified) { }
    public record SceneTiming(double renderDurationSeconds, double audioTrimEndSeconds, double voiceTempo,
                              double subtitleDurationSeconds, double voiceDurationSeconds,
                              double speechEndSeconds, String adjustment, String warning) { }
}
