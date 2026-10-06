package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 仅读取已有项目素材，验证结果写入 target，不修改项目、原素材或既有成片。 */
class TargetVideoDurationIntegrationTest {
    @Test
    @EnabledIfSystemProperty(named = "target.duration.real-case", matches = "true")
    void existingWuzhenInputsProduceRequestedFifteenSecondsWithoutCloudCalls() throws Exception {
        var fixture = new ObjectMapper().readTree(Files.readString(Path.of("target/target-duration-case-p75.json")));
        Path ffmpeg = Path.of("..", "tools", "ffmpeg.exe").toAbsolutePath().normalize();
        Path output = Path.of("target/target-duration-verification").toAbsolutePath().normalize();
        Files.createDirectories(output);
        var runner = new FfmpegProcessRunner(); var probe = new FfmpegMediaProbeService();
        var planner = new VideoTransitionPlanner(); var timing = new NarrationTimingService(runner);
        var video = new VideoService(null, null, null, null, probe, planner, new VideoMotionTailPlanner(),
                new SubtitleTimelineService(), null, runner, null, timing);
        var scenes = new ArrayList<Storyboard>();
        var plans = new ArrayList<NarrationTimingService.SceneTiming>();
        var inputPaths = new ArrayList<Path>(); var hashes = new ArrayList<byte[]>();
        var sourceInfos = new ArrayList<FfmpegMediaProbeService.MediaInfo>();
        for (var item : fixture.get("scenes")) {
            var scene = new Storyboard(); scene.setSceneNo(item.get("sceneNo").asInt());
            scene.setDuration(item.get("duration").asInt()); scene.setShotType(item.get("shotType").asText());
            scene.setTransition(item.path("transition").asText()); scene.setNarration(item.path("narration").asText());
            scene.setSubtitle(item.path("subtitle").asText());
            scene.setVideoPath(item.get("videoPath").asText()); scene.setVoicePath(item.get("voicePath").asText());
            Path source = Path.of(scene.getVideoPath()), voice = Path.of(scene.getVoicePath());
            for (Path input : List.of(source, voice)) {
                assertTrue(Files.isRegularFile(input)); inputPaths.add(input);
                hashes.add(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(input)));
            }
            var sourceInfo = probe.probe(ffmpeg.toString(), source);
            var voiceInfo = probe.probe(ffmpeg.toString(), voice);
            sourceInfos.add(sourceInfo); scenes.add(scene);
            plans.add(timing.plan(scene, timing.inspect(ffmpeg.toString(), voice, voiceInfo.durationSeconds())));
        }
        double target = fixture.get("targetSeconds").asDouble();
        plans = new ArrayList<>(timing.fitTimeline(scenes, plans, target, planner));
        var clips = new ArrayList<String>();
        var settings = new VideoOutputSettings("16:9", "720P", "cover");
        for (int i = 0; i < scenes.size(); i++) {
            Path clip = output.resolve("scene_" + scenes.get(i).getSceneNo() + ".mp4");
            var source = sourceInfos.get(i);
            video.createSceneVideo(scenes.get(i), clip.toString(), ffmpeg.toString(), plans.get(i),
                    source.durationSeconds(), source.hasAudio(), settings);
            clips.add(clip.toString());
            assertTrue(plans.get(i).renderDurationSeconds() >=
                    plans.get(i).audioTrimEndSeconds() / plans.get(i).voiceTempo() + .45);
        }
        Project project = new Project(); project.setDuration("15s"); project.setMusicProvider("none");
        Path result = output.resolve("project_75_15s.mp4");
        double duration = video.composeTimeline(project, scenes, clips,
                plans.stream().map(NarrationTimingService.SceneTiming::renderDurationSeconds).toList(),
                result.toString(), ffmpeg.toString());
        assertEquals(target, duration, .000001);
        video.validateOutputVideo(result.toString(), ffmpeg.toString(), target, settings);
        var actual = probe.probe(ffmpeg.toString(), result);
        assertEquals(15, actual.durationSeconds(), .08);
        assertTrue(actual.hasAudio() && actual.hasVideo());
        assertTrue(probe.hasVideoFrameAt(ffmpeg.toString(), result, 14.92));
        assertEquals(5, clips.size());
        for (int i = 0; i < inputPaths.size(); i++) {
            assertArrayEquals(hashes.get(i), MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(inputPaths.get(i))), "原素材保持不变");
        }
        Files.writeString(output.resolve("verification.txt"), "target=15.000\nactual="
                + actual.durationSeconds() + "\nscenes=" + clips.size() + "\ninputHashesUnchanged=true\n");
    }
}
