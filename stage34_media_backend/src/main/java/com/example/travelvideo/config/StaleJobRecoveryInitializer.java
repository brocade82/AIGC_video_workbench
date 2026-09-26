package com.example.travelvideo.config;

import com.example.travelvideo.entity.Job;
import com.example.travelvideo.repository.JobRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 异步媒体任务无法跨后端进程恢复。启动时将上次进程遗留的活动任务标记为失败，
 * 避免前端永久轮询不存在的工作线程。
 */
@Component
@Slf4j
public class StaleJobRecoveryInitializer implements ApplicationRunner {

    private static final Set<String> ACTIVE_STATUSES = Set.of("RUNNING", "QUEUED", "PENDING");

    private final JobRepository jobRepository;

    public StaleJobRecoveryInitializer(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<Job> staleJobs = jobRepository.findAll().stream()
                .filter(job -> job.getStatus() != null)
                .filter(job -> ACTIVE_STATUSES.contains(job.getStatus().toUpperCase()))
                .toList();
        if (staleJobs.isEmpty()) {
            return;
        }

        for (Job job : staleJobs) {
            job.setStatus("FAILED");
            job.setMessage("后端曾重启，任务已中断，请重新生成");
            job.setErrorMessage("后端进程重启导致异步任务中断");
        }
        jobRepository.saveAll(staleJobs);
        log.warn("已清理 {} 个后端重启前遗留的活动任务", staleJobs.size());
    }
}
