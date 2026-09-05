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

## 2. 海报文案生成

### POST /api/generate-poster

**请求参数**
```json
{
  "city": "杭州",
  "scenic_spot": "西湖",
  "theme": "自然风光",
  "style": "国风",
  "custom_materials": ""
}
```

**响应格式**
```json
{
  "code": 0,
  "data": {
    "headline": "诗画西湖",
    "subtitle": "人间天堂，千年一梦",
    "body": "...",
    "tagline": "杭州·西湖",
    "style_keywords": ["水墨", "留白", "雅致"]
  }
}
```

---

## 3. 素材检索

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

## 4. 城市/景区/非遗列表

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

## 5. 健康检查

### GET /api/health

```json
{"status": "ok", "rag_loaded": true, "model_configured": true}
```
