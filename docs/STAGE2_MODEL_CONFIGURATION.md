# 阶段二文案模型配置与认证故障

## 本次修复

2026-10-04 的创建任务错误发生在阶段二调用文案模型时：DeepSeek 返回 401 `authentication_error`，随后被阶段二封装为 HTTP 500。ComfyUI 尚未收到视频任务。

阶段二进程从 10:49 一直运行，项目根目录 `.env` 在 16:00 更新；运行进程保留了旧密钥。当前文件里的密钥通过只读模型目录认证，完整重启阶段二后，极短 JSON 模型调用也成功。

根目录 `.env` 和 `.env.example` 的 `LLM_MODEL` 已更新为模型目录中的 `deepseek-flash`。旧的 `deepseek-chat` 已退役，参见 [DeepSeek 官方更新日志](https://api-docs.deepseek.com/updates/)。

## 使用与重启

配置位于项目根目录 `.env`：

```dotenv
LLM_API_KEY=在本地填写有效密钥
LLM_API_BASE=https://api.deepseek.com/v1
LLM_MODEL=deepseek-flash
```

阶段二现有配置加载优先级：启动进程已有环境变量、根目录 `.env`、阶段二目录 `.env`。因此，终端或 IDE 中设置过旧的 `LLM_API_KEY`、`LLM_MODEL` 时，也需要更新或移除该覆盖值。

修改密钥或模型后，完整停止并重新启动阶段二。仅重启阶段三四或仅触发阶段二代码热重载，不能保证它读取新值。

本次阶段二已由后台进程重新启动，保留原有热重载方式。运行日志写入 `logs/stage2.stdout.log`、`logs/stage2.stderr.log`。
阶段三四的新错误提示需要重启阶段三四并刷新前端后生效。

## 错误识别

阶段三四现在能识别阶段二 HTTP 500 中包含的模型 401，明确提示“文案模型认证失败”及完整重启方法；其他阶段二异常保留具体原因。
前端创建任务失败时优先展示后端 `message`，避免只显示笼统的 HTTP 500。

`/api/health` 中 `model_configured=true` 只表示配置中存在密钥，不等同于模型平台认证成功。

## 验证

- 阶段二业务代码未修改。
- 重启后健康接口返回 200，RAG 索引已加载。
- 使用阶段二原有调用函数完成一次最多 512 输出 token 的极短 JSON 请求，认证及 JSON 输出成功。
- 阶段三四 28 项回归测试通过，前端类型检查、构建及后端打包通过。
- 没有创建测试视频项目，没有调用 ComfyUI、MiniMax 或配音 API。
