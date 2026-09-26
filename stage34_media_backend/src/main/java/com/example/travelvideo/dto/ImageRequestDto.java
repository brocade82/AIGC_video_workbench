package com.example.travelvideo.dto;

import lombok.Data;
import java.util.List;

/**
 * 图片生成请求 DTO
 * 支持单张和批量文生图
 */
@Data
public class ImageRequestDto {
    /** 单张生成时的提示词（与 prompts 二选一） */
    private String prompt;

    /** 批量生成时的提示词列表（与 prompt 二选一） */
    private List<String> prompts;

    /** 批量生成数量（当 prompt 有值但 prompts 为空时生效，默认 1） */
    private int count = 1;

    /** 图片风格（可选，如 "写实"、"水彩"、"油画"、"二次元"） */
    private String style;

    /** 输出目录（可选，默认自动生成） */
    private String outputDir;
}