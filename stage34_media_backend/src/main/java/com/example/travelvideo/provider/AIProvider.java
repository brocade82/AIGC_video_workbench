package com.example.travelvideo.provider;

/**
 * AI Provider 统一接口
 */
public interface AIProvider {

    /**
     * 根据提示词生成文本
     *
     * @param prompt 提示词
     * @return AI 生成的文本
     */
    String generateText(String prompt);
}