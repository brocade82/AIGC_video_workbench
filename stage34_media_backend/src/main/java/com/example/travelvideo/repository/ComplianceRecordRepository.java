package com.example.travelvideo.repository;

import com.example.travelvideo.entity.ComplianceRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ComplianceRecordRepository extends JpaRepository<ComplianceRecord, Long> {
    List<ComplianceRecord> findTop30ByOrderByIdDesc();
    List<ComplianceRecord> findByProjectIdOrderByIdDesc(Long projectId);
    long countByRecordType(String recordType);
}
