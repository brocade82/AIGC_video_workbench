package com.example.travelvideo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity @Table(name = "image_generation_items", uniqueConstraints = @UniqueConstraint(columnNames = {"job_id", "image_no"}))
@Getter @Setter
public class ImageGenerationItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "job_id") private Long jobId;
    @Column(name = "image_no") private Integer imageNo;
    private Long seed;
    private String status = "PENDING";
    private String remotePromptId;
    private Long assetId;
    @Column(columnDefinition = "TEXT") private String errorMessage;
}
