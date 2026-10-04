package com.example.travelvideo.service;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoiceLanguageTest {
    @Test
    void oldProjectKeepsChineseAndEnglishUsesTranslatedSubtitle() {
        var project = new Project(); project.setTitle("西湖");
        var shot = new Storyboard(); shot.setSceneNo(1); shot.setNarration("晨雾初起。");
        shot.setSubtitle("晨雾初起。||Mist rises over West Lake.");
        assertEquals("zh", VoiceLanguage.forProject(project));
        assertEquals("晨雾初起。", VoiceLanguage.textFor(project, shot));
        project.setVoiceLanguage("en");
        assertEquals("Mist rises over West Lake.", VoiceLanguage.textFor(project, shot));
        assertEquals("晨雾初起。||Mist rises over West Lake.", shot.getSubtitle());
    }

    @Test
    void editedEnglishNarrationTakesPriorityAndMissingEnglishNeverFallsBackToChinese() {
        var project = new Project(); project.setVoiceLanguage("en");
        var shot = new Storyboard(); shot.setSceneNo(2);
        shot.setNarration("Enjoy a quiet boat ride.");
        shot.setSubtitle("晨雾初起。||Mist rises.");
        assertEquals("Enjoy a quiet boat ride.", VoiceLanguage.textFor(project, shot));
        shot.setNarration("只有中文"); shot.setSubtitle("只有中文");
        assertThrows(IllegalArgumentException.class, () -> VoiceLanguage.textFor(project, shot));
        assertThrows(IllegalArgumentException.class, () -> VoiceLanguage.normalize("fr"));
    }
}
