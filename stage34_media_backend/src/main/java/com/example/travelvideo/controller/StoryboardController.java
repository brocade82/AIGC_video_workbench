package com.example.travelvideo.controller;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;

import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
@CrossOrigin
public class StoryboardController {

    private final ProjectRepository projectRepository;

    private final StoryboardRepository storyboardRepository;

    public StoryboardController(
            ProjectRepository projectRepository,
            StoryboardRepository storyboardRepository
    ) {

        this.projectRepository =
                projectRepository;

        this.storyboardRepository =
                storyboardRepository;
    }

    /**
     * 创建项目分镜
     *
     * POST
     * /api/projects/{projectId}/storyboards
     */
    @PostMapping("/{projectId}/storyboards")
    public List<Storyboard> createScenes(
            @PathVariable Long projectId,
            @RequestBody List<Storyboard> scenes
    ) {

        Project project =
                projectRepository
                        .findById(projectId)
                        .orElseThrow(
                                () -> new RuntimeException(
                                        "项目不存在"
                                )
                        );

        for (Storyboard scene : scenes) {

            scene.setProject(project);

            if (scene.getDuration() == null) {
                scene.setDuration(5);
            }
        }

        return storyboardRepository.saveAll(scenes);
    }

    /**
     * 查询项目全部分镜
     *
     * GET
     * /api/projects/{projectId}/storyboards
     */
    @GetMapping("/{projectId}/storyboards")
    public List<Storyboard> list(
            @PathVariable Long projectId
    ) {

        projectRepository
                .findById(projectId)
                .orElseThrow(
                        () -> new RuntimeException(
                                "项目不存在"
                        )
                );

        return storyboardRepository
                .findByProjectIdOrderBySceneNo(
                        projectId
                );
    }
}