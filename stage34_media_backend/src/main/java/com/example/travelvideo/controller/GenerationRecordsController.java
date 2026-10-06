package com.example.travelvideo.controller;

import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.service.GenerationArchiveService;
import com.example.travelvideo.service.WorkbenchProjectService;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/workbench/projects/{projectId}")
public class GenerationRecordsController {
    private final ProjectRepository projects;
    private final WorkbenchProjectService projectService;
    private final GenerationArchiveService archive;

    public GenerationRecordsController(ProjectRepository projects, WorkbenchProjectService projectService,
                                       GenerationArchiveService archive) {
        this.projects = projects; this.projectService = projectService; this.archive = archive;
    }

    private void requireProject(Long id) {
        if (!projects.existsById(id)) throw new IllegalArgumentException("项目不存在");
    }

    @GetMapping("/generation-records")
    public List<Map<String, Object>> list(@PathVariable Long projectId,
            @RequestParam(required = false) Long storyboardId, @RequestParam(required = false) String kind) {
        requireProject(projectId);
        return archive.list(projectId, storyboardId, kind, false);
    }

    @GetMapping("/generation-records/{recordId}")
    public Map<String, Object> read(@PathVariable Long projectId, @PathVariable String recordId) {
        requireProject(projectId);
        return archive.read(projectId, recordId);
    }

    @GetMapping("/export-data")
    public Map<String, Object> export(@PathVariable Long projectId,
                                     @RequestParam(defaultValue = "false") boolean includeRecords) {
        requireProject(projectId);
        Map<String, Object> detail = projectService.projectDetail(projectId);
        detail.remove("jobs");
        if (includeRecords) detail.put("generationRecords", archive.list(projectId, null, null, true));
        return detail;
    }
}
