# AIGC 文旅短视频工作台

面向浙江文旅内容生产的短视频工作台，整合文案与分镜生成、素材管理、媒体生成和视频合成流程。项目由 Vue 3 前端、Spring Boot 媒体后端和 Python 文本引擎组成，可按需接入 LLM、配音、音乐、图片/视频生成服务。

## 功能概览

- 生成文旅内容策划、视频文案和分镜脚本，并编辑镜头内容。
- 检索浙江城市、景区和非遗资料及配套素材。
- 管理素材、授权状态和内容合规信息。
- 调用配置好的图片、视频、配音和音乐服务。
- 创建生成任务、查看进度、合成和管理成片。

具体能力取决于本地配置的数据库、FFmpeg 和外部服务。接入方式与接口说明见 [`docs/`](docs/) 下的技术文档。

## 项目组成

| 目录 | 说明 | 技术 |
| --- | --- | --- |
| `workbench_ui/` | 工作台界面、内容策划、分镜、素材、任务、成片和合规页面 | Vue 3、TypeScript、Vite、Element Plus |
| `stage34_media_backend/` | 工作台 API、项目与素材管理、媒体生成和视频合成 | Java 17、Spring Boot、Maven |
| `stage2_text_engine/` | 文案、分镜和文旅资料检索服务 | Python 3、FastAPI、RAG |
| `scripts/` | 一键启动/关闭、依赖准备、构建和日志管理脚本 | PowerShell、Node.js |
| `docs/` | 启动说明、接口说明和功能设计文档 | Markdown |

## 本地运行

### 环境要求

- Windows；一键入口使用 `.bat` 和 Windows PowerShell。
- Java 17 和 Maven。
- Python 3.10 或更新版本。
- Node.js，以及 `pnpm` 或 `npm`。
- MySQL，以及需要使用的模型/API 服务凭据。
- FFmpeg：安装到系统 `PATH`，或通过 `FFMPEG_PATH` 配置可执行文件路径。

首次启动会按需创建阶段二 Python 虚拟环境、安装依赖、安装前端依赖并构建 Java 后端，因此需要相应的网络访问和软件安装权限。

### 配置

在项目根目录复制环境变量模板：

```powershell
Copy-Item .env.example .env
```

编辑 `.env`，填写所需的数据库和外部服务配置。只启用实际要用的服务即可；不同生成能力需要不同的 API Key 或服务地址。阶段二也支持 `stage2_text_engine/.env`，集成启动时可优先使用根目录 `.env`。

`.env` 包含凭据，不要提交到 Git 或发给他人。提交模板时使用 `.env.example`，并确认其中只有占位值。

### 启动和关闭

在项目根目录双击 `一键启动.bat`。前端、阶段二和阶段三四就绪后，脚本会打开工作台。结束后双击 `一键关闭.bat`。

默认本地端口：

| 服务 | 地址 |
| --- | --- |
| 工作台前端 | `http://127.0.0.1:5173` |
| 阶段二文本服务 | `http://127.0.0.1:8080` |
| 阶段三四后端 | `http://127.0.0.1:8081` |
| 阶段二 API 文档 | `http://127.0.0.1:8080/docs` |

更多启动参数、日志说明和只读检查命令见 [`docs/WORKBENCH_START_AND_STOP.md`](docs/WORKBENCH_START_AND_STOP.md)。

## 手动开发

前端开发服务器：

```powershell
cd workbench_ui
pnpm install
pnpm dev
```

前端生产构建：

```powershell
cd workbench_ui
pnpm build
```

阶段二环境准备脚本：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\setup-stage2.ps1
```

启动脚本会从项目根目录读取配置；需要单独运行阶段二时，可参考 [`stage2_text_engine/README.md`](stage2_text_engine/README.md)。

## 数据与文件

- 根目录 `.env`、Python 虚拟环境、前端依赖、Maven 构建产物、`stage34_media_backend/data/`、RAG 向量库和运行日志均为本地配置或生成数据，不应作为源码提交。
- RAG 文本资料位于 `stage2_text_engine/zj_wenlv_rag/data/`；图片素材位于对应的 `assets/` 目录。
- 本仓库未随代码提供 FFmpeg 二进制文件。需要视频合成时，请自行安装 FFmpeg 并配置路径。

## 文档

- [一键启动与关闭](docs/WORKBENCH_START_AND_STOP.md)
- [阶段五接口文档](docs/阶段五接口文档.md)
- [项目技术报告](docs/项目技术报告.md)
- [完整文档目录](docs/)
