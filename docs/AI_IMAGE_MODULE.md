# 图片生成、编辑与图片分区使用说明

## 当前状态

前端、阶段三四图片模块默认选择 **Qwen Image 2.1**，支持文生图、上传参考图编辑以及局部遮罩编辑。页面上的描述、反向描述、宽高、数量、种子、采样设置与提示词优化设置均传入对应任务。连接仍使用独立云端 ComfyUI，本地地址 `http://127.0.0.1:18191`。

完整的 Qwen 节点对应关系、上传/API 调用和更新步骤见 [QWEN_IMAGE_GENERATION.md](QWEN_IMAGE_GENERATION.md)。原 SDXL 服务仍可从图片生成服务列表选择，原 SDXL 任务可继续查询与重试。

正常项目模式默认启用图片生成；demo 模式默认关闭，可通过 `IMAGE_API_ENABLED=true` 单独启用。图片描述向量化仍默认关闭。

已只读验证云端健康状态、模型与节点、已保存工作流，并通过本机模拟接口验证任务生成及保存逻辑；未提交云端生成任务，未调用 MiniMax API。

阶段二代码、素材文件和原有向量索引保持原样。新索引供阶段三四素材库使用；阶段二现有自动检索流程仍使用原来的真实素材库。

内置文生图适配器采用 ComfyUI API 格式工作流。如果之后提供的是其他 HTTP API，可通过 `WorkbenchImageProvider` 实现新的适配器，并注册对应配置；任务、图片入库、失败重试和前端入口可以复用。

## 当前云端连接与启动

| 配置 | 当前值 |
| --- | --- |
| SSH 地址 | `10.11.154.191:20044` |
| SSH 用户 | `lijinsong` |
| 云端 ComfyUI 服务端口 | `8188` |
| 本地文生图 API | `http://127.0.0.1:18191` |
| 内置 API 工作流 | `classpath:comfyui/sdxl_t2i_api.json` |
| 默认 checkpoint | `waiSHUFFLENOOB_vPred20.safetensors` |
| 默认采样 | 28 步、CFG 6、`dpmpp_2m`、`karras` |

**20044 是 SSH 登录端口，不能填作 ComfyUI 的 HTTP API 端口。** 文生图使用独立连接，与现有视频生成实例分别配置。

从项目根目录打开 PowerShell：

```powershell
& .\stage34_media_backend\connect-comfyui-images.ps1
```

提示时输入 SSH 密码，保持该窗口打开。如果隧道已经连接，脚本会报告服务可用。SSH 主机公钥保存在阶段三四 `data/connections/image_cloud_known_hosts`；密码不会写入脚本或后端配置。

随后重新启动阶段三四后端，刷新前端，在“AI 图片生成”中使用默认的 Qwen 服务；可切换“文生图”或“图生图 / 图片编辑”。原 SDXL（waiSHUFFLENOOB）可从服务下拉列表选择。结果保存到 AI 图片分区，反向描述留空时不附加额外反向提示词。

内置工作流根据服务器已保存的原生 SDXL 文生图流程整理，保留基础模型和采样参数，使用用户填写的提示词，不绑定原模板中的固定角色 LoRA。画面风格由当前 checkpoint 和提示词决定，来源始终标记为 AI。

换 SSH 端口或地址时，修改连接脚本参数；换本地 HTTP 转发端口时同时修改 `IMAGE_API_BASE_URL`。例如：

```powershell
& .\stage34_media_backend\connect-comfyui-images.ps1 -CloudHost 10.11.154.191 -SshPort 20044 -LocalPort 18191 -RemotePort 8188
```

换模型时可修改内置 JSON 中 `1.inputs.ckpt_name`，或提供新的 API 工作流，并调整节点映射。模型必须已安装在云端，工作流和采样参数应符合该模型要求。

## 用户操作

