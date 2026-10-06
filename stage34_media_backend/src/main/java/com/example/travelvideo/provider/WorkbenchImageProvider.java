package com.example.travelvideo.provider;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public interface WorkbenchImageProvider {
    record Settings(int steps, double cfg, double denoise, String sampler, String scheduler,
                    String fitMode, String refImageSize, boolean optimizePrompt, String optimizerLanguage) {
        public static Settings defaults() { return new Settings(30, 1, 1, "euler", "simple", "填充", "自动", true, "自动"); }
    }
    record Request(String prompt, String negativePrompt, int width, int height, long seed,
                   String mode, List<Path> referenceImages, Path mask, Settings settings) {
        public Request(String prompt, String negativePrompt, int width, int height, long seed) {
            this(prompt, negativePrompt, width, height, seed, "text-to-image", List.of(), null, Settings.defaults());
        }
    }
    String id();
    String label();
    boolean isConfigured();
    default boolean supportsImageEditing() { return false; }
    default Map<String, Object> options() { return Map.of(); }
    /** 恢复已有 prompt_id 时只等待和下载，不再次提交云端生成请求。 */
    void generate(Request request, Path output, String resumePromptId, Consumer<String> submitted) throws Exception;
}
