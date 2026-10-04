# 🏯 浙江文旅AI自动生成系统

基于 **RAG + LLM 多智能体** 的浙江文旅视频文案/分镜脚本自动生成系统。

## 系统架构

```
用户输入(城市/景区/主题/风格/时长)
    │
    ▼
┌──────────────┐    ┌──────────────────┐    ┌─────────────────┐
│  RAG 向量检索  │───▶│  统筹智能体(策划)  │───▶│  文案智能体(撰稿)  │
│ (38类文旅素材) │    └──────────────────┘    └─────────────────┘
└──────────────┘                                      │
                                                      ▼
┌─────────────────┐    ┌──────────────────┐
│  前端展示页面     │◀───│  分镜智能体(拆分)  │
│ (分镜脚本/文案)  │    └──────────────────┘
└─────────────────┘
```

## 快速开始

### 1. 环境准备

```bash
# Python 3.10+ 推荐
pip install -r backend/requirements.txt
```

### 2. 构建向量库（首次运行）

```bash
cd zj_wenlv_rag
python build_vector_db.py
cd ..
```

### 3. 配置 LLM API Key

```bash
# Windows CMD
set LLM_API_KEY=your-api-key

# Windows PowerShell
$env:LLM_API_KEY="your-api-key"

# Linux / Mac
export LLM_API_KEY=your-api-key
```

默认使用 DeepSeek API（`https://api.deepseek.com/v1`），也可在 `backend/config.py` 中修改为其他 OpenAI 兼容接口。

### 4. 启动服务

```bash
python run.py
```

浏览器访问：
- **前端页面**：http://localhost:8080/
- **API 文档**：http://localhost:8080/docs (Swagger UI)

### 5. 可选参数

```bash
python run.py --port 8080        # 指定端口
python run.py --rebuild          # 重建向量库后启动
python run.py --no-reload        # 生产模式（禁用热重载）
```

## 项目结构

```
ai文旅自动生成项目/
├── run.py                     # 🔧 一键启动脚本
├── requirements.md            # 📋 需求功能清单
├── api_docs.md                # 📘 接口文档
├── .env.example               # ⚙️ 环境变量示例
├── backend/                   # 🖥️ 后端服务
│   ├── main.py                #   FastAPI 入口
│   ├── agent.py               #   LLM 多智能体模块
│   ├── rag_service.py         #   RAG 检索服务
│   ├── storyboard_schema.py   #   结构化数据模型
│   ├── config.py              #   全局配置
│   └── requirements.txt       #   Python 依赖
├── frontend/                  # 🎨 前端页面
│   ├── index.html             #   主页面
│   ├── styles.css             #   样式（江南水墨风）
│   └── app.js                 #   交互逻辑
└── zj_wenlv_rag/              # 📚 文旅 RAG 数据底座
    ├── build_vector_db.py     #   向量库构建
    ├── test_rag_search.py     #   RAG 检索测试
    ├── data/                  #   文本素材（38个文件）
    │   ├── city/              #   11 个浙江城市
    │   ├── scenic/            #   15 个核心景区
    │   └── intangible/        #   12 项非遗文化
    ├── assets/img/            #   图片素材（166 张旧素材 + 530 张 Pexels）
    └── chroma_db/             #   向量索引（已构建）
```

## API 接口

2026-10-03 工作台接入更新：此项目作为阶段二源码基线，提供原生页面、文案分镜、资料检索与素材上传接口；增加 Schema 2.1、逐镜头文案/双语字幕、精确总时长、持久上传列表与移除。源码同步到 `../stage2_text_engine` 运行，完整说明见 [工作台接入说明](../docs/STAGE2_REPLACEMENT.md)。

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/generate` | 生成视频文案+分镜脚本 |
| POST | `/api/search` | RAG 素材检索 |
| GET  | `/api/options` | 获取下拉框可选项 |
| GET  | `/api/health` | 健康检查 |
| POST | `/api/upload-materials` | 图片/文本批量持久上传 |
| GET | `/api/materials` | 已上传素材列表 |
| DELETE | `/api/materials/{kind}/{filename}` | 移除后续生成参考素材 |

详见 [api_docs.md](api_docs.md)

## 覆盖的浙江文旅资源

- **11个城市**：杭州、宁波、温州、嘉兴、湖州、绍兴、金华、衢州、舟山、台州、丽水
- **15个5A景区**：西湖、千岛湖、西溪湿地、雁荡山、乌镇、西塘、南浔、普陀山、神仙居、天台山、仙都、江郎山、横店影视城、台州府城、云和梯田
- **12项非遗**：越剧、龙泉青瓷、东阳木雕、瓯塑、湖笔、绍兴黄酒、蓝夹缬、庆元木拱桥、杭罗织造、金华火腿、龙泉宝剑、青田石雕

## 技术栈

| 层级 | 技术 |
|------|------|
| 向量检索 | ChromaDB / BGE-small-zh-v1.5 / NumPy |
| 后端框架 | FastAPI + Uvicorn |
| LLM 调用 | OpenAI 兼容接口（适配 DeepSeek/智谱/千问等） |
| 前端 | 原生 HTML/CSS/JS（江南水墨风格） |
| 数据格式 | Pydantic v2 校验 |
