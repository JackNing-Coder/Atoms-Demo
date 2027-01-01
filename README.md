# Atoms Demo — AI 对话生成可运行网页应用平台

> 对标 [atoms.dev/dashboard](https://atoms.dev/dashboard) 的最小可用产品（MVP）：**无需注册**，在对话框里用自然语言描述应用，系统调用大模型生成真实的前端工程代码，在服务端 Docker 沙箱中执行真实 `npm run build`，把构建产物托管为可访问页面，并支持版本管理、构建失败 AI 修复、一键发布分享与源码导出。

更多设计与验证细节见 `doc/` 目录：

| 文档 | 内容 |
|---|---|
| [doc/实现思路与关键取舍.md](doc/实现思路与关键取舍.md) | 总体架构、关键取舍（D1~D14）、核心时序、接口清单 |
| [doc/当前完成程度.md](doc/当前完成程度.md) | 完成度矩阵、已知局限、测试与验收记录 |
| [doc/部署运行说明.md](doc/部署运行说明.md) | 阿里云 ECS 从零部署、验证清单、演示路径、运维与故障排查 |
| [doc/后续扩展与优先级.md](doc/后续扩展与优先级.md) | 演进路线与 P0/P1/P2 优先级 |

---

## 1. 功能特性

### 核心主流程（P0）

- **匿名身份**：首次访问自动签发匿名 Token（`localStorage.atomsAnonToken`），网关统一校验并注入真实 `X-Anon-Id`，资源归属不匹配统一 404。
- **对话式代码生成**：`POST /api/chat/messages` 以 SSE 流式返回（`message.delta` / `message.status` / `build.status` / `version.created` / `error`），模型输出结构化文件树 JSON（首轮全量生成、追问为 `create/update/delete` 增量补丁）。
- **服务端真实构建与预览**：默认 React 18 + Vite + antd 模板（Vue3 模板保留但默认隐藏），构建任务经 Kafka 投递、由一次性 Docker 沙箱（无网络、非 root、只读根文件系统、1G/1c/256 pids）执行 `vite build`，产物托管在 `18081/preview/{projectId}/{versionId}/`。
- **项目工作台**：三栏布局（对话流 / 预览 iframe / 代码 Monaco / 构建日志），版本列表可切换预览。
- **版本管理**：每次成功构建生成不可变快照版本；支持点击版本卡切换预览、回滚到任意历史版本并重建；旧产物默认保留最近 5 个版本。
- **成本与滥用保护**：每日生成配额（默认 30 次/日，超限 429 `QUOTA_EXCEEDED`）、同项目生成互斥（409 `GENERATION_IN_PROGRESS`）、网关两层限流（匿名 5 次/分 + 来源 IP 30 次/分）。

### 延展能力（P1）

- **构建失败 Issue Report + AI 修复**：展示失败摘要与完整日志，可重试构建；AI 读取日志尾部与当前文件树输出补丁修复并自动重建，单个失败任务默认上限 3 次（409 `REPAIR_LIMIT_REACHED`）。
- **发布分享**：一键发布为 `18081/p/{slug}/` 公网可访问（12 位 Base62 随机 slug，重发复用 slug，取消发布即 404）。
- **源码导出**：按版本导出源码 ZIP（不含 `node_modules`/`dist`），文件名经清洗。
- **模型降级链**：默认 `qwen4-max → glm-5.4 → kimi-k3.1-pro`，每模型最多 2 次尝试，全部失败时消息置 `FAILED` 且工作文件树保持不变。
- **补偿与自愈**：`BuildCompensationScanner` 重投超时 `QUEUED` 任务、清理长时间 `BUILDING` 任务；Kafka 重复投递幂等；`ArtifactCleanupJob` 清理旧产物；`UsageEventConsumer` 异步统计每日用量。

### 明确不做（范围外）

注册登录 / 协作权限 / Discover 广场 / Connectors / 计费套餐 / 控制台可视化框架选择器（默认 React 18 + antd，Vue3 仅保留隐藏调试入口）/ 每项目独立常驻后端进程（B2）/ HTTPS 域名备案 / K8s 与 Rancher 实际部署。详见 `doc/当前完成程度.md`。

---

## 2. 总体架构

```
浏览器
  │  http://<IP>（80，控制台）        http://<IP>:18081（只读静态托管）
  ▼                                    ▼
Nginx（80：前端 static + /api  反代；18081：只读托管 /preview 与 /p）
  │
  ▼
Gateway :8080（Spring Cloud Gateway）
  ├─ AnonAuthFilter：校验 X-Anon-Token → 覆写 X-Anon-Id；屏蔽 /api/internal/**；
  │                  POST /api/chat/messages Redis 固定窗口限流
  ├─ SentinelRateLimitConfig：chat-route 按 X-Anon-Id(5/min) 与 IP(30/min) 限流
  │
  ├─ /api/chat/**、/api/projects/*/messages ───────► chat-service :8082
  ├─ /api/projects/**（匿名会话/版本/发布/导出）──► project-service :8081
  └─ /api/build/** ────────────────────────────────► builder-service :8083
                                                         │ docker-socket-proxy :2375
                                                         ▼
                                                  Docker 沙箱容器（一次性构建）
```

**技术栈**

| 层 | 技术 |
|---|---|
| 后端 | Java 17、Spring Boot 3.2.5、Spring Cloud 2023.0.1、Spring Cloud Alibaba 2023.0.1.0（Nacos + Sentinel）、Spring Cloud Gateway、JdbcTemplate（MyBatis 风格仓库） |
| 控制台前端 | Vue 3 `<script setup>`、Vite 5、Vue Router 4、Pinia、axios、Monaco Editor |
| 生成应用模板 | 默认 React 18 + Vite 5 + antd v5 + @ant-design/icons；Vue 3 + Vite 5 + Element Plus 保留并隐藏 |
| 中间件 | MySQL 8.0（9 张表）、Redis 7（缓存/限流/配额/锁）、Kafka 3.8 KRaft（3 个 topic）、Nacos 2.3（注册与配置中心） |
| 构建沙箱 | Docker + `docker-socket-proxy`，镜像 `atoms-builder-image`（node:20-alpine + 双框架白名单依赖预烘焙 `node_modules-vue`/`node_modules-react`，离线构建） |
| 部署 | 单机 Docker Compose（10 容器），阿里云 ECS 4C8G / 40GB，HTTP 直连 IP |
| LLM | 阿里云百炼 OpenAI 兼容端点（`/chat/completions`，流式 + `response_format=json_object`） |

**端口约定**

| 端口 | 用途 | 是否对公网开放 |
|---|---|---|
| 80 | 控制台静态页面 + `/api/**` 反代到 Gateway | 是 |
| 18081 | 只读托管 `/preview/{projectId}/{versionId}/` 与 `/p/{slug}/` | 是 |
| 8080 / 8081 / 8082 / 8083 | gateway / project / chat / builder | 否（Compose 内部网络） |
| 3306 / 6379 / 9092 / 8848 / 2375 | MySQL / Redis / Kafka / Nacos / docker-socket-proxy | 否 |

> 控制台（80）与生成应用（18081）刻意跨源，防止生成代码读取控制台 `localStorage` 中的匿名 Token；预览 iframe 额外带 `sandbox="allow-scripts allow-same-origin allow-forms"`。

---

## 3. 代码结构

```
Atoms-Demo/
├── backend/                          # 后端 Maven 多模块（Java 17）
│   ├── pom.xml                       # 父 POM：依赖版本统一管理（Spring Boot / Cloud / Alibaba）
│   ├── Dockerfile                    # 通用后端镜像：ARG SERVICE 指定打包模块（先单服务顺序构建）
│   ├── atoms-common/                 # 公共库（所有服务共享，非可运行服务）
│   │   └── src/main/
│   │       ├── java/com/atoms/common/
│   │       │   ├── api/              # ApiResponse 统一返回体、BizException、GlobalExceptionHandler
│   │       │   ├── auth/             # AuthHeaders（X-Anon-Token / X-Anon-Id 等头常量）
│   │       │   ├── client/           # BuilderInternalClient（内部创建构建任务 HTTP 客户端）
│   │       │   ├── json/             # JsonUtil
│   │       │   ├── llm/              # LlmClient、OpenAiCompatLlmClient、ModelFallbackRunner（降级链）
│   │       │   ├── model/            # Project/ProjectFile/Message/BuildJob/AppVersion/Publish/RepairAttempt
│   │       │   ├── prompt/           # PromptTemplates（首轮生成 / 追问补丁 / AI 修复 提示词与上下文拼装）
│   │       │   ├── repo/             # 基于 JdbcTemplate 的仓库层（9 个 Repo + DbTime）
│   │       │   ├── tree/             # Framework（VUE/REACT 唯一事实源）、FileTreeValidator 路径安全与大小校验、
│   │       │   │                     # PatchApplier 原子补丁、TreeMerge 构建前保护模板文件、TemplateFiles、FileTreeCodec
│   │       │   └── util/             # FsUtil、IdGen
│   │       └── resources/template/   # 初始模板文件：template/vue/** 与 template/react/**（各 6 个文件）
│   │   └── src/test/                 # 38 个单测：ModelFallbackRunnerTest / FileTreeValidatorTest / PatchApplierTest /
│   │                                 # TreeMergeTest / PromptTemplatesTest / FrameworkTest / TemplateDriftTest
│   ├── atoms-gateway/                # :8080 统一入口
│   │   └── src/main/java/com/atoms/gateway/
│   │       ├── filter/AnonAuthFilter.java        # Token 校验、覆写 X-Anon-Id、屏蔽内部接口、限流
│   │       ├── config/SentinelRateLimitConfig.java # Sentinel 网关流控规则
│   │       └── GatewayApplication.java
│   ├── atoms-project-service/        # :8081 匿名会话、项目、版本、发布、导出、清理任务、用量落库
│   │   └── src/main/java/com/atoms/project/
│   │       ├── controller/           # AnonymousController、InternalAnonymousController、
│   │       │                         # ProjectController、VersionController、PublishController、ExportController
│   │       ├── service/              # AnonymousService、ProjectService、VersionService、PublishService、ExportService
│   │       ├── messaging/            # KafkaTopicConfig、UsageEventConsumer（消费 atoms.usage.event）
│   │       ├── job/ArtifactCleanupJob.java       # 每小时清理每项目保留最近 5 个版本的 preview 产物
│   │       ├── config/ProjectConfig.java
│   │       └── src/test/             # 9 个单测：ProjectServiceTest / ExportServiceTest
│   ├── atoms-chat-service/           # :8082 SSE 对话生成主链路
│   │   └── src/main/java/com/atoms/chat/
│   │       ├── controller/           # ChatController（返回 SseEmitter）、MessageController（对话历史）
│   │       ├── service/              # ChatService、GenerationLock（Redis 锁）、QuotaService（配额）
│   │       ├── config/ChatConfig.java
│   │       └── src/test/             # 17 个单测：ChatServiceTest / GenerationLockTest / QuotaServiceTest
│   ├── atoms-builder-service/        # :8083 Kafka 消费构建任务、沙箱调度、AI 修复
│   │   └── src/main/java/com/atoms/builder/
│   │       ├── messaging/            # BuildJobConsumer（消费 atoms.build.request）、BuildEventPublisher（结果）
│   │       ├── service/              # BuildOrchestrator（状态机/事务/产物落盘）、BuildJobService、RepairService
│   │       ├── client/SandboxClient.java         # 经 docker-socket-proxy 管理一次性构建容器
│   │       ├── job/BuildCompensationScanner.java # 补偿扫描：重投 QUEUED / 清理长时间 BUILDING
│   │       ├── controller/           # BuildJobController（状态/日志/重试/修复）、InternalBuildController（创建任务）
│   │       ├── config/BuilderConfig.java
│   │       └── src/test/             # 13 个单测：RepairServiceTest / BuildOrchestratorTest / SandboxClientTest
│   └── (各模块 src/main/resources/application.yml：端口、数据源、Redis、Kafka、Nacos 兜底配置)
│
├── frontend/                         # 控制台前端（Vue3 + Vite，与生成应用框架无关）
│   ├── package.json                  # scripts：dev / build / preview
│   ├── vite.config.js                # 开发代理 /api → localhost:8080；Monaco 独立分包；emptyOutDir
│   ├── index.html
│   └── src/
│       ├── api/                      # http.js（axios 封装、自动签发 Token、401 重签重试）
│       │                             # chatStream.js（fetch + ReadableStream 手动解析 SSE）
│       │                             # projects.js（项目/版本/发布/导出/构建接口）
│       ├── components/               # ChatPanel（消息流、版本卡、状态徽标、输入框）
│       │                             # PreviewPane（预览/代码/日志三 tab）
│       │                             # CodeView（Monaco + 文件树）、IssueReport（失败报告与 AI 修复）
│       │                             # PublishDialog（发布/复制链接降级）、VersionCard、VersionList
│       ├── views/                    # Dashboard.vue（项目列表/新建/重命名/删除）
│       │                             # Workspace.vue（工作台三栏、顶部操作栏）
│       ├── utils/format.js           # 18081 预览/发布 URL 拼接、copyText 非 HTTPS 降级
│       ├── router/index.js           # /（Dashboard）、/projects/:id（Workspace）
│       ├── App.vue / main.js / style.css
│
├── deploy/                           # 部署编排
│   ├── docker-compose.yml            # 10 服务：mysql/redis/kafka/nacos/docker-socket-proxy/gateway/
│   │                                 # project/chat/builder/nginx（mem_limit + 日志轮转）
│   ├── .env.example                  # 环境变量模板（复制为 .env 使用，.env 已 gitignore）
│   ├── mysql/init.sql                # 建库 atoms 与 9 张表（IF NOT EXISTS，可重复执行；project 含 framework 列）
│   ├── mysql/migrations/             # 存量库迁移脚本：20261231_add_project_framework.sql
│   ├── nacos/atoms-common.yaml       # 共享配置：LLM、默认/启用框架、依赖白名单（说明性）、超时、配额、修复上限、产物保留数
│   └── nginx/nginx.conf              # 80 控制台+API 反代（SSE 关缓冲）；18081 只读静态托管
│
├── sandbox/
│   ├── Dockerfile                    # atoms-builder-image：node:20-alpine + 双框架白名单依赖预烘焙
│   │                                 # （/opt/atoms/node_modules-vue 与 node_modules-react 物理隔离）
│   ├── template-react-vite/          # 默认 React 18 + Vite + antd 模板工程（6 个文件）
│   └── template-vue-vite/            # Vue3 + Vite + Element Plus 模板工程（6 个文件，隐藏保留）
│
├── doc/                              # 交付文档（需求 / 实现思路 / 完成程度 / 部署运行 / 后续扩展）
├── openspec/                         # OpenSpec 规格与变更（proposal / design / tasks / 8 个 spec）
├── .atoms-ssh/ssh_exec.py            # ECS 远程执行辅助脚本
└── .gitignore                        # 排除 target/、node_modules/、dist/、deploy/.env 等
```

**后端模块职责一览**

| 模块 | 运行端口 | 职责 |
|---|---|---|
| `atoms-common` | - | 统一返回体与异常处理、头常量、文件树校验/补丁/模板合并、LLM 客户端与降级链、提示词模板、JDBC 仓库层、数据模型 |
| `atoms-gateway` | 8080 | 统一入口、匿名 Token 校验与身份头注入、内部接口屏蔽、两层限流、路由转发 |
| `atoms-project-service` | 8081 | 匿名会话签发、项目 CRUD、工作文件树、版本列表/文件/回滚、发布/取消、源码导出、旧产物清理、用量事件落库 |
| `atoms-chat-service` | 8082 | SSE 对话生成主链路、配额扣减、同项目互斥锁、模型降级、增量补丁应用、触发构建并轮询推送状态 |
| `atoms-builder-service` | 8083 | Kafka 消费构建任务、Docker 沙箱调度、构建状态机、产物落盘、补偿扫描、构建日志/重试、AI 修复 |

---

## 4. 核心业务逻辑

### 4.1 匿名身份与归属校验

1. 前端首次加载无 `atomsAnonToken` 时调用 `POST /api/anonymous/session`，服务端签发 token 并写入 `anonymous_user`，有效 token 则复用（返回 `reused: true`）。
2. 所有业务请求携带 `X-Anon-Token`。Gateway 的 `AnonAuthFilter` 以 Redis 缓存（1h）+ 回调 `project-service /api/internal/anonymous/validate` 校验 token，通过后**移除客户端传入的 `X-Anon-Id` 并覆写为真实 anonId**，下游只信任网关注入。
3. 校验失败返回 `401 ANON_TOKEN_INVALID`，前端收到 401 自动重签并重试一次。
4. 服务层所有查询/写入强制带 `anon_id` 归属校验，不匹配统一返回 `404`（不泄露资源是否存在）。

### 4.2 对话生成 → 构建 → 版本（核心主链路）

```
用户输入 ─POST /api/chat/messages─► Gateway（Token 校验 → X-Anon-Id → 限流）
  ─► chat-service：
      校验项目归属与内容（≤4000 字）
      → GenerationLock 获取互斥锁（Redis，TTL 600s，同项目并发生成返回 409）
      → QuotaService 扣减每日配额（Redis INCR，默认 30 次/日，超限 429 且不调模型）
      → 写入 USER 消息 + ASSISTANT(STREAMING) 占位消息
      → 返回 SseEmitter（300s），后台线程：
          PromptTemplates 组装上下文（系统提示 + 模板说明 + 当前文件树 + 最近对话）
          ModelFallbackRunner 按 LLM_MODELS 顺序调用（流式 message.delta 逐字推送）
          校验输出 JSON → PatchApplier 原子应用（失败整体回退，不污染文件树）
          → TreeMerge 保护 package.json / vite.config.js → 写回 project_file
          → 更新消息为 BUILDING；调 builder 内部接口创建 build_job(QUEUED) 并投递 Kafka
          → SSE 推送 build.status；轮询 build_job（最长 240s）
  ◄─ builder-service 消费 atoms.build.request：
      Redis 构建锁 → markBuilding（条件更新）→ SandboxClient 创建沙箱容器
      → 执行 `ln -s /opt/atoms/node_modules-<vue|react> ...; npm run build`（超时 120s kill）
      → 成功事务：插入 version(seq+1) / build_job=BUILT / project 指针更新 / message=DONE
      → 产物落盘 /data/atoms/preview/{projectId}/{versionId}/
  ─► chat-service 轮询到 BUILT：SSE 推送 version.created，释放互斥锁
  ─► 前端收到 version.created：刷新版本列表并切换到新版本预览
```

### 4.3 结构化输出协议与校验

- **首轮生成**：`{"files":[{"path":"src/App.jsx","content":"..."}],"deps":["react","antd"],"summary":"..."}`（Vue 项目为 `src/App.vue` 与 `deps:["vue","element-plus"]`）
- **追问修改（增量补丁）**：`{"ops":[{"op":"create|update|delete","path":"...","content":"..."}],"summary":"..."}`
- `FileTreeValidator`：按项目框架（`Framework` 枚举）校验扩展名与依赖；禁止 `..` / 绝对路径 / 非法扩展名；文件数 ≤60、单文件 ≤128KB、`deps` ⊆ 框架依赖白名单（React：`react`、`react-dom`、`react-router-dom`、`antd`、`@ant-design/icons`、`axios`、`echarts`、`dayjs`，允许 `.jsx` 且拒绝 `.vue`；Vue：`vue`、`vue-router`、`pinia`、`axios`、`element-plus`、`echarts`、`dayjs`）。
- **框架配置**：新建项目默认框架由 Nacos `atoms.default-framework`（默认 `REACT`）决定，`atoms.frameworks.enabled`（默认 `REACT,VUE`）控制可用框架；`atoms-common` 的 `Framework` 枚举是模板、扩展名与依赖白名单的唯一事实源。
- `PatchApplier`：原子应用 `create/update/delete`，任一操作失败整体回退。
- `TreeMerge.mergeForBuild`：构建前强制保护 `package.json` / `vite.config.js` 不被模型改写。
- 上下文预算：总上下文超 60000 字符做摘要/截断，单文件超 20000 字符截断。

### 4.4 模型降级

- `ModelFallbackRunner` 依次尝试 `LLM_MODELS` 中的模型，每个模型最多 2 次；每次重试/降级向前端推送 `message.delta` 并带 `reset=true` 清空不可信片段。
- 全部失败：消息置 `FAILED`，工作文件树不变，错误经 SSE `error` 事件返回。
- API Key 仅由服务端环境变量 `LLM_API_KEY` 注入，不写库、不入仓库、不下发前端。

### 4.5 数据模型与构建状态机

9 张表：`anonymous_user`、`project`、`project_file`、`message`、`build_job`、`version`、`publish`、`repair_attempt`、`usage_daily`。**`build_job` 是构建状态的唯一真源**，Kafka 仅做投递解耦。

```
QUEUED --markBuilding--> BUILDING --成功事务--> BUILT（生成 version，seq+1）
                            │
                            ├──> FAILED --(retry 重置 / repair 新建任务)--> QUEUED
                            └──> CANCELLED（补偿扫描清理长时间 BUILDING）
```

- **工作文件树 vs 版本**：`project_file` 是"当前编辑态"，模型每轮只对它做增量补丁；`version` 仅构建成功后生成，持有不可变 `file_snapshot` 与产物相对路径，`(project_id, seq)` 唯一。
- **构建成功单事务**：插入 `version` → `build_job=BUILT` 写产物路径与日志 → `project` 更新 `current_version_id`/`preview_version_id` 并清除活动构建任务 → 关联 `message` 置 `DONE` 并写 `version_id`。
- **构建失败**：不改版本指针，前端保留旧版本预览并展示 Issue Report。
- **幂等与补偿**：消费者并发 1 + Redis 锁 `atoms:build:lock:{versionKey}` + `build_job.version_key` 唯一约束；`BuildCompensationScanner` 定时重投超时 `QUEUED`、标记长时间无结果的 `BUILDING` 为失败。

### 4.6 版本回滚 / Issue Report 与 AI 修复 / 发布 / 导出

- **回滚**：以目标版本快照覆盖工作文件树 → 写 `msg_type=ROLLBACK` 消息 → 创建 `source=ROLLBACK` 构建任务 → 成功后生成递增的新版本，历史版本全部保留。
- **AI 修复**：仅允许对 `FAILED` 任务发起；取 `log_text` 尾部 6KB + 当前文件树 → `PromptTemplates.repair` → 模型输出 `ops` 补丁 → 校验/原子应用/`TreeMerge` → 写回工作文件树 → 记录 `repair_attempt` → 新建 `build_job(source=REPAIR)`。每失败任务上限 3 次（409 `REPAIR_LIMIT_REACHED`），Redis 锁 `atoms:repair:lock:{jobId}` 互斥（并发重复触发返回 `ignored=true`）。
- **发布**：每项目一条发布记录，slug 为 12 位 Base62 随机串且全局唯一；发布时复制当前成功版本 `dist` 到 `/data/atoms/published/{slug}/`；重发复用同一 slug 替换内容；取消发布置 `active=false` 并删除目录。
- **导出**：基于版本 `file_snapshot` 打包 ZIP（仅源码，不含 `node_modules`/`dist`），文件名 `{清洗后的项目名}-v{seq}.zip`。
- **旧产物保留**：`ArtifactCleanupJob` 每小时清理，每项目保留最近 5 个版本 preview 产物；更早版本记录仍在（`artifactAvailable=false`，源码仍可在代码视图查看）；发布目录不受影响。

### 4.7 构建沙箱安全

- builder-service 仅经 `docker-socket-proxy`（只放行 containers/images 相关 API，禁用 exec/network/volumes/system/auth/version/info 等）访问 Docker Engine，**不挂载 `/var/run/docker.sock`**。
- 一次性构建容器参数：`NetworkMode=none`、`Memory=1g`、`MemorySwap=1g`、`NanoCpus=1`、`PidsLimit=256`、`ReadonlyRootfs=true` + `Tmpfs /tmp 64m`、`User=1000:1000`、`no-new-privileges`、`NODE_OPTIONS=--max-old-space-size=768`、仅挂载 `/data/atoms/build-tmp/{jobId}:/workspace:rw`。
- 依赖来自镜像只读缓存 `/opt/atoms/node_modules-vue` 与 `/opt/atoms/node_modules-react`（双框架白名单依赖预烘焙、物理隔离），按项目框架软链为 `/workspace/node_modules`，构建**无需联网**。
- 超时 120s（`BUILD_TIMEOUT_SECONDS`）由 builder 轮询发现后 kill 容器；无论成败都在 `finally` 中强删容器并清理临时目录；日志清洗 ANSI/PTY 转义后取尾部写入 `build_job.log_text`。

### 4.8 配额与限流（两层防线）

| 层 | 位置 | 规则 | 超限响应 |
|---|---|---|---|
| 网关固定窗口 | `AnonAuthFilter`（Redis） | 匿名 5 次/分、IP 30 次/分（仅 `POST /api/chat/messages`） | 429 `RATE_LIMITED` |
| Sentinel 网关流控 | `SentinelRateLimitConfig` | `chat-route` 按 `X-Anon-Id` 与客户端 IP | 429 `RATE_LIMITED` |
| 每日配额 | `chat-service QuotaService` | Redis `atoms:quota:{anonId}:{yyyyMMdd}`，默认 30 次/日（TTL 2 天） | 429 `QUOTA_EXCEEDED`，不调模型 |

放行后由 chat-service 发送 `atoms.usage.event`，project-service 的 `UsageEventConsumer` 异步写入 `usage_daily` 审计。限流侧遇 Redis 异常宁可放行（可用性优先），Token 校验侧遇异常拒绝（防伪造）。

### 4.9 关键 Redis Key

| Key | 用途 |
|---|---|
| `atoms:quota:{anonId}:{yyyyMMdd}` | 每日配额计数 |
| `atoms:gen:lock:{projectId}` | 同项目生成互斥锁（TTL 600s） |
| `atoms:build:lock:{versionKey}` | 构建幂等锁 |
| `atoms:repair:lock:{jobId}` | AI 修复互斥锁（TTL 180s） |

### 4.10 Kafka Topic

| Topic | 生产者 → 消费者 | 内容 |
|---|---|---|
| `atoms.build.request` | chat/project → builder | 构建任务请求 |
| `atoms.build.result` | builder → （结果通知） | 构建结果 |
| `atoms.usage.event` | chat → project | 用量事件（写 `usage_daily`） |

### 4.11 前端交互要点

- `ChatPanel` 以服务端消息为真源（`GET /api/projects/{id}/messages`），刷新后可恢复失败提示（最后一条助手消息 `FAILED` 且有 `buildJobId`）或恢复进行中构建的轮询（每 1.5s 轮询 `GET /api/build/jobs/{id}`，最长 240s）；构建终态通过 `sync-failure`/`version-created` 事件同步给 `Workspace`。
- 预览 iframe 指向 `http://<host>:18081/preview/{projectId}/{versionId}/`（URL 必带 `versionId` 防止缓存串版本），构建成功后自动刷新。
- `IssueReport`：失败摘要、展开完整日志、重试构建、AI 修复、达上限提示；修复/重试成功构建完成后自动清除。
- `PublishDialog`：复制链接在非 HTTPS 下 `navigator.clipboard` 不可用时降级 `document.execCommand('copy')`。
- 版本切换：点击对话中的版本卡或右侧 `VersionList` 切换预览版本。

---

## 5. 使用方法

### 5.1 完整部署（推荐）

按 [doc/部署运行说明.md](doc/部署运行说明.md) 在阿里云 ECS（4C8G / 40GB，建议 Ubuntu 22.04 或 Alibaba Cloud Linux 3/4）从零部署，核心步骤如下：

```bash
# 1) 前置：Docker + Compose v2、2G swap、安全组仅放行 22/80/18081
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile

# 2) 上传代码到 /opt/atoms-demo，准备数据目录
sudo mkdir -p /data/atoms/preview /data/atoms/published /data/atoms/build-tmp
sudo chmod 755 /data/atoms /data/atoms/preview /data/atoms/published
sudo chmod 1777 /data/atoms/build-tmp

# 3) 构建前端产物（Nginx 直接挂载 frontend/dist）
cd /opt/atoms-demo/frontend && npm install --no-audit --no-fund && npm run build

# 4) 构建沙箱镜像（不在 compose 内，需单独构建一次；烘焙 node_modules-vue 与 node_modules-react 双目录）
cd /opt/atoms-demo && docker build -t atoms-builder-image:latest sandbox/

# 5) 配置环境变量（.env 不入库，保持 LF 换行）
cd /opt/atoms-demo/deploy && cp .env.example .env && chmod 600 .env
sed -i 's/\r$//' .env && vi .env   # 填 MySQL/Redis 密码与真实 LLM_API_KEY

# 6) 启动中间件并等待 healthy
docker compose up -d mysql redis kafka nacos docker-socket-proxy && docker compose ps

# 6.5) 存量库迁移（仅已有 mysql-data 卷的环境需要；全新盘由 init.sql 直接建含 framework 列的表）
docker exec -i atoms-mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" atoms \
  < /opt/atoms-demo/deploy/mysql/migrations/20261231_add_project_framework.sql

# 7) 导入 Nacos 配置 atoms-common.yaml（见部署文档 4.3 的 docker cp + curl 命令；含 default-framework 与 frameworks.enabled）

# 8) 逐个构建后端服务（不要并发构建，避免 BuildKit cache 锁竞争）
docker compose build gateway && docker compose build project-service \
  && docker compose build chat-service && docker compose build builder-service
docker compose up -d
```

**环境变量（`deploy/.env`）**

| 变量 | 说明 | 默认 |
|---|---|---|
| `MYSQL_ROOT_PASSWORD` | MySQL root 密码（各服务共用连接） | 自定义强密码 |
| `REDIS_PASSWORD` | Redis requirepass | 自定义强密码 |
| `LLM_BASE_URL` | OpenAI 兼容端点 | `https://dashscope.aliyuncs.com/compatible-mode/v1` |
| `LLM_API_KEY` | 模型 API Key，仅服务端使用 | `sk-...` |
| `LLM_MODELS` | 模型降级链（逗号分隔，按序降级） | `qwen4-max,glm-5.4,kimi-k3.1-pro` |
| `QUOTA_DAILY_LIMIT` | 每匿名身份每日生成次数上限 | `30` |
| `BUILD_TIMEOUT_SECONDS` | 单次沙箱构建超时（秒） | `120` |
| `REPAIR_MAX_ATTEMPTS` | 单个失败构建的 AI 修复上限 | `3` |
| `ARTIFACT_RETAIN_VERSIONS` | 每项目保留的旧版本产物个数 | `5` |
| `CHAT_RATE_ANON_PER_MIN` | 按匿名身份限流（次/分钟） | `5` |
| `CHAT_RATE_IP_PER_MIN` | 按来源 IP 限流（次/分钟） | `30` |

> 默认生成框架与启用列表不在 `.env` 中，而是在 Nacos `atoms-common.yaml` 配置：`atoms.default-framework`（默认 `REACT`）与 `atoms.frameworks.enabled`（默认 `REACT,VUE`），详见 `doc/部署运行说明.md`。

### 5.2 访问与使用（浏览器）

访问 `http://<公网IP>/`（80 端口省略）：

1. **Dashboard**：首次自动签发匿名 Token，展示项目列表；新建/重命名/删除项目（新建后停留在列表，点击进入工作台）。
   - **隐藏调试入口**：控制台不提供框架选择器，默认生成 React 项目；需要创建 Vue 项目时用 `http://<公网IP>/?framework=VUE` 打开 Dashboard（新建弹窗底部回显「调试框架：VUE」），或直接调用 `POST /api/projects` 传 `{"framework":"VUE"}`。
2. **工作台三栏**：左侧 `ChatPanel` 输入自然语言描述（如"做一个待办事项应用，支持添加、完成、删除和筛选"）并回车；观察流式输出、状态徽标（生成中 → 构建中 → 完成）、版本卡片出现、右侧预览 iframe 自动加载。
3. **查看代码与日志**：右侧 `代码` tab（Monaco 文件树与源码）、`日志` tab（构建日志）。
4. **追问修改**：继续发送修改要求，模型输出增量补丁并生成版本 2，预览自动切换到新版本。
5. **版本切换与回滚**：点击版本卡切换预览；在版本列表点击回滚，生成一个递增的新版本（内容与目标版本一致）。
6. **失败修复**：构建失败时右栏出现 `IssueReport`，可展开完整日志、`重试构建` 或 `AI 修复`（默认最多 3 次）。
7. **发布分享**：顶部 `发布` → 获取 `http://<公网IP>:18081/p/{slug}/` 外链，可复制、更新（复用 slug）或取消发布。
8. **导出源码**：顶部 `导出 ZIP`，得到当前/指定版本的源码压缩包（不含 `node_modules`/`dist`）。
9. **持久化**：刷新页面、重启容器后对话历史、版本与发布态均保留（MySQL 卷 `mysql-data` 与 `/data/atoms`）。

### 5.3 本地开发与测试

本项目运行时依赖 MySQL/Redis/Kafka/Nacos/Docker（推荐直接使用 Compose 或远端环境），代码侧可独立编译与测试：

```bash
# 后端：全模块编译与单元测试（共 77 个测试）
mvn -f backend/pom.xml test
# 后端：跳过测试打包
mvn -f backend/pom.xml -DskipTests package
# 仅跑某模块
mvn -f backend/pom.xml -pl atoms-common test

# 前端：安装依赖、开发服务（/api 代理到 localhost:8080）、生产构建
cd frontend
npm install --no-audit --no-fund
npm run dev      # http://localhost:5173
npm run build    # 产出 frontend/dist
```

本地单测分布：`atoms-common` 38 个（`ModelFallbackRunnerTest` 5、`FileTreeValidatorTest` 15、`FrameworkTest` 4、`PatchApplierTest` 6、`TemplateDriftTest` 2、`TreeMergeTest` 2、`PromptTemplatesTest` 4）、`atoms-chat-service` 17 个（`ChatServiceTest` 7、`GenerationLockTest` 5、`QuotaServiceTest` 5）、`atoms-builder-service` 13 个（`RepairServiceTest` 7、`BuildOrchestratorTest` 4、`SandboxClientTest` 2）、`atoms-project-service` 9 个（`ProjectServiceTest` 7、`ExportServiceTest` 2）。

### 5.4 接口一览（全部经 Gateway `/api` 前缀）

| 方法与路径 | 服务 | 说明 |
|---|---|---|
| `POST /api/anonymous/session` | project | 签发 / 复用匿名 Token（返回 `{token, reused}`） |
| `GET/POST /api/projects` | project | 项目列表（按 `updated_at` 倒序）/ 创建（请求体 `{name?, framework?}`；`framework` 省略取默认 React，非法值 400 `INVALID_FRAMEWORK`，未启用 400 `FRAMEWORK_DISABLED`） |
| `GET/PUT/DELETE /api/projects/{id}` | project | 项目详情 / 重命名 / 删除（级联清理） |
| `GET /api/projects/{id}/files` | project | 当前工作文件树 |
| `GET /api/projects/{id}/messages` | chat | 对话历史（含状态、模型、版本与构建任务关联） |
| `POST /api/chat/messages` | chat | 发送消息并生成（SSE：`message.delta`/`message.status`/`build.status`/`version.created`/`error`） |
| `GET /api/projects/{id}/versions` | project | 版本列表（含 `artifactAvailable`） |
| `GET /api/projects/{id}/versions/{vid}/files` | project | 指定版本源码文件树 |
| `POST /api/projects/{id}/versions/{vid}/rollback` | project | 回滚到该版本并重建 |
| `GET /api/build/jobs/{id}`、`GET /api/build/jobs/{id}/log` | builder | 构建状态 / 构建日志 |
| `POST /api/build/jobs/{id}/retry` | builder | 失败任务重试 |
| `POST /api/build/jobs/{id}/repair` | builder | AI 修复（新建 `source=REPAIR` 任务） |
| `GET/POST/DELETE /api/projects/{id}/publish` | project | 发布状态 / 发布更新 / 取消发布 |
| `GET /api/projects/{id}/export?versionId=` | project | 导出源码 ZIP |
| `GET http://<host>:18081/preview/{projectId}/{versionId}/` | nginx | 版本静态产物预览 |
| `GET http://<host>:18081/p/{slug}/` | nginx | 已发布应用公网访问 |
| `POST /api/internal/anonymous/validate`、`POST /api/internal/build-jobs` | 内部 | 仅集群网络可达，网关对 `/api/internal/**` 返回 404 |

### 5.5 curl 观察 SSE（可选）

```bash
TOKEN=$(curl -s -X POST http://127.0.0.1/api/anonymous/session | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
PROJECT_ID=$(curl -s -X POST -H "X-Anon-Token: $TOKEN" -H "Content-Type: application/json" \
  -d '{"name":"sse-demo"}' http://127.0.0.1/api/projects | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')
curl -N -X POST -H "X-Anon-Token: $TOKEN" -H "Content-Type: application/json" \
  -d "{\"projectId\":\"$PROJECT_ID\",\"content\":\"做一个简单的计数器应用\"}" \
  http://127.0.0.1/api/chat/messages
```

### 5.6 本地/服务器停止与重启

```bash
cd deploy
docker compose ps                                    # 查看状态
docker compose logs -f --tail=200 chat-service       # 查看日志
docker compose restart chat-service                  # 重启单个服务
docker compose down && docker compose up -d          # 整体重启（数据保留在卷与 /data/atoms）
```

---

## 6. 已知局限（摘要）

1. **匿名身份易丢失**：清除浏览器数据或换设备后无法再访问原项目（无找回机制）。
2. **配额可被绕过**：清缓存可重签 token，依赖 IP 限流与每日配额双重收口。
3. **无 HTTPS**：HTTP 直连 IP，剪贴板复制已降级；若需 HTTPS 属独立小项。
4. **单机并发受限**：构建消费者并发固定为 1（多用户需排队）；同项目生成互斥；SSE 最长 300s、轮询构建最长 240s。
5. **产物保留与磁盘**：每项目仅保留最近 5 个版本 preview；发布目录不清理但占用磁盘。
6. **LLM 非确定性**：存在模型反复生成不可构建代码、直至修复上限耗尽的情况。
7. **单节点 Kafka 无副本**：依赖 `build_job` 真源与补偿扫描兜底。
8. **B1 边界**：生成应用仅白名单依赖且构建无网络，不支持运行时后端/外部 API。
9. **测试覆盖不均衡**：`gateway`、发布/清理逻辑与前端无自动化测试，`project-service` 现有 `ProjectServiceTest`/`ExportServiceTest` 覆盖，运行行为仍靠真实环境验证。
10. **模型兼容性**：`kimi-k3.1-pro` 在当前端点不支持"流式 + `json_object`"，位于降级链末位，可按需调整 `LLM_MODELS`。

完整局限与验收记录见 [doc/当前完成程度.md](doc/当前完成程度.md) 第 3、6 节。
