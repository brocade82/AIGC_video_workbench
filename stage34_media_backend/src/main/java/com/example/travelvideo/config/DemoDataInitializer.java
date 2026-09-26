package com.example.travelvideo.config;

import com.example.travelvideo.entity.Project;
import com.example.travelvideo.entity.Storyboard;
import com.example.travelvideo.repository.ProjectRepository;
import com.example.travelvideo.repository.StoryboardRepository;
import com.example.travelvideo.service.DemoStoryboardService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 演示数据库首次启动时写入两条可立即编辑的分镜样例。
 */
@Component
@Profile("demo")
@Slf4j
public class DemoDataInitializer implements ApplicationRunner {

    private final ProjectRepository projectRepository;
    private final StoryboardRepository storyboardRepository;
    private final DemoStoryboardService demoStoryboardService;

    public DemoDataInitializer(ProjectRepository projectRepository,
                               StoryboardRepository storyboardRepository,
                               DemoStoryboardService demoStoryboardService) {
        this.projectRepository = projectRepository;
        this.storyboardRepository = storyboardRepository;
        this.demoStoryboardService = demoStoryboardService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (projectRepository.count() > 0) {
            return;
        }
        seed("杭州西湖自然风光 · 唯美抒情", "杭州", "西湖", "自然风光",
                "年轻人", "唯美抒情", "30s", "清晨薄雾中的苏堤与湖面");
        seed("丽水云和梯田 · 自然风光", "丽水", "云和梯田", "自然风光",
                "游客", "大气磅礴", "30s", "晨光下的云海与梯田层次");
        log.info("演示数据初始化完成");
    }

    private void seed(String title, String city, String scenic, String theme,
                      String audience, String style, String duration, String custom) {
        Project project = new Project();
        project.setTitle(title);
        project.setDestination(city);
        project.setCity(city);
        project.setScenicSpot(scenic);
        project.setTheme(theme);
        project.setTargetAudience(audience);
        project.setVideoStyle(style);
        project.setDuration(duration);
        project.setCustomMaterials(custom);
        project.setStatus("SCRIPT_READY");
        project.setDescription("阶段五演示项目：" + title);
        project.setSerialNo((int) projectRepository.count() + 1);
        project = projectRepository.save(project);

        List<Storyboard> shots = demoStoryboardService.generate(
                city, scenic, theme, audience, style, duration, custom);
        for (Storyboard shot : shots) {
            shot.setProject(project);
        }
        storyboardRepository.saveAll(shots);
    }
}
