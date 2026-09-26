package com.example.travelvideo.dto;

import lombok.Data;
import java.util.List;

/**
 * 图片生成响应 DTO
 */
@Data
public class ImageResponseDto {
    /** 生成的图片文件路径列表 */
    private List<String> images;

    /** 请求数量 */
    private int totalCount;

    /** 成功生成数量 */
    private int successCount;

    /** 错误信息（按顺序对应每张图） */
    private List<String> errors;
}