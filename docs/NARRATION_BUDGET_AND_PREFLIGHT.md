# 旁白预算与视频生成前的时长检查

## 本次修正

阶段二原来同时要求中文旁白、英文翻译都能在镜头内朗读完，还会把明显过短的台词作为生成失败处理。15 秒包含片头、正片、片尾时，少数镜头可能在两轮台词修正后仍被整项目拒绝。

现在按实际配音语种估算；字幕保持双语，但另一种语言的阅读节奏只作提醒。短旁白保留自然语速和画面留白，不追加模型请求、不阻止生成。

### 阶段二

- `backend/storyboard_schema.py`：请求增加可选 `voice_language`（旧请求默认 `zh`）、`target_duration_seconds`（15～180 秒、15 秒递增）；分镜增加可选 `timing_warning`。
- `backend/agent.py`：把实际配音语言及实际目标时长加入生成需求；时长分配使用实际朗读文本，修正后继续按协调结果输出连续时间码。45、75 等时长直接使用实际目标；原时长档位字段仍保留以兼容旧接口。
- `backend/narration_budget.py`：先从其他镜头借空闲时间，保持镜头数量、顺序和目标总长。轻微估算超时按 1.15 倍预算及 0.2 秒估算误差放行并提醒；需要修正时最多两轮，仅接受未加重实际语种超时的完整双语结果。最后可按最高 1.35 倍预算再次协调。这里不会改变音频语速，实际合成由真实 TTS 音频决定。
- 正片预留 0.5 秒收尾，片头片尾预留 1 秒，和阶段三四默认设置一致。
- 实际朗读文本缺失、或最后仍明显放不进预算时，`backend/main.py` 返回 HTTP 422，`detail` 含 `code=NARRATION_TIMING_BUDGET`、`message` 和逐镜头 `issues`。诊断包括镜头编号、语言、预计朗读秒数、可用秒数和失败类型。日志不保存模型原文或密钥。

### 阶段三四

- `dto/GenerateRequestDto.java`、`provider/WenlvAIProvider.java`：向阶段二传实际配音语言及目标秒数，原调用重载继续兼容；支持旧字符串错误和新的结构化预算错误。
- `provider/Stage2NarrationBudgetException.java`、`config/WorkbenchExceptionHandler.java`：把预算问题作为可调整的 HTTP 422 返回前端，保留 `errorCode`、`issues`；鉴权或其他上游错误仍分别处理。
- `dto/GenerateResponseDto.java`、`service/WorkbenchProjectService.java`：接收并保存预算提醒，项目详情继续返回 `timingWarning`。预算失败不会转为演示分镜。
- `service/VideoDurationSettings.java`：如果阶段二已经按实际目标分配，保留该分配；旧阶段二返回不同总长时继续采用原兼容处理。
- `service/RealMediaGenerationService.java`：先准备全部图片和配音，再进行全片时间检查；通过后生成或复用镜头视频。任务新增 `TIMING` 进度。
- `service/NarrationPreflightService.java`：探测真实音频和尾部静音，复用最终合成的 `NarrationTimingService.fitTimeline`，同时检查收尾、转场重叠、目标时长和最高 1.35 倍加速限制。检查失败时不调用视频平台，已存在的镜头视频及成片保留。
- 单镜头生成只准备并检查所选镜头，不生成其他镜头配音；更新成片时再进行完整时间线检查。

### 前端

- `src/types/index.ts`、`src/stores/tasks.ts`：接收分镜预算提醒；`TIMING` 显示为配音处理阶段。
- `src/views/GenerateView.vue`：创建成功后提示有多少镜头需要确认节奏；预算失败展示具体镜头和秒数，消息延长到 12 秒。
- `src/views/StoryboardView.vue`：选中镜头的预览区显示预算提醒，可编辑台词。
- `src/views/TaskCenterView.vue`：增加“配音时长协调”进度说明。

## 使用

1. 按原来的方式完整重启阶段二和阶段三四后端，刷新前端。当前默认不热重载，运行中的阶段二需要重启才能加载代码。
2. 选择中文或英文配音、新建任务。短台词或另一语种字幕较长时会显示提醒，任务可以继续。
3. 如真实音频确实放不下，按提示到分镜工作台精简对应配音台词，或创建更长目标的任务；保持正常朗读，不截断话语。
4. 单镜头修改可继续“重新生成当前分镜视频”，完成后“更新成片”。

## 验证范围

使用模拟模型和提供方验证中英文预算、短台词继续、借用时间、估算误差、真实超长音频拒绝、结构化 422、视频 API 调用前检查、旧成片保护，以及前端类型检查和构建。真实音频检查使用本地 FFmpeg 合成的音频夹具；没有调用 MiniMax、ComfyUI、Edge 或讯飞生成 API。真实云端模型和所选声线的输出仍需用户重启服务后测试。
