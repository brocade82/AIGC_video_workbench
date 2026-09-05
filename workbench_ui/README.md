# AIGC 文旅短视频工作台（Vue 3）

阶段五前端已使用 Vue 3 重构，并接入 Java 工作台真实接口。

## 技术栈

- Vue 3 + TypeScript + Vite
- Element Plus + @element-plus/icons-vue
- Pinia + Vue Router
- Axios
- ECharts

## 页面

| 路由 | 页面 | 说明 |
| --- | --- | --- |
| `/generate` | 生成配置 | 参数表单、方案预览、创建后端项目并生成分镜 |
| `/tasks` | 任务中心 | 真实项目任务、素材生成、成片合成、重试与删除 |
| `/storyboard/:id` | 分镜工作台 | 从后端加载分镜并编辑文案、画面、配音等 |
| `/assets` | 素材库 | 上传素材、授权状态、待审核/受限管理 |
| `/videos` | 成片管理 | MP4 在线预览、文案编辑、下载 |
| `/compliance` | 合规中心 | 水印、授权、内容安全、联调记录 |
| `/system` | 系统设置 | 本地系统配置与演示状态 |

## 运行

```bash
pnpm install
pnpm dev
```

开发地址：`http://127.0.0.1:5173`

Vite 将 `/api`、`/data`、`/rag-assets` 代理到 `http://127.0.0.1:8081`。

## 生产构建

```bash
pnpm build
```

产物输出到 `workbench_ui/dist/`。Java 后端的 `application-demo.yml` 已优先托管该目录，因此打开 `http://127.0.0.1:8081` 即为 Vue 生产版本。

## 真实接口

任务数据来自：

```text
GET  /api/workbench/projects
POST /api/workbench/projects
GET  /api/workbench/projects/{id}
POST /api/workbench/projects/{id}/generate-media
POST /api/workbench/projects/{id}/render
GET  /api/workbench/jobs/{id}
```

素材、授权与水印接口见根目录 `docs/阶段五接口文档.md`。
