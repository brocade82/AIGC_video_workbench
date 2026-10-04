package com.example.travelvideo.repository;

import com.example.travelvideo.entity.Storyboard;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StoryboardRepository extends JpaRepository<Storyboard, Long> {

    List<Storyboard> findByProjectIdOrderBySceneNo(Long projectId);
    long countByProjectId(Long projectId);
    boolean existsBySourceAssetKey(String sourceAssetKey);
}