1. 在“素材库”上传前选择“实拍图片”“AI 图片”或“来源待确认”，填写内容描述与来源。网页图片先下载到本地，再上传并登记原网页地址；本模块不执行网页搜索或下载。
2. 素材库的“实拍图片”和“AI 图片”分别显示两个分区；“全部”显示所有素材，“待确认”保留尚无法判断来源的历史上传图片，“最近”显示最近上传、生成和使用记录。
3. 接入文生图服务后，进入“AI 文生图”，选择服务，填写描述、尺寸、数量和可选随机种子，点击“生成图片并保存”。当前一次执行一个任务，每张图片单独请求并保存；失败可点击“重试未完成图片”。成功结果保留，下载或查询失败时优先复用已记录的云端任务 ID。
4. AI 图片自动标记为 AI，不根据文件名猜测来源，也不会自动获得授权。“生成配置”选材仍需完成凭证审核；“分镜工作台 → 从素材库更换图片”可以选择未审核的上传图片、AI 图片和内置 RAG 图片。弹窗显示“未审核 / 已审核 / 受限”，支持按图片分区和审核状态筛选；受限素材及文件缺失的素材不可选用。选用后自动保存图片与来源标签，并将当前镜头旧视频和旧成片标记为需要更新，素材的审核状态不变。点击“重新生成当前分镜视频”使用已选图片生成这个镜头，再点击“更新成片”复用其他有效片段并拼接；也可以直接点击“更新成片”，自动处理缺失或变化的镜头。详见 [分镜视频更新说明](STORYBOARD_VIDEO_UPDATE.md)。
5. 配置向量化服务后，新的实拍、AI 图片会尝试建立索引；原有真实素材和此前保存的 AI 图片可在对应分区点击“补建索引”。索引失败不删除图片，也不重新调用文生图 API。
6. 语义检索按当前分区进行。“全部”会分别查询两个索引后合并结果，来源标签仍保留。“待确认”图片不进入真实或 AI 索引。

未能确认来源的历史上传图片保留原路径和数据。需要重新归类时，可按明确的来源类别重新上传并审核；本次不批量移动或推断旧数据。

## 保存位置

以下路径相对于阶段三四 `file.storage.base-dir`（默认 `./data`）：

| 内容 | 位置 |
| --- | --- |
| 新上传实拍图片 | `assets/real/uploads/` |
| 新上传 AI 图片 | `assets/ai/uploads/` |
| 文生图结果 | `assets/ai/generated/job_<任务ID>/image_<序号>.png` |
| 来源待确认图片、音频和视频 | `assets/uploads/` |
| 实拍描述向量 | `asset-vectors/real/<素材键哈希>.json` |
| AI 描述向量 | `asset-vectors/ai/<素材键哈希>.json` |
| 原有真实素材库 | 原阶段二素材目录，只读展示 |

图片属性保存在原 `assets` 表的新增列中：来源性质、来源网址、描述、模型、生成任务 ID、随机种子、尺寸、索引状态。新增 `image_generation_jobs`、`image_generation_items` 表保存任务及每张图片的进度。分镜新增来源性质及素材关联字段。

后端原有 `spring.jpa.hibernate.ddl-auto=update` 会在重启时补充表和列；本次测试只使用隔离的 H2 数据库，没有直接修改运行中的项目数据库。历史项目的图片来源不明确时显示“来源待确认”。

## 文生图配置

修改阶段三四 `src/main/resources/application.yml` 中的 `workbench.images`，或通过外部配置文件覆盖。现有视频 API 配置与此配置独立。

当前已提供云端地址、可运行的 **API 格式** 工作流 JSON、提示词/种子/宽高节点映射、保存图片的输出节点。工作流每次输出一张正式图片，输出节点返回 `type=output` 的图片。内置工作流的映射如下，换工作流时按其实际节点编号修改：

```yaml
workbench:
  images:
    enabled: ${IMAGE_API_ENABLED:true}
    base-url: ${IMAGE_API_BASE_URL:http://127.0.0.1:18191}
    api-key: ${IMAGE_API_KEY:}
    workflow: ${IMAGE_API_WORKFLOW:classpath:comfyui/sdxl_t2i_api.json}
    model-label: ${IMAGE_MODEL_LABEL:云端 SDXL（waiSHUFFLENOOB）}
    output-node: ${IMAGE_OUTPUT_NODE:8}
    input-mappings:
      prompt: ${IMAGE_PROMPT_INPUT:3.text}
      "[negativePrompt]": ${IMAGE_NEGATIVE_INPUT:4.text}
      seed: ${IMAGE_SEED_INPUT:6.seed}
      width: ${IMAGE_WIDTH_INPUT:5.width}
      height: ${IMAGE_HEIGHT_INPUT:5.height}
      "[batchSize]": ${IMAGE_BATCH_INPUT:5.batch_size}
    timeout-ms: 30000
    poll-interval-ms: 2000
    max-wait-ms: 600000
    max-count: 8
    max-dimension: 2048
    max-pixels: 4194304
```

