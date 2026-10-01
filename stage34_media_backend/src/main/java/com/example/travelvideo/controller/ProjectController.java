package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.service.WorkbenchThemePolicy;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects")
@CrossOrigin
public class ProjectController {

    private final ProjectRepository projectRepository;

    public ProjectController(
            ProjectRepository projectRepository
    ) {
        this.projectRepository = projectRepository;
    }

    @PostMapping
    public Project create(
            @RequestBody Project project
    ) {

        project.setTheme(WorkbenchThemePolicy.requireGeneratable(project.getTheme()));
        project.setStatus("CREATED");

        return projectRepository.save(project);
    }

    @GetMapping("/{id}")
    public Project get(
            @PathVariable Long id
    ) {

        return projectRepository.findById(id)
                .orElseThrow(
                        () -> new RuntimeException(
                                "项目不存在"
                        )
                );
    }
}
