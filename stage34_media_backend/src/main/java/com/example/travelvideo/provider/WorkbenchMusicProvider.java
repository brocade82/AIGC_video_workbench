package com.example.travelvideo.provider;

import java.nio.file.Path;

/**
 * 工作台背景音乐平台适配器。实现类负责认证、异步轮询、下载及转码，
 * 最终必须把可解码的 WAV 音频写入 outputPath。
 */
public interface WorkbenchMusicProvider {
    String id();

    String label();

    boolean isConfigured();

    void generate(String prompt, int durationSeconds, Path outputPath) throws Exception;
}
