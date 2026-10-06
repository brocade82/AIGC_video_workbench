package com.example.travelvideo.controller;

import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.service.GenerationArchiveService;
import com.example.travelvideo.service.GenerationInputRecorder;
import com.example.travelvideo.service.WorkbenchProjectService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GenerationRecordsControllerTest {
    @TempDir Path root;

    @Test void exportsSavedProjectWithOptionalCompleteArchiveAndRejectsMissingProjects() {
        var projects = mock(ProjectRepository.class);
        var service = mock(WorkbenchProjectService.class);
        var archive = new GenerationArchiveService(root.toString());
        when(projects.existsById(8L)).thenReturn(true);
        when(service.projectDetail(8L)).thenAnswer(call -> new LinkedHashMap<>(Map.of(
                "title", "Saved title", "contentPlan", Map.of("core_angle", "景区慢游"),
                "storyboards", java.util.List.of(Map.of("generationPrompt", "Saved prompt")), "jobs", java.util.List.of())));
        String id;
        try (var trace = GenerationInputRecorder.open(archive, 8L, null, null, null, "STAGE2", "stage2", Map.of())) {
            id = trace.id(); GenerationInputRecorder.submitted(Map.of("custom_materials", "黄昏逆光"));
            GenerationInputRecorder.response(Map.of("unmapped_metadata", Map.of("keep", true))); trace.complete(null);
        }
        var controller = new GenerationRecordsController(projects, service, archive);
        assertFalse(controller.export(8L, false).containsKey("generationRecords"));
        var full = controller.export(8L, true);
        assertFalse(full.containsKey("jobs")); assertEquals("Saved title", full.get("title"));
        assertTrue(full.toString().contains("unmapped_metadata"));
        assertFalse(controller.list(8L, null, "STAGE2").get(0).containsKey("response"));
        assertTrue(controller.read(8L, id).containsKey("response"));
        assertThrows(IllegalArgumentException.class, () -> controller.list(9L, null, null));
        assertThrows(IllegalArgumentException.class, () -> controller.read(8L, "../../other"));
    }
}
