package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.provider.EdgeTtsAudioProvider;
import com.example.travelvideo.provider.XfyunTtsAudioProvider;
import org.springframework.stereotype.Service;

import java.nio.file.Path;

/** 按项目创建时保存的配音服务生成旁白。 */
@Service
public class WorkbenchVoiceService {
    private final WorkbenchMediaOptionsService options;
    private final EdgeTtsAudioProvider edge;
    private final XfyunTtsAudioProvider xfyun;

    public WorkbenchVoiceService(WorkbenchMediaOptionsService options,
                                 EdgeTtsAudioProvider edge,
                                 XfyunTtsAudioProvider xfyun) {
        this.options = options;
        this.edge = edge;
        this.xfyun = xfyun;
    }

    public String label(Project project) {
        return WorkbenchMediaOptionsService.XFYUN.equals(options.voiceForProject(project))
                ? "讯飞语音合成" : "Edge TTS";
    }

    public String generateVoice(Project project, String text, String emotion,
                                String outputPath, Double targetDurationSeconds) throws Exception {
        String selected = options.voiceForProject(project);
        if (WorkbenchMediaOptionsService.XFYUN.equals(selected)) {
            return xfyun.generateVoice(text, outputPath);
        }
        return edge.generateVoice(text, emotion, outputPath, targetDurationSeconds);
    }

    public Path generatedPath(Project project, Path base, Integer sceneNo) {
        String suffix = WorkbenchMediaOptionsService.XFYUN.equals(options.voiceForProject(project))
                ? "_voice_xfyun.wav" : "_voice.mp3";
        return base.resolve("scene_" + sceneNo + suffix);
    }

    public boolean isOtherGeneratedVoice(Path existing, Path expected, Integer sceneNo) {
        if (existing == null || !existing.getParent().equals(expected.getParent())) return false;
        String name = existing.getFileName().toString();
        boolean xfyunVoice = name.equals("scene_" + sceneNo + "_voice_xfyun.wav");
        boolean edgeVoice = name.equals("scene_" + sceneNo + "_voice.mp3");
        boolean legacyEdgeVoice = name.equals("scene_" + sceneNo + "_voice.wav");
        boolean expectingXfyun = expected.getFileName().toString()
                .equals("scene_" + sceneNo + "_voice_xfyun.wav");
        // 旧 Edge 文件虽然命名为 WAV，内容实际为 MP3；重新生成时刷新旧语速。
        return legacyEdgeVoice || (expectingXfyun ? edgeVoice : xfyunVoice);
    }
}
