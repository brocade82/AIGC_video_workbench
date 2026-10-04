package com.example.travelvideo.repository;
import com.example.travelvideo.entity.ImageGenerationJob;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ImageGenerationJobRepository extends JpaRepository<ImageGenerationJob, Long> {
    List<ImageGenerationJob> findTop30ByOrderByIdDesc();
}
