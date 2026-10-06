package com.example.travelvideo.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.LocalDateTime;

@Entity @Table(name = "image_generation_jobs") @Getter @Setter
public class ImageGenerationJob {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private String provider;
    private String model;
    private String mode;
    @Column(columnDefinition = "TEXT") private String referenceImageIds;
    private String maskImageId;
    private Integer steps;
    private Double cfg;
    private Double denoise;
    private String sampler;
    private String scheduler;
    private String fitMode;
    private String refImageSize;
    private Boolean optimizePrompt;
    private String optimizerLanguage;
    @Column(columnDefinition = "TEXT") private String prompt;
    @Column(columnDefinition = "TEXT") private String negativePrompt;
    private Integer width;
    private Integer height;
    private Integer total;
    private Integer completed = 0;
    private Integer failed = 0;
    private Integer currentImage;
    private String status;
    @Column(columnDefinition = "TEXT") private String message;
    private LocalDateTime createdAt = LocalDateTime.now();
}