`workflow` 支持 Windows 绝对路径、`file:` 和 `classpath:`。普通编辑界面的工作流 JSON 不能直接使用，需要导出 API 格式。`negativePrompt` 映射可省略或设为空，此时反向描述必须留空；`batchSize` 可省略或设为空，但工作流本身的批量大小必须为 1。替换为不支持反向描述的工作流时，可将 `IMAGE_NEGATIVE_INPUT` 设置为空，避免沿用默认节点编号。前端尺寸以像素表示，宽高必须是 32 的倍数，模型还可能有更严格的尺寸要求。

`IMAGE_API_KEY` 仅存后端环境变量；适配器通过 `Authorization: Bearer <密钥>` 请求。若平台认证方式不同，需要按实际接口调整适配器，不能仅填地址就假定兼容。

## 向量化配置

当前索引的对象是**图片描述或生成提示词**，与现有项目的文本描述检索思路一致；不是直接分析图片像素。真实与 AI 图片共用同一嵌入模型，但分别保存到两个索引目录。没有默认模型下载或云端调用。

```yaml
workbench:
  asset-vector:
    enabled: ${ASSET_VECTOR_ENABLED:false}
    endpoint: ${ASSET_VECTOR_ENDPOINT:}
    api-key: ${ASSET_VECTOR_API_KEY:}
    model: ${ASSET_VECTOR_MODEL:}
    timeout-ms: 30000
```

`endpoint` 必须是完整的嵌入请求地址。当前适配格式如下：

```json
{"model":"你的嵌入模型名称","input":"西湖湖面、游船与远山的真实照片"}
```

响应需包含：

```json
{"data":[{"embedding":[0.1,0.2,0.3]}]}
```

配置服务后，在实拍和 AI 分区分别补建索引即可。每次索引保存模型名与描述摘要，相同描述和模型可复用；切换模型或修改描述时旧向量不用于检索，需要重新补建。若后续改用图像嵌入模型，应新增图像向量化适配器，并重新建立两个索引。

JSON 文件索引适合当前规模的可配置框架。素材量明显增长后，可在 `AssetVectorService` 中替换为向量数据库的两个独立集合，保持前端范围参数及来源字段不变。

## 接口

| 接口 | 用途 |
| --- | --- |
| `GET /api/workbench/image-jobs/options` | 文生图可用状态及尺寸、数量限制，不返回密钥和地址 |
| `POST /api/workbench/image-jobs` | 创建文生图任务 |
| `GET /api/workbench/image-jobs` | 最近 30 个任务及逐张结果 |
| `GET /api/workbench/image-jobs/{id}` | 单个任务及逐张结果 |
| `POST /api/workbench/image-jobs/{id}/retry-failed` | 重试未完成图片 |
| `POST /api/assets` | 上传，新增 `imageOrigin`、`description`、`sourceUrl` 表单字段 |
| `GET /api/assets/catalog?origin=REAL` | 按 REAL、AI、UNKNOWN 分区查询，省略 origin 为全部 |
| `GET /api/assets/vector/options` | 向量化可用状态 |
| `GET /api/assets/vector/search?query=湖面&origin=AI` | 在 AI 索引中语义检索；支持 REAL、AI、ALL |
| `POST /api/assets/vector/rebuild` | 提交补建任务，JSON 体 `{"origin":"REAL"}` |
| `POST /api/assets/vector/index` | 索引单张图片，JSON 体 `{"assetId":"素材键"}` |
| `GET /api/workbench/jobs/{id}` | 查询索引任务进度 |

## 启用与验证

后端包更新后，先保持文生图 SSH 隧道连接，再重启阶段三四并刷新前端即可使用。当前图像服务无需额外 HTTP 密钥，SSH 登录密码只用于建立连接。原配音和视频流程继续使用现有服务。

后续更换工作流或接入嵌入接口时，先核对节点、认证、输出尺寸、超时及模型格式，再启用对应开关。离线固件已验证：分区文件保存、向量索引分离、检索范围、关闭服务拒绝调用、模型切换后旧向量失效、图片部分失败与重试、刷新后任务进度恢复、AI 图片审核和分镜来源标签。
