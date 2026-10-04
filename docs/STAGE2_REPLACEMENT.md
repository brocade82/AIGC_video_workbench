# 阶段二替换与工作台接入

2026-10-03：以 `ai文旅自动生成项目` 为阶段二源码基线，接入原工作台与阶段三、四。工作台仍调用 `stage2_text_engine` 的 8080 服务；新项目的原生页面和接口继续保留。

## 保留的功能

- 三步 LLM 文案与分镜生成、文旅资料检索及原生页面。
- 浙江城市、景区、非遗资料；指定景区时集中检索该景区。
- 图片和文本上传后保存在本地；上传文本优先进入视频文案上下文，图片优先列入每个镜头的候选图。
- 片头、正片、片尾类型；英文视频生成提示词；逐镜头起止时间码。
- Pexels 候选配图、相似度、摄影师和原图链接；现有文本、图片向量索引继续使用。
- 原工作台的素材库、AI 文生图、单镜头重生成、配音选择、横竖屏、背景音乐及成片合成流程。

## 接入与调整

阶段二输出为 Schema 2.1，保留新项目所有字段，并补回工作台需要的逐镜头文案、独立旁白、中英双语字幕、配音情绪、运镜、转场和引用信息。兼容模型返回 JSON 数组或带 `shots` 的对象。片头片尾有独立镜头，时长分配后总和严格对应 15/30/60/90/180 秒；时间码连续。时间码表示分镜计划，最终成片时长仍由现有配音和转场规则决定。

工作台增加以下入口：

1. **生成配置 → 生成参考素材**：批量上传图片和文本，查看、移除共用参考素材。每批最多 20 个文件，图片单个 20 MB，文本单个 1 MB。支持 JPG/JPEG/PNG/WebP/GIF、TXT/MD/TEXT；文本兼容 UTF-8 和 GBK。重名上传保留两份，损坏文件整批拒绝。
2. **生成配置 → 仅生成文案与分镜**：完成阶段二后进入分镜工作台。此模式不要求视频或配音平台已配置；实际生成媒体时仍按原规则检查配置。
3. **文旅资料**：生成参考素材管理，以及城市、景区、非遗资料检索。
4. **分镜工作台**：编辑镜头类型、英文提示词、文案、旁白和中英字幕；查看候选图来源并选用；查看生成参考资料，导出完整分镜 JSON。

阶段三四保存新增字段和全部候选图。英文提示词参与视频生成和缓存判断；修改提示词或镜头类型后，视频标记为待更新。选用上传图片时复制到项目目录，之后移除全局上传原件不会破坏已有项目。片头片尾在 FFmpeg 合成时添加居中标题，保留中英双语字幕。旧项目没有新增字段时继续读取与编辑，不把整篇宣传文案塞进第一个镜头。

参考素材属于所有后续项目共用资料；仅一次项目使用的图片继续通过原素材库选用。上传文件不自动取得版权审核状态。

## 目录与启动

- 基线：`ai文旅自动生成项目/backend`、`frontend`。
- 工作台实际阶段二：`stage2_text_engine`。
- 从基线同步源码：`powershell -ExecutionPolicy Bypass -File .\scripts\sync-stage2.ps1`。同步不覆盖 `.env`、`.venv`、已有素材及索引；后续请先改基线再同步。
- 阶段二运行：在 `stage2_text_engine` 执行 `.\.venv\Scripts\python.exe run.py --no-reload`。
- 阶段三四运行：在 `stage34_media_backend` 执行 `java -jar target\travel-video-backend-0.0.1-SNAPSHOT.jar`，使用原运行配置。工作台地址 `http://127.0.0.1:8081`；原生页面及 Swagger 地址分别为 `http://127.0.0.1:8080`、`http://127.0.0.1:8080/docs`。
- Python 增加 `python-multipart`、`python-dotenv`、`requests`、`Pillow` 依赖，已安装到当前阶段二虚拟环境。密钥沿用阶段二目录及项目根目录的环境配置。
- 数据库采用原有 `ddl-auto: update`，首次启动添加镜头类型、提示词、时间码、候选图 JSON 以及项目参考资料 JSON 字段，不删除已有项目。

源码修改前备份位于 `.git-backups/stage2-replacement-20261003-214550.zip`。该备份包含源文件，不包含密钥、虚拟环境、数据库或媒体文件。

## 接口

阶段二继续提供 `/api/generate`、`/api/search`、`/api/options`、`/api/health`、`/api/upload-materials`，新增 `GET /api/materials` 与 `DELETE /api/materials/{kind}/{filename}`。上传图片通过 `/user_uploads/images/{filename}` 访问。

工作台通过 `/api/workbench/text-engine` 代理：`GET /materials`、`POST /materials`（multipart 的 `files`）、`DELETE /materials/{kind}/{filename}`、`POST /search`、`GET /options`、`GET /health`。上传图静态映射为 `/stage2-materials/`，原 RAG 图片映射为 `/rag-assets/`。`POST /api/workbench/storyboards/{id}/candidate-image` 接收 `{ "index": 0 }`，根据服务器保存的候选列表选图。

## 验证

- 阶段二：`.\.venv\Scripts\python.exe -B -m unittest discover -s tests -v`，覆盖上传持久化、损坏文件批次、重名文件、上传图静态访问、视频文案使用上传文本、片头片尾、英文提示词、连续时间码、总时长及双语字幕。
- 后端：`powershell -ExecutionPolicy Bypass -File .\scripts\test-backend.ps1`。脚本把 JUnit 和 JDK 本地 socket 临时目录放在项目内，适配当前 Windows 环境。
- 前端：`pnpm exec vue-tsc --noEmit`、`pnpm build`。
- 浏览器交互已检查检索、上传、仅生成分镜、编辑保存、双语字幕、候选选图及手机布局。页面截图使用测试数据。
- 本地文本与 Pexels 图片向量检索已验证；片头汉字及双语字幕通过实际 FFmpeg 渲染验证。
- 当前结果：阶段二 9 项测试、后端 143 项全量测试全部通过，前端类型检查及生产构建通过。隔离 H2 数据库与实际 HTTP 服务联调通过中文 multipart 上传、检索代理、分镜字段入库与保存、候选选图、删除原件后项目副本访问和 Vue 路由；模型响应使用本地固定数据，未触及原项目数据库。

验证未发起付费 LLM、云端视频、语音或音乐生成请求；外部平台的实际结果取决于现有账号和配置。
