# Edge TTS 声线选择

## 使用方法

1. 重启阶段三四后端，刷新前端页面。
2. 在「生成配置 → 生成服务」选择「Edge TTS」和「配音语言」。
3. 在「配音声线」选择固定声线，或保留「自动选择」，再创建视频任务。

中文提供晓晓、晓伊、云希、云扬、云健、云夏；英文提供 Aria、Jenny、Guy、Christopher、Sonia、Ryan。列表按语言过滤，切换语言或配音服务后，不匹配的声线恢复为自动选择。

### 声线特点

选择列表同时显示特点与建议用途，选中后可在控件下方和「当前方案」看到说明。

| 声线 | 特点 | 建议用途 |
| --- | --- | --- |
| 晓晓（女声） | 温暖亲切 | 抒情旁白、景区导览、故事叙述 |
| 晓伊（女声） | 活泼轻快 | 青春旅行、轻松故事、趣味内容 |
| 云希（男声） | 阳光活泼 | 旅行叙事、年轻风格、轻松介绍 |
| 云扬（男声） | 沉稳专业 | 城市形象、资讯介绍、正式解说 |
| 云健（男声） | 热情有力 | 大气宣传、动感旅行、激昂内容 |
| 云夏（男声） | 亲切可爱 | 趣味介绍、轻松故事、卡通内容 |
| Aria（美式女声） | 积极自信 | 英文资讯、旅行介绍、故事叙述 |
| Jenny（美式女声） | 友善温柔 | 英文导览、温暖叙事、日常介绍 |
| Guy（美式男声） | 热情有力 | 英文宣传、动感旅行、激昂内容 |
| Christopher（美式男声） | 沉稳权威 | 英文正式解说、纪录片、资讯介绍 |
| Sonia（英式女声） | 友善积极 | 英式英语导览、轻松介绍、旅行旁白 |
| Ryan（英式男声） | 友善积极 | 英式英语旅行介绍、故事叙述、日常旁白 |

这些中文特点和建议用途依据 Edge 在线声线列表的 `VoicePersonalities`、`ContentCategories` 标签整理，是选声参考；实际听感会受台词、分镜情绪和语速影响。

固定声线用于该项目系统生成的所有旁白，不会被分镜情绪替换；现有情绪语调和自然语速控制继续有效。自动选择沿用原有行为：中文按分镜情绪选择声线，英文使用 `FREE_TTS_ENGLISH_VOICE` 配置，默认 Aria。

声线在创建项目时保存，刷新、任务重试、生成单个分镜及更新成片都会沿用。已有项目没有声线字段时按自动选择处理。讯飞暂时仍使用平台默认声线。用户手动替换的旁白音频继续优先使用。

## 接口与维护

- `GET /api/workbench/media-options`：Edge 配音服务的 `voices` 返回声线 `id`、`label`、`language`、`traits`（特点）、`description`（建议用途）。
- `POST /api/workbench/projects`：新增可选字段 `voiceName`，默认 `auto`，例如 `zh-CN-YunyangNeural`；与 `voiceProvider=edge`、`voiceLanguage=zh` 搭配使用。
- 项目详情和列表返回 `voiceName`，保留后台项目 ID。
- `projects.voice_name` 是可空列；项目现有 Hibernate `ddl-auto=update` 配置在后端重启时增加该字段。
- 声线目录统一维护在 `stage34_media_backend/src/main/java/com/example/travelvideo/service/EdgeVoiceCatalog.java`，前端选项和后端校验共用该目录，新增声线无需修改前端。
- 固定声线生成的缓存文件带有声线 ID，与自动声线、其他语言及其他声线的文件分开，避免复用错误旁白。

此次只增加前端和阶段三四的选择与调用参数，无需修改阶段二。Edge 支持 `--voice` 和声线列表查询，参考 [edge-tts 项目说明](https://github.com/rany2/edge-tts#changing-the-voice)。
