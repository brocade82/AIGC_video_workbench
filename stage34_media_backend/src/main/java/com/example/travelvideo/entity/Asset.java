package com.example.travelvideo.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "assets")
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;
    private String type;
    private String filePath;
    private Long sizeBytes;

    /** AUTHORIZED / PENDING / BLOCKED */
    private String licenseStatus;
    private String source;
    private String owner;
    private String scope;
    private String proof;
    private LocalDateTime uploadedAt;
    /** REAL / AI / UNKNOWN，独立于授权状态；旧记录为空时视为来源待确认。 */
    private String imageOrigin;
    /** upload / generated / web */
    private String sourceType;
    @Column(columnDefinition = "TEXT")
    private String description;
    @Column(columnDefinition = "TEXT") private String sourceUrl;
    private String generationProvider;
    private String generationModel;
    private Long generationJobId;
    private Long generationSeed;
    private Integer width;
    private Integer height;
    /** PENDING / INDEXED / FAILED */
    private String indexStatus;
    @Column(columnDefinition = "TEXT")
    private String indexError;

    @PrePersist
    public void prePersist() {
        if (uploadedAt == null) {
            uploadedAt = LocalDateTime.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getLicenseStatus() { return licenseStatus; }
    public void setLicenseStatus(String licenseStatus) { this.licenseStatus = licenseStatus; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getProof() { return proof; }
    public void setProof(String proof) { this.proof = proof; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
    public void setUploadedAt(LocalDateTime uploadedAt) { this.uploadedAt = uploadedAt; }
    public String getImageOrigin() { return imageOrigin; }
    public void setImageOrigin(String value) { imageOrigin = value; }
    public String getSourceType() { return sourceType; }
    public void setSourceType(String value) { sourceType = value; }
    public String getDescription() { return description; }
    public void setDescription(String value) { description = value; }
    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String value) { sourceUrl = value; }
    public String getGenerationProvider() { return generationProvider; }
    public void setGenerationProvider(String value) { generationProvider = value; }
    public String getGenerationModel() { return generationModel; }
    public void setGenerationModel(String value) { generationModel = value; }
    public Long getGenerationJobId() { return generationJobId; }
    public void setGenerationJobId(Long value) { generationJobId = value; }
    public Long getGenerationSeed() { return generationSeed; }
    public void setGenerationSeed(Long value) { generationSeed = value; }
    public Integer getWidth() { return width; }
    public void setWidth(Integer value) { width = value; }
    public Integer getHeight() { return height; }
    public void setHeight(Integer value) { height = value; }
    public String getIndexStatus() { return indexStatus; }
    public void setIndexStatus(String value) { indexStatus = value; }
    public String getIndexError() { return indexError; }
    public void setIndexError(String value) { indexError = value; }
}
