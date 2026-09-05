# AIGC 文旅短视频工作台（阶段五整合版）

本目录把两个已有工程保留并串联，完成“阶段五：前端可视化工作台迭代 + 版权合规模块完善”：

- `stage2_text_engine/`：原阶段二 Python RAG + LLM 文案分镜工程（完整保留）
- `stage34_media_backend/`：原阶段三/四 Java Spring Boot 文生图、配音配乐、FFmpeg 合成工程（完整保留，并加入阶段五接口）
- `workbench_ui/`：阶段五可视化工作台（分镜预览/编辑、素材替换、成片预览下载、合规中心）
- `tools/ffmpeg.exe`：随项目提供的 FFmpeg，可离线合成演示 MP4

工作台前端已使用 **Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router** 重写，源码位于 `workbench_ui/`，生产构建由 Java 后端直接托管。

```bash
cd workbench_ui
pnpm install
pnpm dev      # 开发模式 http://127.0.0.1:5173，/api 代理到 8081
pnpm build    # 产物写入 workbench_ui/dist，Java 8081 直接访问
```

## 快速体验

当前开发机可直接访问：

```text
http://127.0.0.1:8081
```

后端以 `demo` profile 启动，使用 H2 文件数据库和本地演示生成器。页面内置杭州西湖、丽水云和梯田两个样例，可直接：

1. 进入“分镜工作台”编辑旁白、画面描述、字幕、景别、时长；
2. 点击“生成素材”等待画面/配音/配乐完成；
3. 点击“合成成片”得到 MP4，并在“成片”页在线预览和下载；
4. 在“合规”页测试隐形水印嵌入/验证、文本安全检测并查看审计记录。

## 命令启动

需要 JDK 17+ 和 Maven。脚本会自动使用 `E:\Program Files\Java\jdk-17`（若存在）。

```powershell
cd D:\AIGC_TEST\AIGC_video_workbench_new
powershell -ExecutionPolicy Bypass -File .\scripts\run-demo.ps1
```

浏览器打开 `http://127.0.0.1:8081`。

## MySQL 完整模式

本机已经完成 MySQL 准备，可直接不带 `demo` profile 启动：

```text
数据库：travel_video
账号：travel_video
密码：travel_video_2026
端口：3306
```

```powershell
cd stage34_media_backend
java -jar target\travel-video-backend-0.0.1-SNAPSHOT.jar
```

首次启动会自动建表，详见 [docs/MySQL完整模式准备.md](docs/MySQL完整模式准备.md)。

## 接入完整阶段二 RAG + LLM

完整链路默认会先调用阶段二 `http://127.0.0.1:8080`；阶段二不可用时工作台自动使用本地演示分镜，保证演示可跑。

```powershell
cd D:\AIGC_TEST\AIGC_video_workbench_new\stage2_text_engine
python -m venv .venv
.venv\Scripts\python -m pip install -r backend\requirements.txt
$env:LLM_API_KEY="你的DeepSeek/OpenAI兼容Key"
.venv\Scripts\python run.py
```

阶段二服务启动后，Java 工作台健康检查会显示“阶段二服务在线”，新建项目将改用 RAG + LLM 多智能体生成真实分镜。

## 阶段五功能

- 生成类型选择：可在“短视频”和“宣传海报”之间切换；海报输出 1080x1440 PNG 并写入隐形水印
- 分镜工作台：时间线在线预览、镜头级文案/旁白/字幕/画面描述手动编辑、镜头前后移、重新生成分镜
- 素材替换：打开浙江文旅 RAG 图片素材库，选择后复制到项目并更新镜头
- 素材授权：上传文件自动执行授权校验，官方渠道授权、无凭证进入待审核、侵权/受限素材直接拦截
- 版权水印：AI 画面生成后自动写入 LSB 隐形溯源水印；合规页支持手动嵌入与验证
- 内容安全：文本敏感词、画面提示词结构化检测，风险级别与处理建议联动展示
- 视频合成：修复音频采样率与时长对齐、修复 FFmpeg 子进程输出死锁，最终输出 1280x720 H.264 + AAC MP4，并生成水印清单
- 数据与预览：`/data/**` 提供生成素材静态访问，`/rag-assets/**` 提供浙江文旅 RAG 图片素材库

默认 MySQL 完整模式已切换为预期主链路：

```text
Vue 输入 → Stage2 RAG+LLM 文案分镜 → Stage34 百度文生图/TTS/MusicGen → FFmpeg → Vue 成片
```

Stage2 不可用时完整模式会明确报错，不再静默使用本地演示分镜；只有 `demo` profile 才允许本地演示兜底。

## 主要 API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/workbench/projects` | 创建项目并生成分镜 |
| GET | `/api/workbench/projects` | 项目列表 |
| GET | `/api/workbench/projects/{id}` | 项目/分镜/任务/合规详情 |
| PUT | `/api/workbench/projects/{id}/storyboards` | 保存分镜顺序与编辑 |
| PUT | `/api/workbench/storyboards/{id}` | 保存单个镜头 |
| POST | `/api/workbench/projects/{id}/generate-media` | 本地素材生成（画面+配音+配乐+水印） |
| POST | `/api/workbench/projects/{id}/render` | FFmpeg 合成 MP4 |
| GET | `/api/workbench/jobs/{id}` | 查询任务 |
| GET | `/api/workbench/library/images` | RAG 图片素材库 |
| POST | `/api/assets` | 素材上传与授权校验 |
| POST | `/api/compliance/watermark/embed` | 水印嵌入 |
| POST | `/api/compliance/watermark/verify` | 水印验证 |
| POST | `/api/compliance/safety/text` | 文本安全检测 |

阶段二原有 `/api/generate`、`/api/options` 等接口仍保留在 `stage2_text_engine`。
