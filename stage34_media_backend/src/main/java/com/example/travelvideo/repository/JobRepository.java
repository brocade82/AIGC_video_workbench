package com.example.travelvideo.repository;

import com.example.travelvideo.entity.Job;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobRepository
        extends JpaRepository<Job, Long> {

    /**
     * 根据项目ID和任务类型查找任务
     */
    List<Job> findByProjectIdAndJobType(Long projectId, String jobType);

    /**
     * 查找指定项目、任务类型和状态的最新任务
     */
    Job findFirstByProjectIdAndJobTypeAndStatusOrderByIdDesc(Long projectId, String jobType, String status);

    List<Job> findByProjectIdOrderByIdDesc(Long projectId);

    Job findFirstByProjectIdOrderByIdDesc(Long projectId);

    boolean existsByProjectIdAndStatusIn(Long projectId, List<String> statuses);
}
