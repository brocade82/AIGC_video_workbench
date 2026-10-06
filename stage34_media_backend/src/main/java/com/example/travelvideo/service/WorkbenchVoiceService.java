package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.provider.EdgeTtsAudioProvider;
import com.example.travelvideo.provider.XfyunTtsAudioProvider;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;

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
        String provider = WorkbenchMediaOptionsService.XFYUN.equals(options.voiceForProject(project))
                ? "讯飞语音合成" : "Edge TTS";
        if (WorkbenchMediaOptionsService.EDGE.equals(options.voiceForProject(project))
                && project.getVoiceName() != null && !project.getVoiceName().isBlank()
                && !EdgeVoiceCatalog.AUTO.equals(project.getVoiceName())) {
            provider += " · " + EdgeVoiceCatalog.label(project.getVoiceName());
        }
        return VoiceLanguage.ENGLISH.equals(VoiceLanguage.forProject(project)) ? provider + "（英文）" : provider;
    }

    public void requireReady(Project project, List<Storyboard> shots) {
        options.validateVoiceLanguage(options.voiceForProject(project), VoiceLanguage.forProject(project));
        options.validateVoiceName(options.voiceForProject(project), VoiceLanguage.forProject(project), project.getVoiceName());
        if (VoiceLanguage.ENGLISH.equals(VoiceLanguage.forProject(project))) {
            for (Storyboard shot : shots) VoiceLanguage.textFor(project, shot);
        }
    }

    public String generateVoice(Project project, String text, String emotion,
                                String outputPath, Double targetDurationSeconds) throws Exception {
        String selected = options.voiceForProject(project);
        String language = VoiceLanguage.forProject(project);
        // 配置缺失时不能默默使用中文音色替代英文。
        options.validateVoiceLanguage(selected, language);
        options.validateVoiceName(selected, language, project.getVoiceName());
        if (VoiceLanguage.ENGLISH.equals(language) && !VoiceLanguage.isEnglish(text)) {
            throw new IllegalArgumentException("英文配音需要英文旁白文本");
        }
        if (WorkbenchMediaOptionsService.EDGE.equals(selected)
                && project.getVoiceName() != null && !project.getVoiceName().isBlank()
                && !EdgeVoiceCatalog.AUTO.equals(project.getVoiceName().trim())) {
            return edge.generateVoice(text, emotion, outputPath, targetDurationSeconds, language, project.getVoiceName());
        }
        if (VoiceLanguage.ENGLISH.equals(language)) {
            if (WorkbenchMediaOptionsService.XFYUN.equals(selected)) {
                return xfyun.generateVoice(text, outputPath, language);
            }
            return edge.generateVoice(text, emotion, outputPath, targetDurationSeconds, language);
        }
        if (WorkbenchMediaOptionsService.XFYUN.equals(selected)) {
            return xfyun.generateVoice(text, outputPath);
        }
        return edge.generateVoice(text, emotion, outputPath, targetDurationSeconds);
    }

    public Path generatedPath(Project project, Path base, Integer sceneNo) {
        if (WorkbenchMediaOptionsService.EDGE.equals(options.voiceForProject(project))) {
            String name = EdgeVoiceCatalog.normalize(VoiceLanguage.forProject(project), project.getVoiceName());
            if (!EdgeVoiceCatalog.AUTO.equals(name)) {
                return base.resolve("scene_" + sceneNo + "_voice_" + name + ".mp3");
            }
        }
        String suffix = WorkbenchMediaOptionsService.XFYUN.equals(options.voiceForProject(project))
                ? "_voice_xfyun.wav" : "_voice.mp3";
        if (VoiceLanguage.ENGLISH.equals(VoiceLanguage.forProject(project))) {
            suffix = suffix.replace(".wav", "_en.wav").replace(".mp3", "_en.mp3");
        }
        return base.resolve("scene_" + sceneNo + suffix);
    }

    public boolean isOtherGeneratedVoice(Path existing, Path expected, Integer sceneNo) {
        if (existing == null || !existing.getParent().equals(expected.getParent())) return false;
        String name = existing.getFileName().toString();
        // 旧 Edge 文件虽然命名为 WAV，内容实际为 MP3；重新生成时刷新旧语速。
        return name.matches("scene_" + sceneNo + "_voice(?:_xfyun)?(?:_en)?(?:_(?:zh|en)-[A-Za-z0-9-]+Neural)?\\.(?:wav|mp3)")
                && !name.equals(expected.getFileName().toString());
    }
}
