package com.example.travelvideo.service;

import com.example.travelvideo.entity.Storyboard;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 主体与转场分别渲染，每个进程最多解码两个视频。拼接时视频直接复制，
 * 音频使用浮点 PCM 中间片段，避免在每个边界重复 AAC 编码和响度处理。
 */
@Slf4j
final class BoundedVideoTimelineComposer {
    private final FfmpegProcessRunner runner;
    private final VideoTransitionPlanner planner;
    private final MusicMixSettings musicMix;

    BoundedVideoTimelineComposer(FfmpegProcessRunner runner, VideoTransitionPlanner planner) {
        this(runner, planner, MusicMixSettings.defaults(null));
    }

    BoundedVideoTimelineComposer(FfmpegProcessRunner runner, VideoTransitionPlanner planner,
                                 String musicProvider) {
        this(runner, planner, MusicMixSettings.defaults(musicProvider));
    }

    BoundedVideoTimelineComposer(FfmpegProcessRunner runner, VideoTransitionPlanner planner,
                                 MusicMixSettings musicMix) {
        this.runner = runner;
        this.planner = planner;
        this.musicMix = musicMix;
    }

    double compose(List<Storyboard> scenes, List<String> clips, List<? extends Number> durations,
                   String outputPath, String ffmpeg, String music, Consumer<String> progress) throws Exception {
        if (clips.isEmpty() || scenes.size() != clips.size() || clips.size() != durations.size()) {
            throw new IllegalArgumentException("分镜、片段和时长数量不一致");
        }
        for (String clip : clips) {
            if (!Files.isRegularFile(Path.of(clip)) || Files.size(Path.of(clip)) == 0) {
                throw new IOException("待合成的视频片段不存在或为空: " + clip);
            }
        }
        List<VideoTransitionPlanner.TransitionSpec> transitions = new ArrayList<>();
        for (int i = 1; i < clips.size(); i++) {
            transitions.add(planner.plan(scenes.get(i - 1).getTransition(),
                    durations.get(i - 1).doubleValue(), durations.get(i).doubleValue()));
        }
        double expected = planner.timelineDuration(durations, transitions);
        Path destination = Path.of(outputPath).toAbsolutePath().normalize();
        Files.createDirectories(destination.getParent());
        Path workspace = Files.createTempDirectory(destination.getParent(), ".timeline-").toAbsolutePath().normalize();
        List<Path> ownedFiles = new ArrayList<>();
        List<Path> parts = new ArrayList<>();
        try {
            for (int i = 0; i < clips.size(); i++) {
                long frames = planner.sceneFrameCount(durations.get(i).doubleValue());
                long incoming = i == 0 ? 0 : transitions.get(i - 1).durationFrames();
                long outgoing = i == transitions.size() ? 0 : transitions.get(i).durationFrames();
                Path body = workspace.resolve("body_" + i + ".mkv"); ownedFiles.add(body);
                progress.accept("正在拼接：处理第 " + (i + 1) + "/" + clips.size() + " 个镜头主体");
                renderBody(ffmpeg, clips.get(i), incoming, frames - outgoing, body);
                parts.add(body);
                if (outgoing > 0) {
                    Path boundary = workspace.resolve("transition_" + i + ".mkv"); ownedFiles.add(boundary);
                    progress.accept("正在拼接：处理第 " + (i + 1) + " 与第 " + (i + 2) + " 个镜头的转场");
                    renderTransition(ffmpeg, clips.get(i), clips.get(i + 1), frames,
                            transitions.get(i), boundary);
                    parts.add(boundary);
                }
            }
            Path manifest = workspace.resolve("parts.ffconcat"); ownedFiles.add(manifest);
            StringBuilder content = new StringBuilder("ffconcat version 1.0\n");
            for (Path part : parts) {
                String escaped = part.toString().replace('\\', '/').replace("'", "'\\''");
                content.append("file '").append(escaped).append("'\n");
            }
            Files.writeString(manifest, content, StandardCharsets.UTF_8);
            progress.accept("镜头与转场已就绪，正在顺序拼接并处理全片音轨");
            assemble(ffmpeg, manifest, music, expected, destination);
            if (!Files.isRegularFile(destination) || Files.size(destination) == 0) {
                throw new IOException("FFmpeg 时间线输出不存在或为空: " + destination);
            }
            return expected;
        } finally {
            // 只删除本次创建的临时文件；异常和成功都会清理，原始镜头不在列表中。
            if (workspace.getParent().equals(destination.getParent())
                    && workspace.getFileName().toString().startsWith(".timeline-")) {
                for (Path file : ownedFiles) {
                    try { Files.deleteIfExists(file); }
                    catch (IOException e) { log.warn("清理时间线临时片段失败 {}: {}", file, e.getMessage()); }
                }
                try { Files.deleteIfExists(workspace); }
                catch (IOException e) { log.warn("清理时间线临时目录失败 {}: {}", workspace, e.getMessage()); }
            }
        }
    }

    private void renderBody(String ffmpeg, String clip, long startFrame, long endFrame, Path output) throws IOException {
        long frames = endFrame - startFrame;
        if (frames <= 0) throw new IOException("镜头主体时长必须大于 0");
        List<String> command = command(ffmpeg);
        command.addAll(List.of("-i", clip));
        String filters = "[0:v]fps=25,trim=start_frame=" + startFrame + ":end_frame=" + endFrame
                + ",settb=1/25,setpts=N,fps=25,format=yuv420p[v];"
                + audioSlice("0:a", startFrame, endFrame, "a");
        renderPart(command, filters, frames, output, "镜头主体渲染");
    }

