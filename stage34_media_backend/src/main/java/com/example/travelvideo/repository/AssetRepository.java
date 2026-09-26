package com.example.travelvideo.repository;

import com.example.travelvideo.entity.Asset;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AssetRepository extends JpaRepository<Asset, Long> {
    List<Asset> findByLicenseStatusOrderByUploadedAtDesc(String status);
}
