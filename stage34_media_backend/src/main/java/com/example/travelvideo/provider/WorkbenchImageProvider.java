package com.example.travelvideo.provider;

import java.nio.file.Path;
import java.util.function.Consumer;

public interface WorkbenchImageProvider {
    record Request(String prompt, String negativePrompt, int width, int height, long seed) {}
    String id();
    String label();
    boolean isConfigured();
    /** 恢复已有 prompt_id 时只等待和下载，不再次提交云端生成请求。 */
    void generate(Request request, Path output, String resumePromptId, Consumer<String> submitted) throws Exception;
}