    private void renderTransition(String ffmpeg, String from, String to, long fromFrames,
                                  VideoTransitionPlanner.TransitionSpec transition, Path output) throws IOException {
        long count = transition.durationFrames();
        List<String> command = command(ffmpeg);
        command.addAll(List.of("-i", from, "-i", to));
        String filters = "[0:v]fps=25,trim=start_frame=" + (fromFrames - count) + ":end_frame=" + fromFrames
                + ",settb=1/25,setpts=N,fps=25,format=yuv420p[v0];"
                + "[1:v]fps=25,trim=end_frame=" + count
                + ",settb=1/25,setpts=N,fps=25,format=yuv420p[v1];"
                + "[v0][v1]xfade=transition=" + transition.ffmpegType() + ":duration=" + seconds(count)
                + ":offset=0,trim=end_frame=" + count + ",settb=1/25,setpts=N,fps=25,format=yuv420p[v];"
                + audioSlice("0:a", fromFrames - count, fromFrames, "a0") + ";"
                + audioSlice("1:a", 0, count, "a1") + ";"
                // 独立转场片段只有重叠部分，使用相同的三角包络直接混音。
                // acrossfade 在输入刚好等于淡化时长时可能无法输出音频，尤其是一帧切换。
                + "[a0]afade=t=out:st=0:d=" + seconds(count) + ":curve=tri[tailAudio];"
                + "[a1]afade=t=in:st=0:d=" + seconds(count) + ":curve=tri[headAudio];"
                + "[tailAudio][headAudio]amix=inputs=2:duration=longest:normalize=0,"
                + "apad,atrim=0:" + seconds(count) + ",asetpts=PTS-STARTPTS[a]";
        renderPart(command, filters, count, output, "相邻镜头转场渲染");
    }

    private String audioSlice(String input, long startFrame, long endFrame, String label) {
        return "[" + input + "]aresample=48000:async=1:first_pts=0,"
                + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                + "apad,atrim=start=" + seconds(startFrame) + ":end=" + seconds(endFrame)
                + ",asetpts=PTS-STARTPTS[" + label + "]";
    }

    private void renderPart(List<String> command, String filter, long frames, Path output, String operation) throws IOException {
        command.addAll(List.of("-filter_complex", filter, "-map", "[v]", "-map", "[a]",
                "-t", seconds(frames), "-fps_mode", "cfr", "-r", "25", "-c:v", "libx264",
                "-preset", "medium", "-crf", "18", "-pix_fmt", "yuv420p", "-bf", "0",
                "-c:a", "pcm_f32le", "-ar", "48000", "-ac", "2", output.toString()));
        runner.run(command, timeout(VideoTransitionPlanner.secondsForFrames(frames)), operation);
        if (!Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException(operation + "输出不存在或为空: " + output);
        }
    }

    private void assemble(String ffmpeg, Path manifest, String music, double duration, Path output) throws IOException {
        List<String> command = command(ffmpeg);
        command.addAll(List.of("-f", "concat", "-safe", "0", "-i", manifest.toString()));
        if (music != null) command.addAll(List.of("-stream_loop", "-1", "-i", music));
        List<String> filters = new ArrayList<>();
        filters.add("[0:a]aresample=48000:async=1:first_pts=0,"
                + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                + "atrim=0:" + format(duration) + ",asetpts=PTS-STARTPTS[voice]");
        String audio = "voice";
        if (music != null && musicMix.volumePercent() > 0) {
            String volume = format(musicMix.volumePercent() / 100.0);
            double in = Math.min(1.20, duration / 4.0), out = Math.min(1.50, duration / 4.0);
            filters.add("[1:a]aresample=48000:async=1:first_pts=0,"
                    + "aformat=sample_fmts=fltp:sample_rates=48000:channel_layouts=stereo,"
                    + "volume=" + volume + ",atrim=0:" + format(duration) + ",asetpts=PTS-STARTPTS,"
                    + "afade=t=in:st=0:d=" + format(in)
                    + ",afade=t=out:st=" + format(duration - out) + ":d=" + format(out) + "[bgm]");
            if (musicMix.duckingEnabled()) {
                filters.add("[voice]asplit=2[voiceMix][voiceKey]");
                filters.add("[bgm][voiceKey]sidechaincompress=" + musicMix.duckingFilter() + "[duckedBgm]");
                filters.add("[voiceMix][duckedBgm]amix=inputs=2:duration=first:normalize=0,aresample=48000[mixedAudio]");
            } else {
                filters.add("[voice][bgm]amix=inputs=2:duration=first:normalize=0,aresample=48000[mixedAudio]");
            }
            audio = "mixedAudio";
        }
        filters.add("[" + audio + "]loudnorm=I=-16.0:TP=-2.0:LRA=11,"
                + "aresample=48000,alimiter=limit=0.80:level=false[masterAudio]");
        command.addAll(List.of("-filter_complex", String.join(";", filters),
                "-map", "0:v:0", "-map", "[masterAudio]", "-t", format(duration),
                "-c:v", "copy", "-video_track_timescale", "12800",
                "-c:a", "aac", "-ar", "48000", "-ac", "2", "-b:a", "192k",
                "-movflags", "+faststart", output.toString()));
        runner.run(command, timeout(duration), "最终时间线顺序拼接");
    }

    private List<String> command(String ffmpeg) {
        return new ArrayList<>(List.of(ffmpeg, "-loglevel", "error", "-y"));
    }
    private String seconds(long frames) { return format(VideoTransitionPlanner.secondsForFrames(frames)); }
    private String format(double seconds) { return String.format(Locale.ROOT, "%.3f", seconds); }
    private Duration timeout(double seconds) {
        return Duration.ofSeconds(Math.min(3600L, Math.max(120L, (long) Math.ceil(seconds) * 20L)));
    }
}
