"""
MusicGen 本地音乐生成脚本

通过 transformers 库调用 Facebook MusicGen 模型生成 AI 音乐。
由 Java 后端通过 ProcessBuilder 调用。

Usage:
    python musicgen_generate.py --prompt "calm piano music" --output output.wav --duration 15

Args:
    --prompt: 音乐描述文本
    --output: 输出 WAV 文件路径
    --duration: 生成时长（秒），最大 15 秒
"""

import argparse
import sys
import os
import warnings
import traceback

# 过滤 Hugging Face 的非关键警告
warnings.filterwarnings("ignore", category=FutureWarning)
warnings.filterwarnings("ignore", category=UserWarning)

# 禁用 tokenizers 并行以避免分叉问题
os.environ["TOKENIZERS_PARALLELISM"] = "false"


def generate_music(prompt: str, output_path: str, duration: int = 10):
    """
    使用 MusicGen 模型生成音乐并保存到文件

    Args:
        prompt: 音乐描述
        output_path: 输出文件路径
        duration: 生成时长（秒）
    """
    import torch
    import scipy.io.wavfile
    from transformers import pipeline

    # 检查是否有 CUDA
    device = "cuda:0" if torch.cuda.is_available() else "cpu"
    print(f"Using device: {device}", flush=True)

    if torch.cuda.is_available():
        print(f"GPU: {torch.cuda.get_device_name(0)}", flush=True)

    # 初始化 MusicGen pipeline
    # 使用 musicgen-small 模型（约 1.2B 参数）
    print(f"Loading MusicGen model (musicgen-small)...", flush=True)
    print(f"Prompt: {prompt}", flush=True)
    print(f"Duration: {duration}s", flush=True)
    print(f"Output: {output_path}", flush=True)

    try:
        # 创建 text-to-audio pipeline
        synthesiser = pipeline(
            "text-to-audio",
            model="facebook/musicgen-small",
            device=device,
        )

        print(f"Model loaded, generating music...", flush=True)

        # 生成音乐
        # forward_params: do_sample=True 使输出更丰富
        music = synthesiser(
            prompt,
            forward_params={"do_sample": True, "max_new_tokens": int(duration * 50)},
        )

        print(f"Generation complete, saving...", flush=True)

        # 获取音频数据
        audio_data = music["audio"]
        sampling_rate = music["sampling_rate"]

        # 确保输出目录存在
        output_dir = os.path.dirname(output_path)
        if output_dir and not os.path.exists(output_dir):
            os.makedirs(output_dir, exist_ok=True)

        # 保存为 WAV 文件
        scipy.io.wavfile.write(output_path, rate=sampling_rate, data=audio_data)

        # 验证文件
        file_size = os.path.getsize(output_path)
        print(f"SUCCESS: {output_path} ({file_size} bytes, {sampling_rate}Hz)", flush=True)

    except Exception as e:
        print(f"ERROR: {str(e)}", flush=True)
        print(traceback.format_exc(), flush=True)
        sys.exit(1)


def main():
    parser = argparse.ArgumentParser(description="MusicGen AI 音乐生成")
    parser.add_argument("--prompt", type=str, required=True, help="音乐描述文本")
    parser.add_argument("--output", type=str, required=True, help="输出 WAV 文件路径")
    parser.add_argument("--duration", type=int, default=10, help="生成时长（秒），默认 10，最大 15")

    args = parser.parse_args()

    # MusicGen 免费 demo 限制最长 15 秒
    duration = min(args.duration, 15)

    generate_music(
        prompt=args.prompt,
        output_path=args.output,
        duration=duration,
    )


if __name__ == "__main__":
    main()