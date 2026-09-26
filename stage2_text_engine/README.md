# 🏯 浙江文旅AI自动生成系统

基于 **RAG + LLM 多智能体** 的浙江文旅视频文案/分镜脚本/海报文案自动生成系统。

## 系统架构

```
用户输入(城市/景区/主题/风格/时长)
    │
    ▼
┌──────────────┐    ┌──────────────────┐    ┌─────────────────┐
│  RAG 向量检索  │───▶│  统筹智能体(策划)  │───▶│  文案智能体(撰稿)  │
│ (114段文旅索引)│    └──────────────────┘    └─────────────────┘
└──────────────┘                                      │
                                                      ▼
┌─────────────────┐    ┌──────────────────┐    ┌─────────────────┐
│  前端展示页面     │◀───│  分镜智能体(拆分)  │───▶│ Pexels 图片向量匹配│
│ (分镜/文案/候选图)│    └──────────────────┘    │ (530张本地图片)   │
└─────────────────┘                              └─────────────────┘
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

### 3. 配置 DeepSeek

在项目根目录复制 `.env.example` 为 `.env`，在本机填写 `LLM_API_KEY`。该密钥仅供阶段二文案、分镜和海报文案使用；阶段三四图生视频改用独立的 `MINIMAX_API_KEY`。根目录 `.env` 已被 Git 忽略，阶段二目录下的 `.env` 也仍可用于单独配置。

```dotenv
LLM_API_KEY=你的DeepSeek API Key
LLM_API_BASE=https://api.deepseek.com/v1
LLM_MODEL=deepseek-chat
```

也可直接设置系统环境变量 `LLM_API_KEY`。DeepSeek 负责阶段二文案、分镜和海报文案，阶段三四的视频生成使用独立的视频模型配置。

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
stage2_text_engine/
├── run.py                     # 🔧 一键启动脚本
├── requirements.md            # 📋 需求功能清单
├── api_docs.md                # 📘 接口文档
├── .env.example               # ⚙️ 环境变量示例
├── backend/                   # 🖥️ 后端服务
│   ├── main.py                #   FastAPI 入口
│   ├── agent.py               #   LLM 多智能体模块
│   ├── pexels_search.py       #   分镜到本地图片的向量检索
│   ├── pexels_fetcher.py      #   可选的 Pexels 图片增量抓取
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
    ├── assets/img/            #   图片素材（166张浙江素材 + 530张Pexels）
    ├── assets/pexels_index/   #   530张图片的本地向量索引
    └── chroma_db/             #   114段文本向量索引（已构建）
```

## API 接口

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/generate` | 生成视频文案+分镜脚本 |
| POST | `/api/generate-poster` | 生成海报文案 |
| POST | `/api/search` | RAG 素材检索 |
| GET  | `/api/options` | 获取下拉框可选项 |
| GET  | `/api/health` | 健康检查 |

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
| LLM 调用 | DeepSeek OpenAI 兼容接口（deepseek-chat） |
| 前端 | 原生 HTML/CSS/JS（江南水墨风格） |
| 数据格式 | Pydantic v2 校验 |
