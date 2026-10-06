# AIGC 文旅短视频工作台（阶段五整合版）

本目录把两个已有工程保留并串联，完成“阶段五：前端可视化工作台迭代 + 版权合规模块完善”：

- `ai文旅自动生成项目/`：阶段二源码基线，保留原生页面、文案分镜、检索及图片/文本上传功能
- `stage2_text_engine/`：工作台运行的阶段二，已同步上述基线并适配 Schema 2.1，包含 114 段文本 RAG、530 张 Pexels 图片向量索引、片头片尾、英文提示词、连续时间码及双语字幕
- `stage34_media_backend/`：原阶段三/四 Java Spring Boot 文生图、配音配乐、FFmpeg 合成工程（完整保留，并加入阶段五接口）
- `workbench_ui/`：阶段五可视化工作台（分镜预览/编辑、素材替换、成片预览下载、合规中心）
- `tools/ffmpeg.exe`：随项目提供的 FFmpeg，可离线合成演示 MP4

工作台前端已使用 **Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router** 重写，源码位于 `workbench_ui/`，生产构建由 Java 后端直接托管。

2026-10-03 已将新阶段二接入前端及阶段三四：生成参考素材上传、仅生成分镜、文旅资料检索、候选图选用、英文提示词编辑和片头片尾标题合成。使用及同步方法见 [阶段二替换说明](docs/STAGE2_REPLACEMENT.md)。

分镜工作台可查看内容策划和视频、配音、配乐的实际生成输入；原有 JSON 导出支持选择已保存版本或编辑草稿，并附带阶段二原始响应与生成记录。使用方法及阶段二交接说明见 [内容策划与实际生成输入](docs/CONTENT_PLAN_AND_GENERATION_RECORDS.md)。

“内容策划与文案”支持编辑、保存创作方向及完整文案，并按保存内容生成分镜。分镜长文本支持展开编辑；ComfyUI 高级参数默认沿用 24 FPS、20 步和随机种子，不提供当前工作流不存在的 CFG 设置。使用及接口说明见 [内容编辑与视频参数](docs/CONTENT_EDITING_AND_VIDEO_SETTINGS.md)。

背景音乐已接入阿里云 FunMusic 纯音乐 API，配置 `MUSIC_API_BASE_URL`、`MUSIC_API_KEY` 并开通百炼北京地域模型权限后可选。配置与使用方法见 [背景音乐模块说明](docs/背景音乐模块.md)。

背景音乐还可选择 VideoDB：在根目录 `.env` 填写 `VIDEODB_API_KEY`，重启阶段三四后在生成配置中选择「VideoDB 背景音乐」。配置及使用方法见 [VideoDB 配乐说明](docs/VIDEODB_BACKGROUND_MUSIC.md)。

音乐、视频和配音服务另有八个「待接入」展示项，`.env.example` 提供默认关闭的空配置模板；详情见 [媒体服务预留配置](docs/MEDIA_PROVIDER_PLACEHOLDERS.md)。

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
2. 点击“生成素材”等待画面和配音完成；默认无额外配乐，配置并选择 FunMusic 后会生成全片纯音乐；
3. 点击“合成成片”得到 MP4，并在“成片”页在线预览和下载；
4. 在“合规”页测试隐形水印嵌入/验证、文本安全检测并查看审计记录。

## 命令启动

需要 JDK 17+ 和 Maven。脚本会自动使用 `E:\Program Files\Java\jdk-17`（若存在）。

```powershell
cd D:\AIGC_TEST\AIGC_video_workbench_new_three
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
# 在项目根目录复制 .env.example 为 .env，填写 LLM_API_KEY 和所选图生视频服务的配置
cd stage34_media_backend
java -jar target\travel-video-backend-0.0.1-SNAPSHOT.jar
```

非 `demo` 模式默认使用 `workbench.media-mode=api`。系统优先使用分镜已选图片；未选择时按景区与分镜文本从本地浙江文旅 RAG 素材库检索并复制图片，然后按新建项目时选定的服务调用 MiniMax 开放平台 API 或云端 ComfyUI 图生视频。MiniMax 开放平台默认使用 768P、自适应比例。生成视频中的原生音轨不会进入最终成片，旁白继续使用 Edge TTS。

### MiniMax 图生视频配置

