"""
浙江文旅AI自动生成系统 — 一键启动脚本

用法：
    # 仅启动后端 API 服务
    python run.py

    # 重建向量库后启动
    python run.py --rebuild

    # 指定端口
    python run.py --port 8080
"""
import os
import sys
import argparse
import subprocess
from pathlib import Path

PROJECT_ROOT = os.path.dirname(os.path.abspath(__file__))
os.chdir(PROJECT_ROOT)
sys.path.insert(0, PROJECT_ROOT)
from backend.config import LLM_CONFIG
from backend.service_guard import stage2_service_guard, Stage2AlreadyRunning
from backend.progress_logging import uvicorn_log_config


def configure_console():
    # 启动器重定向或 Windows 终端下，中文输出也立即可见；子进程沿用 UTF-8。
    os.environ['PYTHONUTF8'] = '1'
    os.environ['PYTHONUNBUFFERED'] = '1'
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, 'reconfigure'):
            stream.reconfigure(encoding='utf-8', errors='replace', line_buffering=True)


def check_env():
    """检查环境配置"""
    issues = []

    # 检查 LLM API Key
    api_key = LLM_CONFIG["api_key"]
    if not api_key or api_key == "your-api-key-here":
        issues.append(
            "⚠️  LLM_API_KEY 未设置！\n"
            "   请设置环境变量，例如：\n"
            '   Windows CMD:  set LLM_API_KEY=your-key\n'
            '   Windows PS:   $env:LLM_API_KEY="your-key"\n'
            '   Linux/Mac:    export LLM_API_KEY=your-key\n'
            "   DeepSeek 用户可在 https://platform.deepseek.com 获取 API Key"
        )

    # 检查向量库
    chroma_db = os.path.join(PROJECT_ROOT, "zj_wenlv_rag", "chroma_db")
    if not os.path.exists(os.path.join(chroma_db, "embeddings.npy")):
        issues.append(
            "⚠️  向量库索引不存在，请先运行：\n"
            "   python zj_wenlv_rag/build_vector_db.py"
        )

    return issues


def rebuild_db():
    """重建向量库"""
    print("=" * 60)
    print("  重建向量数据库...")
    print("=" * 60)
    os.chdir(os.path.join(PROJECT_ROOT, "zj_wenlv_rag"))
    result = subprocess.run([sys.executable, "build_vector_db.py"], check=False)
    os.chdir(PROJECT_ROOT)
    if result.returncode != 0:
        print("[ERROR] 向量库构建失败")
        sys.exit(1)
    print("[OK] 向量库构建完成\n")


def main():
    parser = argparse.ArgumentParser(description="浙江文旅AI自动生成系统")
    parser.add_argument("--port", type=int, default=8080, help="服务端口 (默认8080)")
    parser.add_argument("--host", default="0.0.0.0", help="绑定地址")
    parser.add_argument("--rebuild", action="store_true", help="启动前重建向量库")
    reload_args = parser.add_mutually_exclusive_group()
    reload_args.add_argument("--reload", action="store_true", help="开发模式：启用热重载")
    reload_args.add_argument("--no-reload", action="store_true", help="禁用热重载（默认，兼容一键启动）")
    args = parser.parse_args()

    print("=" * 60)
    print("  浙江文旅AI自动生成系统 v1.0")
    print("  RAG + LLM 多智能体 · 视频文案分镜生成")
    print("=" * 60)
    print()

    # 环境检查
    issues = check_env()
    if issues:
        for issue in issues:
            print(issue)
            print()
        if any("API_KEY" in i for i in issues):
            print("⚠️  系统将以演示模式启动（生成功能需配置API Key后可用）\n")

    # 重建向量库
    if args.rebuild:
        rebuild_db()

    # 启动服务
    print(f"  启动服务: http://{args.host}:{args.port}")
    print(f"  API 文档: http://{args.host}:{args.port}/docs")
    print(f"  前端页面: http://{args.host}:{args.port}/")
    print('  实时进度: 当前窗口（收到请求后显示步骤、等待、重试与完成）')
    print('  日志副本: ' + str(Path(PROJECT_ROOT).parent / 'logs' / 'stage2.progress.log'))
    print('  运行模式: ' + ('开发热重载' if args.reload else '稳定运行（不因文件修改重启）'))
    print("=" * 60)
    print()

    import uvicorn
    try:
        with stage2_service_guard(args.host, args.port, Path(PROJECT_ROOT).parent / 'logs' / 'stage2-runtime'):
            uvicorn.run(
                "backend.main:app",
                host=args.host,
                port=args.port,
                reload=args.reload,
                log_level='info',
                access_log=True,
                log_config=uvicorn_log_config(),
            )
    except Stage2AlreadyRunning as error:
        print('[启动失败] ' + str(error), file=sys.stderr, flush=True)
        sys.exit(1)


if __name__ == "__main__":
    configure_console()
    main()
