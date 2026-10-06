package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 视频 API 调用前按实际音频检查预算，复用最终合成的同一套时间规划。 */
@Service
public class NarrationPreflightService {
    private final FfmpegLocatorService locator;
    private final FfmpegMediaProbeService probe;
    private final NarrationTimingService timing;
    private final VideoTransitionPlanner transitions;

    public NarrationPreflightService(FfmpegLocatorService locator, FfmpegMediaProbeService probe,
                                    NarrationTimingService timing, VideoTransitionPlanner transitions) {
        this.locator = locator; this.probe = probe; this.timing = timing; this.transitions = transitions;
    }

    public void check(Project project, List<Storyboard> scenes, boolean fullTimeline) throws IOException {
        String ffmpeg = locator.findFfmpeg();
        if (ffmpeg == null) throw new IOException("FFmpeg 不可用，无法检查实际配音时长");
        var plans = new ArrayList<NarrationTimingService.SceneTiming>();
        var details = new ArrayList<String>();
        for (Storyboard scene : scenes) {
            Path voice = Path.of(scene.getVoicePath());
            var info = probe.probe(ffmpeg, voice);
            if (!info.hasAudio()) throw new IOException("第 " + scene.getSceneNo() + " 个分镜没有有效配音轨");
            var inspected = timing.inspect(ffmpeg, voice, info.durationSeconds());
            plans.add(timing.plan(scene, inspected));
            details.add(String.format(Locale.ROOT, "第 %s 镜头（%s）实际旁白 %.2f 秒、计划 %s 秒",
                    scene.getSceneNo(), VoiceLanguage.label(VoiceLanguage.forProject(project)),
                    inspected.speechEndSeconds(), scene.getDuration()));
        }
        if (fullTimeline) {
            try {
                timing.fitTimeline(scenes, plans, VideoDurationSettings.seconds(project.getDuration()), transitions);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("实际配音时长检查未通过：" + e.getMessage()
                        + "。" + String.join("；", details), e);
            }
        }
    }
}
