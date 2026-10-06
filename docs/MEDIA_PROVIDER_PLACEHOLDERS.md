# 媒体服务展示与预留配置

生成页面的服务下拉框和系统状态页共用后端服务列表，区分三种状态：

- 可用：已有适配器，本地配置齐全；平台权限及余额仍需在平台确认。
- 未配置：已有适配器，尚未填写必要配置。
- 待接入：展示预留的平台名称与用途，暂不可选择。

新增的八个平台如下，现有服务及默认选择保持不变：

| 类别 | 平台 | 环境变量前缀 |
| --- | --- | --- |
| 背景音乐 | MiniMax Music | `MINIMAX_MUSIC` |
| 背景音乐 | Stable Audio | `STABLE_AUDIO` |
| 背景音乐 | Mubert | `MUBERT_MUSIC` |
| 视频 | 阿里云万相 | `WAN_VIDEO` |
| 视频 | Vidu | `VIDU_VIDEO` |
| 配音 | 阿里云 CosyVoice | `COSYVOICE` |
| 配音 | ElevenLabs | `ELEVENLABS_TTS` |
| 配音 | Azure TTS | `AZURE_TTS` |

项目根目录 `.env` 和 `.env.example` 按这些前缀预留 `ENABLED`、`API_BASE_URL`、`API_KEY`、`MODEL`、`TIMEOUT_MS`。默认关闭，URL、Key 和模型留空。现有 FunMusic、MiniMax 视频、讯飞等配置不需替换。

这些是配置模板，当前没有绑定到真实调用逻辑。填写 Key 或修改 `ENABLED` 不会让预留平台自动变为可用；后续接入时需实现适配器、绑定具体鉴权字段并更新服务校验，复核平台所需的模型、地域及权限。

更新服务列表后，需要重新构建并重启阶段三四后端，再刷新前端。阶段二无需重启。
