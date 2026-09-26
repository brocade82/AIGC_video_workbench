# AIGC 文旅短视频工作台（阶段五整合版）

本目录把两个已有工程保留并串联，完成“阶段五：前端可视化工作台迭代 + 版权合规模块完善”：

- `stage2_text_engine/`：已替换为阶段二新版成果，包含 114 段文本 RAG 索引、530 张 Pexels 图片向量索引、逐镜头 Schema 2.0 与候选配图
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
# 在项目根目录复制 .env.example 为 .env，填写 LLM_API_KEY 和 MINIMAX_API_KEY
cd stage34_media_backend
java -jar target\travel-video-backend-0.0.1-SNAPSHOT.jar
```

非 `demo` 模式默认使用 `workbench.media-mode=api`。系统优先使用分镜已选图片；未选择时按景区与分镜文本从本地浙江文旅 RAG 素材库检索并复制图片，然后调用 MiniMax H3 V2 首帧生视频 API（默认 768P、自适应比例）。生成视频中的原生音轨不会进入最终成片，旁白继续使用 Edge TTS。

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
- 分镜工作台：时间线在线预览、镜头级文案/旁白/字幕/画面描述手动编辑、镜头前后移、重新生成分镜
- 素材替换：打开浙江文旅 RAG 图片素材库，选择后复制到项目并更新镜头
- 素材授权：上传文件自动执行授权校验，官方渠道授权、无凭证进入待审核、侵权/受限素材直接拦截
- 版权水印：AI 画面生成后自动写入 LSB 隐形溯源水印；合规页支持手动嵌入与验证
- 内容安全：文本敏感词、画面提示词结构化检测，风险级别与处理建议联动展示
- 视频合成：修复音频采样率与时长对齐、修复 FFmpeg 子进程输出死锁，最终输出 1280x720 H.264 + AAC MP4，并生成水印清单
- 数据与预览：`/data/**` 提供生成素材静态访问，`/rag-assets/**` 提供浙江文旅及 Pexels 本地图片素材库

默认 MySQL 完整模式已切换为预期主链路：

```text
Vue 输入 → Stage2 文本 RAG+LLM 分镜 → Stage2 图片向量匹配 → Stage34 采用首选本地图片 → MiniMax H3 首帧生视频 → Edge TTS → FFmpeg 合并配音/双语字幕 → Vue 成片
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
| POST | `/api/workbench/projects/{id}/generate-media` | API 素材生成（本地图片检索+MiniMax 图生视频+Edge 配音） |
| POST | `/api/workbench/projects/{id}/render` | FFmpeg 合成 MP4 |
| GET | `/api/workbench/jobs/{id}` | 查询任务 |
| GET | `/api/workbench/library/images` | RAG 图片素材库 |
| POST | `/api/assets` | 素材上传与授权校验 |
| POST | `/api/compliance/watermark/embed` | 水印嵌入 |
| POST | `/api/compliance/watermark/verify` | 水印验证 |
| POST | `/api/compliance/safety/text` | 文本安全检测 |

阶段二原有 `/api/generate`、`/api/options` 等接口仍保留在 `stage2_text_engine`。
