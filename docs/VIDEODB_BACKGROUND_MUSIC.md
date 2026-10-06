# VideoDB 背景音乐

阶段三四已接入 VideoDB 的音乐生成 REST API。前端「生成配置 → 生成服务 → 背景音乐服务」显示 **VideoDB 背景音乐**，未配置密钥时禁用。此模块无需修改阶段二。

## 配置与使用

1. 在项目根目录 `.env` 填写控制台完整密钥：`VIDEODB_API_KEY=你的完整密钥`。密钥只留在后端，不提交 Git。
2. 默认 API 地址 `https://api.videodb.io`，默认 Collection 为 `default`。如果该 Key 只允许访问指定 Collection，请填写控制台对应的 `VIDEODB_COLLECTION_ID`。控制台网页地址不是 API 地址。
3. **重启阶段三四后端**，刷新前端页面。选择「VideoDB 背景音乐」，填写音乐描述，例如「轻柔国风器乐，古筝和钢琴，无人声，适合文旅介绍」。描述留空时沿用系统根据分镜推荐的配乐风格。
4. 新建视频任务，后台按项目目标时长请求音乐，并将下载结果转为立体声 48 kHz PCM WAV，保存到项目输出目录的 `background_music.wav`。成片合成负责音乐长度适配与旁白混音。

已有项目可在「分镜工作台 → 更换配乐」选择 VideoDB、FunMusic 或无额外背景音乐。点击「更新配乐并合成」只处理音乐并用现有分镜视频和配音合成，不重新调用图片、视频和配音生成 API。若现有分镜素材缺失，先完成「更新成片」。相同服务、描述和时长会复用有效音乐；「仅重新合成」使用本地音轨，不请求新的音乐。

## 中文描述与失败保护

2026-10-05 的小量接口对照中，中文描述“古筝泛音、水声”提交后返回业务失败，同含义英文描述成功。工作台现在仅对 VideoDB 的非英文音乐描述进行转换，提交完整英文提示词，包括纯器乐、无人声、适合旁白背景的约束。用户原始中文描述仍保存在项目中，FunMusic 使用原有描述流程。

转换直接使用阶段三四后端的文案模型配置 `LLM_API_BASE`、`LLM_API_KEY`、`LLM_MODEL`，无需阶段二进程参与，也不修改配音语言。接口采用兼容的 [Chat Completions 格式](https://api-docs.deepseek.com/api/create-chat-completion/)。英文描述跳过转换请求。非英文描述转换失败或配置缺失时，不提交音乐生成请求；可修复配置或改用英文描述。

更换配乐成功后，新音轨以独立文件 `background_music_随机标识.wav` 保存，项目和分镜引用新路径；原音轨保留。音乐生成失败恢复原服务、描述与音轨。若音乐成功但本地合成失败，新配乐保留、旧成片保留，可用「仅重新合成」重试，不重复生成音乐。关闭额外配乐仍保留分镜视频原声和配音。

平台可能生成比请求时长更长的音轨；请求 5 秒的诊断曾返回约 32.77 秒。最终循环、裁剪和混音由本地合成处理，不把平台返回音轨长度当成最终视频时长。

## 可调整配置

| 配置 | 默认值 | 用途 |
| --- | --- | --- |
| `VIDEODB_API_KEY` | 空 | 控制台 API Key |
| `VIDEODB_API_BASE_URL` | `https://api.videodb.io` | 官方 API 或兼容网关 |
| `VIDEODB_COLLECTION_ID` | `default` | 保存生成音频的 Collection |
| `VIDEODB_TIMEOUT_MS` | `600000` | 单次 API 请求超时，毫秒 |
| `VIDEODB_POLL_INTERVAL_MS` | `5000` | 查询生成结果的间隔，毫秒 |
| `VIDEODB_MAX_WAIT_MS` | `600000` | 一次异步结果的最长等待时间，毫秒 |
| `VIDEODB_TRANSLATION_API_BASE` | 复用 `LLM_API_BASE` | 可选，描述转换模型的兼容 API Base URL |
| `VIDEODB_TRANSLATION_API_KEY` | 复用 `LLM_API_KEY` | 可选，独立转换模型密钥，不能填写 VideoDB 密钥 |
| `VIDEODB_TRANSLATION_MODEL` | 复用 `LLM_MODEL` | 可选，描述转换模型 |
| `VIDEODB_TRANSLATION_TIMEOUT_MS` | `180000` | 描述转换超时，毫秒 |

填入 Key 表示配置齐全，平台权限和额度仍以实际请求为准。401 提示检查 Key；403 提示检查音乐及 Collection 权限；402 提示检查额度。生成 POST 不自动重试，避免网络超时导致重复扣费。下载或转码失败保留已有音轨。

## 接口与验证

- 生成：`POST /collection/{collection_id}/generate/audio/`，请求 `prompt`、`duration`、`audio_type=music`，使用 `x-access-token` 认证。
- 等待：返回处理中状态时，轮询 `output_url` 或 `GET /async-response/{id}`。
- 下载地址：`POST /audio/{audio_id}/generate_url?collection_id=...`，兼容 SDK 的 `signed_url` 与 REST 示例的 `stream_url`。
- 下载不附带平台密钥；下载结果转码验证后才替换正式文件。

离线验证使用本机模拟转换模型、音乐 API/CDN 和真实 FFmpeg，覆盖完整英文提示词、异步/同步结果、MP3 转 WAV、权限与额度失败、超时、旧文件保护、缓存复用、已有项目更换服务和前端可选状态；不消耗云端额度。

官方参考：[生成音乐](https://docs.videodb.io/api-reference/generation/generate_audio)、[查询异步结果](https://docs.videodb.io/api-reference/utilities/get_async_response)、[音频 URL](https://docs.videodb.io/api-reference/audio/generate_audio_url)、[Python SDK](https://github.com/video-db/videodb-python)。
