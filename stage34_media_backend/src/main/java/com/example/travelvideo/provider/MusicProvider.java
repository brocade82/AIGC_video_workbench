package com.example.travelvideo.provider;

/**
 * AI音乐生成提供者接口
 * 负责生成背景音乐
 */
public interface MusicProvider {

    /**
     * 生成背景音乐
     *
     * @param emotion 音乐情感风格
     * @param duration 音乐时长（秒）
     * @param outputPath 输出文件路径
     * @return 生成的音乐文件路径
     * @throws Exception 音乐生成失败
     */
    String generateMusic(String emotion, double duration, String outputPath) throws Exception;
}