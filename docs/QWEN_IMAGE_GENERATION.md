# Qwen Image 2.1 文生图与图片编辑

## 来源与连接

读取实例内保存的 `Qwen Image 2.1 文生、图像编辑一体化.json`，依据当前 `/object_info` 导出后端 API 工作流 `comfyui/qwen_image_21_api.json`。使用同一个文生图实例与 SSH 隧道：`10.11.154.191:20044` → `http://127.0.0.1:18191` → 实例 `8188`。

模型、VAE、文本编码器、Sage Attention、Block Cache、Spectrum Cache 和本地 Qwen 提示词优化模型沿用保存工作流。API 不加载原模板里示例图片，不依赖浏览器当前打开哪张画布。工作流中的 UI 路由、文本预览、对比组件由实际参数替代。

原 SDXL 使用原供应商标识 `comfyui-text-to-image`；Qwen 使用 `comfyui-qwen-image`。旧任务保留原服务，避免换工作流后重试旧任务时错误读取输出节点。

## 页面

“AI 图片生成”默认选择 Qwen，可切换：

- 文生图：描述、反向描述、宽高、数量与种子；不提交参考图。
- 图生图 / 图片编辑：上传 1-10 张参考图。第一张是主要编辑对象，其余为人物/风格/场景参考。顺序按上传顺序，可移除；“沿用主图比例”按当前像素预算调整输出宽高。
- 局部编辑：可上传与主图相同尺寸的遮罩，白色修改、黑色保护。
- 采样与编辑设置：步数、CFG、降噪、采样器、调度器、参考图填充/裁剪、参考编码尺寸、Qwen 提示词优化开关及输出语言。初始参数采用保存工作流的 30 步、CFG 1、euler/simple、降噪 1。

PNG/JPG 单张最多 20MB，边长不超过 8192、总像素不超过 3200 万。文件校验、解码后独立保存至 `data/assets/ai/inputs`，不会自动当成 AI 生成结果入库。任务保留上传标识和全部参数，重试按原参数执行，已成功图片保留。

输出图片保存至原 AI 分区并保留审核/索引状态。采样批次固定为一张，一项任务的数量逐张执行，种子逐张递增。每张最终输出为页面选择的准确宽高：恢复填充黑边后进行等比例缩放和居中裁剪；若希望保留主图完整比例，可先使用“沿用主图比例”。

## 参数映射

| 页面参数 | API 工作流输入 |
| --- | --- |
| 图片描述 | `179.用户提示词`；关闭优化时直接写 `118.prompt` |
| 反向描述 | `118.negative_prompt` |
| 宽高 | `118.latent_width/latent_height` 与 `200.width/height` |
| 种子 | `12.seed`；优化器使用同种子对 2³² 取模并固定种子模式 |
| 步数、CFG、降噪 | `12.steps/cfg/denoise` |
| 采样器、调度器 | `12.sampler_name/scheduler` |
| 填充/裁剪、参考尺寸 | `118.mode/ref_image_size` |
| 参考图 | 动态加载节点 `300-309` → `118.image_01-image_10` 与优化器同序输入 |
| 遮罩 | `400 LoadImageMask(red)` → `118.mask` |
| 优化语言 | `179.输出语言` |
| 图片输出 | `38 SaveImage`，前缀 `AIGC_Qwen` |

## HTTP 调用

1. `GET /api/workbench/image-jobs/options` 查询服务、模式、可选采样器及参数限制。
2. 编辑时用 `POST /api/workbench/image-jobs/inputs`，`multipart/form-data` 字段 `file` 上传参考图/遮罩，返回 `id/url/width/height/name`。
3. `POST /api/workbench/image-jobs` 提交 JSON。例如：

```json
{
  "provider": "comfyui-qwen-image",
  "mode": "image-to-image",
  "prompt": "保留建筑结构，将场景改成温暖灯光的夜景",
  "negativePrompt": "水印，模糊",
  "referenceImageIds": ["上传接口返回的第一张图id", "第二张图id"],
  "maskImageId": "可选遮罩id",
  "width": 1024,
  "height": 1024,
  "count": 1,
  "seed": 12345,
  "steps": 30,
  "cfg": 1,
  "denoise": 1,
  "sampler": "euler",
  "scheduler": "simple",
  "fitMode": "填充",
  "refImageSize": "自动",
  "optimizePrompt": true,
  "optimizerLanguage": "自动"
}
```

文生图设 `mode: text-to-image` 并省略参考图与遮罩字段。种子可省略；其他采样参数省略时采用上述默认值。非法模式、不存在的上传标识、错误遮罩尺寸和不支持的采样参数在入队前拒绝。

4. `GET /api/workbench/image-jobs/{id}` 查询结果；`POST /api/workbench/image-jobs/{id}/retry-failed` 重试未完成条目。已有 ComfyUI prompt_id 的任务继续查询和下载，不重复提交；明确失败的云端任务才重新入队。

## 启动与验证

保持 `connect-comfyui-images.ps1` 隧道打开，重启阶段三四后端，刷新前端加载新页面。MySQL 的新增图片任务字段由现有 `ddl-auto:update` 在后端启动时添加。阶段二、视频生成和配音调用流程使用各自原来的接口。

新环境变量：`IMAGE_QWEN_ENABLED`、`IMAGE_QWEN_WORKFLOW`、`IMAGE_QWEN_MODEL_LABEL`、`IMAGE_MAX_WAIT_MS`。图片最长等待默认 30 分钟，首次加载 Qwen 模型/优化器会耗时。

本地测试覆盖：上传校验、文生图无旧模板图片、多图顺序和遮罩映射、全部采样参数、关闭/启用优化器、结果下载与尺寸、断点恢复不重复上传、任务参数持久化与失败重试。前端通过类型检查与构建。

2026-10-05 已通过隔离后端实际调用当前云端：启用提示词优化，6 步、256×256 文生图约 21 秒；上传生成图片并附加黑白遮罩进行局部编辑约 42 秒。两项任务均完成，输出尺寸正确，编辑后的天空变成指定日落色，湖面保留。验证图片与记录位于 `stage34_media_backend/target/qwen-live/`。这组时间仅为小尺寸联通测试耗时。

自定义编码器行为参考[孤海工具箱源代码](https://github.com/goohai/Goohaitools-comfyui/blob/master/nodes/Text%20Encode%20Qwen%20Image%202.1%20GH.py)，实际输入接口以当前实例 `/object_info` 为准。
