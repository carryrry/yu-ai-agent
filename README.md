# yu-ai-agent

本地可运行的 AI 客服与智能体项目。用户可以在前端完成情感咨询、约会地点规划，并在需要时转人工客服；后台用 Spring AI 调用本地大模型，结合知识库、Skills 和 MCP 服务完成回答。

详细启动步骤见 [使用手册](./使用手册.md)。

## 功能

- **AI 恋爱客服**：多轮对话、流式输出。普通情感问题走恋爱知识库；约会地点、路线、天气类问题走约会 Skill，并调用地图 MCP。
- **工单与人工客服**：AI 无法处理或用户要求转人工时创建工单。支持用户登录、工单分类、多客服接单、超时提醒、转接和邮件回执。
- **YuManus 智能体**：按 ReAct 方式拆解任务，可调用搜索、网页抓取、文件读写、资源下载和 PDF 生成等工具。
- **地图 MCP**：独立服务，提供地理编码、周边搜索、天气和路线查询。未配置高德 Key 时使用 OpenStreetMap / OSRM / Open-Meteo。
- **图片搜索 MCP**（可选）：按关键词检索配图，默认不启用。

## 技术栈

| 层级 | 选型 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3、Spring AI、Knife4j |
| 模型 | 本地 Ollama：`qwen2.5:14b` 对话，`nomic-embed-text` 向量化 |
| 知识库 | PostgreSQL + PgVector |
| 前端 | Vue 3、Vue Router、SSE |
| 扩展 | Skills 手册、MCP（地图 / 图片搜索） |

## 目录结构

```text
yu-ai-agent-total/
├── src/                          # 主后端：客服、RAG、工单、智能体
├── yu-ai-agent-frontend/         # Vue 前端
├── yu-map-mcp-server/            # 地图 MCP 服务
├── yu-image-search-mcp-server/   # 图片搜索 MCP 服务（可选）
├── docker-compose.yml            # 本地 PgVector
├── 使用手册.md                   # 启动与排错说明
└── README.md
```

## 页面入口

启动前端后访问：

| 页面 | 地址 |
| --- | --- |
| 首页 | http://localhost:3000/ |
| 恋爱客服 | http://localhost:3000/love-master |
| 超级智能体 | http://localhost:3000/super-agent |
| 人工客服台 | http://localhost:3000/cs-desk |

后端接口前缀：`http://localhost:8123/api`  
接口文档：`http://localhost:8123/api/swagger-ui.html`

## 本地启动

需要提前安装：JDK 21、Node.js 18+、Docker Desktop、Ollama。

先拉取模型：

```powershell
ollama pull qwen2.5:14b
ollama pull nomic-embed-text
```

推荐启动顺序：

1. 数据库：`docker compose up -d`
2. Ollama
3. 地图 MCP：端口 `8128`
4. 主后端：端口 `8123`
5. 前端：端口 `3000`

主后端当前默认启用 `local,pgvector`。地图 MCP 需要先于主后端启动，否则约会咨询查不到地图数据。

主后端示例：

```powershell
.\mvnw.cmd -DskipTests spring-boot:run
```

前端示例：

```powershell
cd yu-ai-agent-frontend
npm install
npm run dev
```

地图 MCP、图片搜索 MCP、端口占用和常见报错，见 [使用手册](./使用手册.md)。

## 配置说明

- 大模型和向量库地址在 `src/main/resources/application.yml`。
- 本地密钥放到 `src/main/resources/application-local.yml`，该文件不会提交到 Git。
- 工单回执默认写入 `tmp/mail-outbox`。如需真实发信，打开 `ticket.mail.enabled` 并配置 SMTP。
- 人工客服台默认账号见 `application.yml` 中的 `ticket.desk`，部署前请改成自己的账号密码。
- 地图服务如需高德数据，设置环境变量 `AMAP_MAPS_API_KEY`。

## 验证约会流程

打开恋爱客服页，发送：

```text
我在上海静安区，周末想和女朋友约会，附近有什么合适的地方？希望有吃饭和散步。
```

正常情况下会命中 `date-plan` Skill，调用地图 MCP，并返回地点、天气和通勤信息。普通恋爱沟通问题仍走知识库。
