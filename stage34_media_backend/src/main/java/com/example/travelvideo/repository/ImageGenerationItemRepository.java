package com.example.travelvideo.repository;
import com.example.travelvideo.entity.ImageGenerationItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ImageGenerationItemRepository extends JpaRepository<ImageGenerationItem, Long> {
    List<ImageGenerationItem> findByJobIdOrderByImageNo(Long jobId);
}
