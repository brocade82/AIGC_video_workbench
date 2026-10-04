# 浙江文旅AI生成系统 — 接口文档

## 基础信息
- 协议：HTTP REST
- 格式：JSON
- 编码：UTF-8
- 默认端口：8080

---

## 1. 文案分镜生成

### POST /api/generate

**请求参数**
```json
{
  "city": "杭州",
  "scenic_spot": "西湖",
  "theme": "自然风光",
  "target_audience": "年轻人",
  "video_style": "唯美抒情",
  "duration": "30s",
  "custom_materials": "春天拍摄，强调柳树和桃花"
}
```

| 字段 | 类型 | 必填 | 说明 |
|-----|------|-----|------|
| city | string | 是 | 浙江地级市（杭州/宁波/温州/嘉兴/湖州/绍兴/金华/衢州/舟山/台州/丽水） |
| scenic_spot | string | 否 | 景区名称，为空则全景介绍该市 |
| theme | string | 是 | 自然风光/人文历史/非遗文化/美食/综合 |
| target_audience | string | 是 | 年轻人/家庭亲子/老年人/游客/商务 |
| video_style | string | 是 | 大气磅礴/唯美抒情/活泼快剪/纪实人文/科技感 |
| duration | string | 是 | 15s/30s/60s/90s/3min |
| custom_materials | string | 否 | 自定义补充素材文本 |

**响应格式**
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "title": "人间天堂·诗画西湖",
    "total_duration": "30s",
    "target_audience": "年轻人",
    "style": "唯美抒情",
    "city": "杭州",
    "scenic_spot": "西湖",
    "copywriting": "在杭州，有一座湖...",
    "storyboard": [
      {
        "shot_id": 1,
        "duration": "3s",
        "scene_type": "远景",
        "visual_description": "无人机航拍西湖全景，晨雾缭绕，三面云山环抱",
        "narration": "在杭州，有一座湖，藏着江南最美的诗意",
        "bgm_style": "轻柔古筝渐入",
        "transition": "淡入"
      }
    ],
    "rag_sources": [
      {
        "material_name": "西湖",
        "scene_type": "景区推荐",
        "snippet": "西湖，世界文化遗产、国家5A级景区..."
      }
    ]
  }
}
```

---

## 2. 素材检索

### POST /api/search

**请求参数**
```json
{
  "query": "西湖春天景色",
  "scene_type": "景区推荐",
  "top_k": 3
}
```

**响应格式**
```json
{
  "code": 0,
  "data": [
    {
      "material_name": "西湖",
      "scene_type": "景区推荐",
      "content": "...",
      "image_paths": ["assets/img/scenic/西湖/西湖荷花.jpg"]
    }
  ]
}
```

---

## 3. 城市/景区/非遗列表

### GET /api/options

返回前端下拉框所需的全部可选项。

**响应格式**
```json
{
  "code": 0,
  "data": {
    "cities": ["杭州", "宁波", "温州", ...],
    "scenic_spots": ["西湖", "雁荡山", "乌镇", ...],
    "themes": ["自然风光", "人文历史", "非遗文化", "美食", "综合"],
    "target_audiences": ["年轻人", "家庭亲子", "老年人", "游客", "商务"],
    "video_styles": ["大气磅礴", "唯美抒情", "活泼快剪", "纪实人文", "科技感"],
    "durations": ["15s", "30s", "60s", "90s", "3min"]
  }
}
```

---

## 4. 健康检查

### GET /api/health

```json
{"status": "ok", "rag_loaded": true, "model_configured": true}
```

## 5. 工作台接入更新（Schema 2.1）

生成响应直接返回视频对象，保留 `shot_type`、`prompt`、`start_time`、`end_time`、候选图及来源。新增 `schema_version: "2.1"`、`total_duration_seconds`、逐镜头 `duration_seconds`、`copywriting`、`subtitle_zh`、`subtitle_en`、`subtitle`（中文 `||` English）、`emotion`、`camera_movement`、转场信息及检索引用。请求支持 `aspect_ratio`：`16:9`、`9:16`、`1:1`，默认 `16:9`。

`POST /api/upload-materials` 使用 multipart 的 `files` 字段批量上传；`GET /api/materials` 返回 `{ "code": 0, "data": [...] }`，条目包含 `filename`、`kind`（image/text）、`size`，图片另有 `image_url`。`DELETE /api/materials/{kind}/{filename}` 移除后续生成参考文件。支持 JPG/JPEG/PNG/WebP/GIF 和 TXT/MD/TEXT；每批 20 个，图片单个 20 MB，文本单个 1 MB。重名保留两份，损坏文件整批拒绝。

上传文本优先用于视频文案，图片列在每个镜头候选列表前面；图片索引暂不可用时仍保留上传候选图。健康检查增加 `schema_version`。
