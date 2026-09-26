package com.example.travelvideo.dto;

import lombok.Data;

import java.util.List;

/**
 * 项目A（浙江文旅AI生成系统）的可选项列表响应DTO
 * 对应项目A /api/options 接口返回
 */
@Data
public class OptionsResponseDto {

    private Integer code;
    private OptionsDataDto data;

    @Data
    public static class OptionsDataDto {
        private List<String> cities;
        private List<String> scenicSpots;
        private List<String> themes;
        private List<String> targetAudiences;
        private List<String> videoStyles;
        private List<String> durations;
    }
}