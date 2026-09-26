import argparse
import asyncio
import sys

import edge_tts


async def generate(text: str, output: str, voice: str, rate: str, pitch: str) -> None:
    communicate = edge_tts.Communicate(text, voice, rate=rate, pitch=pitch)
    await communicate.save(output)
    print(f"SUCCESS:{output}", flush=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Free Edge TTS voice generation")
    parser.add_argument("--text-file", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--voice", default="zh-CN-XiaoxiaoNeural")
    parser.add_argument("--rate", default="+0%")
    parser.add_argument("--pitch", default="+0Hz")
    args = parser.parse_args()

    try:
        with open(args.text_file, "r", encoding="utf-8") as f:
            text = f.read().strip()
        if not text:
            print("EMPTY_TEXT", flush=True)
            return 0
        asyncio.run(generate(text, args.output, args.voice, args.rate, args.pitch))
        return 0
    except Exception as exc:
        print(f"ERROR:{exc}", flush=True)
        return 1


if __name__ == "__main__":
    sys.exit(main())