在 [MiniMax 国内开放平台](https://platform.minimax.cn/) 的“接口密钥”页面创建按量付费 API Key，并确保账户有可用余额。项目根目录 `.env` 填写：

```properties
MINIMAX_API_KEY=你的_API_Key
MINIMAX_API_BASE_URL=https://api.minimaxi.com
MINIMAX_VIDEO_MODEL=MiniMax-H3
MINIMAX_VIDEO_RESOLUTION=768P
```

国内平台的 Key 必须配 `https://api.minimaxi.com`；如果 Key 来自国际平台，则将地址改为 `https://api.minimax.io`。默认 `MiniMax-H3` 支持 `768P` 或 `2K`；如果改用 `MiniMax-H3-Max`，分辨率只能是 `480P` 或 `768P`。修改 `.env` 后需要重启 Java 后端。

本项目的实际调用顺序为：

```text
POST {MINIMAX_API_BASE_URL}/v2/video_generation
GET  {MINIMAX_API_BASE_URL}/v2/query/video_generation/{task_id}
GET  {task.content.url}
```

创建任务的 JSON 形式如下，程序会把本地首帧转成 Base64 Data URL：

```json
{
  "model": "MiniMax-H3",
  "content": [
    { "type": "text", "text": "镜头缓慢推进，画面真实流畅" },
    {
      "type": "image_url",
      "image_url": { "url": "data:image/png;base64,<图片的 Base64>" },
      "role": "first_frame"
    }
  ],
  "resolution": "768P",
  "duration": 5,
  "ratio": "adaptive"
}
```

首次启动会自动建表，详见 [docs/MySQL完整模式准备.md](docs/MySQL完整模式准备.md)。

### 云端自部署 ComfyUI 图生视频

工作台“视频生成服务”提供两个图生视频模型选项：“MiniMax 网页 API（图生视频）”使用上面的 MiniMax 开放平台密钥；“自部署模型（云端 ComfyUI）”调用你的云服务器上的 MiniMax H3 工作流。“图片合成（无模型）”是直接使用素材图片的演示选项，不调用图生视频模型。阶段二的文案与配图流程、阶段三四的 Edge TTS 配音和 FFmpeg 合成沿用现有流程。

云端选项使用项目内的 [H3 API 工作流](stage34_media_backend/src/main/resources/comfyui/minimax_h3_i2v_api.json)：上传分镜首帧、提交 `/prompt`、等待 `/history/{prompt_id}`，再从 `/view` 下载 MP4。工作流按本机 `E:\ComfyUI_windows_portable\ComfyUI\models` 中的模型文件名配置，实际计算在云端 ComfyUI 完成；本机无需启动 ComfyUI。云端还需具备相同的模型文件、节点和可运行工作流。

云端 ComfyUI 的地址确定后，在项目根目录 `.env` 中填写服务根地址（含实际端口），例如 `http://云服务器可访问地址:8188`：

```properties
COMFYUI_CLOUD_BASE_URL=http://云服务器可访问地址:8188
COMFYUI_CLOUD_API_KEY=
```

先从运行 Java 后端的电脑检查 `http://云服务器可访问地址:8188/system_stats` 能否访问，再重启 Java 后端。如果通过 SSH 隧道连接，可将云端 `8188` 转发到本机 `8189`，此时填写 `http://127.0.0.1:8189`；这个本机地址仅是通往云端的转发入口，不会使用本机模型。DBCLOUD 的管理页面地址不是 ComfyUI 服务地址。云端地址留空时，界面会禁用自部署模型选项。

若云端模型文件名或节点版本不同，请把云端可运行的 API 格式工作流导出到本机，并通过 `COMFYUI_WORKFLOW=file:///D:/path/to/workflow_api.json` 指定；工作流需保留动态输入节点 ID `114`（LoadImage）、`104`（MiniMaxH3ImageToVideo）、`15`（RandomNoise）和输出节点 ID `92`（SaveVideo）。修改 `.env` 后重启 Java 后端。

## 接入完整阶段二 RAG + LLM

完整链路默认会先调用阶段二 `http://127.0.0.1:8080`；非 `demo` 模式下阶段二不可用会直接报错。

```powershell
cd D:\AIGC_TEST\AIGC_video_workbench_new_three\stage2_text_engine
python -m venv .venv
.venv\Scripts\python -m pip install -r backend\requirements.txt
# LLM_API_KEY 从项目根目录 .env 自动加载
.venv\Scripts\python run.py
```

阶段二服务启动后，Java 工作台健康检查会显示“阶段二服务在线”。新建项目将改用 RAG + LLM 多智能体生成 Schema 2.0 分镜，并把每个镜头相似度最高的 Pexels 本地图片直接带入 Stage34。模型三段串行生成的默认等待上限为 10 分钟，可用 `WENLV_API_TIMEOUT_MS` 调整。

## 阶段五功能

- 生成配置：填写浙江文旅短视频需求后，自动生成分镜并合成 MP4
- 分镜工作台：时间线与镜头图片/视频预览、镜头级文案/旁白/画面描述编辑、生成当前分镜视频、更新成片。重做整套分镜方案移至“更多操作”，确认后覆盖手动编辑与选图。详见 [分镜视频更新说明](docs/STORYBOARD_VIDEO_UPDATE.md)。
- 素材替换：分镜可选用素材库中的上传、AI 生成和本地 RAG 图片，未审核图片也可选；界面区分未审核、已审核和受限，受限或文件缺失的素材不可选用。替换自动保存，审核状态保持原值；点击“重新生成当前分镜视频”使用已选图片生成这个镜头，然后点击“更新成片”复用其他有效片段并拼接。
- 高清合成：镜头主体与相邻转场分别处理，最终顺序拼接；限制本地 FFmpeg 线程和进程数，避免把多路 2K 视频放在同一个大型滤镜图中。详见 [内存控制与重新合成说明](docs/VIDEO_COMPOSITION_MEMORY.md)。
- 素材授权：新上传文件默认待审核；合规中心需审核令牌、真实凭证索引、权利人和使用范围才能标记授权。来源文字不能作为凭证。
- 版权水印：合规中心由后端统一生成和读取 PNG LSB 格式标记；仅检测格式不能证明权属。MP4 当前保存旁路水印清单，未嵌入不可见水印。
- 内容安全：后端在工作台项目、分镜及媒体生成入口拦截高风险文本和画面提示词；当前没有图像像素审核服务。
- 视频合成：修复音频采样率与时长对齐、修复 FFmpeg 子进程输出死锁，最终输出 1280x720 H.264 + AAC MP4，并生成水印清单
- 数据与预览：`/data/**` 提供生成素材静态访问，`/rag-assets/**` 提供浙江文旅及 Pexels 本地图片素材库

默认 MySQL 完整模式已切换为预期主链路：

```text
Vue 输入 → Stage2 文本 RAG+LLM 分镜 → Stage2 图片向量匹配 → Stage34 采用首选本地图片 → 所选 MiniMax API/云端 ComfyUI 图生视频 → Edge TTS → FFmpeg 合并配音/双语字幕 → Vue 成片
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
| POST | `/api/workbench/storyboards/{id}/asset` | 按素材 ID 替换为上传或 AI 图片，允许未审核素材，拒绝受限或缺失文件 |
| POST | `/api/workbench/storyboards/{id}/library-asset` | 按内置 RAG 图片相对路径或 URL 替换画面 |
| POST | `/api/workbench/storyboards/{id}/generate-video` | 使用已保存图片重生成当前镜头视频和所需配音，不重做分镜方案，不合成成片 |
| POST | `/api/workbench/storyboards/{id}/replacement` | 旧版直接上传替换已停用，返回 409；请先上传到素材库 |
| POST | `/api/workbench/projects/{id}/generate-media` | 素材生成（本地图片检索 + 所选图生视频服务 + Edge 配音） |
| POST | `/api/workbench/projects/{id}/render` | FFmpeg 合成 MP4 |
| GET | `/api/workbench/jobs/{id}` | 查询任务 |
| GET | `/api/workbench/library/images` | RAG 图片素材库 |
| POST | `/api/assets` | 上传素材并登记来源，新素材默认待审核 |
| PUT | `/api/assets/{id}/license` | 提交审核令牌、授权凭证和状态 |
| GET | `/api/compliance/summary` | 合规记录统计 |
| POST | `/api/compliance/watermark/embed` | 水印嵌入 |
| POST | `/api/compliance/watermark/verify` | 水印验证 |
| POST | `/api/compliance/safety/text` | 文本安全检测 |

阶段二原有 `/api/generate`、`/api/options` 等接口仍保留在 `stage2_text_engine`。

### 素材审核配置

在项目根目录 `.env` 中填写 `WORKBENCH_REVIEW_TOKEN`，重启阶段三四后端。合规中心审核时输入该令牌；页面只在本次提交时保存在内存，不会写入浏览器存储。令牌留空时，后端拒绝所有授权状态修改。管理员需核验原始授权文件后，填写可回查的凭证编号、权利人和使用范围。既有 `LIC-BE-*` 凭证是旧逻辑生成的占位编号，应人工复核；本次不会自动修改旧素材状态，旧项目生成仍可沿用，新项目选材会拒绝此类占位凭证。当前令牌只提供单一审核权限，不等同于账号登录或角色权限系统。
