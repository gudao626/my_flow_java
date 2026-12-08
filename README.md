# MyFlow Java：研发协作 Agent

从 `my_git_flow` 当前功能迁移的独立 Java 版本。后续后端与 Agent 开发都在本项目中进行。
技术栈：Java 17、Spring Boot 3.5.7、LangGraph4j 1.9.10、MyBatis-Plus 3.5.14、Lombok、MySQL 8、Next.js。

## 启动

本机已检测到 `D:/install/jdk-17`。项目内 `mvnw.ps1` 使用独立 Maven 3.9.9，首次自动下载并核验 SHA-512，不替换系统 Maven。

```powershell
cd D:\Codex_code\myflowJava
# 已迁移旧后端的四项本地模型/GitHub配置；若 .env 不存在，复制模板并填写。
# Copy-Item .env.example .env
.\start-backend.ps1
```

启动前确认本机 MySQL80 服务已启动、`myflow` 库存在，并停止占用 8001 的其他后端。已有 SQLite 数据可用下文的一次性迁移命令导入。
如果设置了 `JAVA_HOME`，它需要指向 JDK 17 或更高版本；本机可以在当前终端执行：

```powershell
$env:JAVA_HOME = 'D:\install\jdk-17'
```

第二个终端启动前端：

```powershell
cd D:\Codex_code\myflowJava
.\start-frontend.ps1
```

脚本在新前端未安装依赖时执行安装，需要 Node.js 和 pnpm/Corepack。浏览器访问：

- http://localhost:3000/agent-lab ：聊天、执行详情与历史。
- http://localhost:3000/runtime ：MCP 工具发现/调用、Skill 白名单与并行运行工作台。
- http://localhost:3000/pr-review ：结构化审查、下载、历史和详情。
- http://localhost:3000/ci-debug ：CI 日志诊断、下载与历史。
- http://localhost:3000/issue-triage ：Issue 分诊、证据、行动项与历史。
- http://localhost:3000/knowledge ：手工文档导入、片段检索、文档详情。
- http://localhost:3000/workflows ：可选 Issue × PR × CI 协作图、阶段记录和历史。
- http://localhost:3000/repo-health ：仓库健康有限快照、历史与下载。
- http://localhost:3000/repo-code ：固定提交的 GitHub 目录和源码行号浏览。
- http://localhost:3000/action-drafts ：Issue 评论草稿、人工确认与状态回看。
- http://localhost:3000/project-memories ：仓库级记忆候选、审批、撤销和检索。
- http://localhost:3000/weekly-reports ：研发周报草稿、历史、下载与人工确认后写入知识库。
- http://127.0.0.1:8001/docs ：Swagger。
- http://127.0.0.1:8001/health ：健康检查。

根页面直接进入执行工作台。原前端中的旧 LangGraph SDK 聊天路由没有改造成 Java 协议入口，请使用上面的工作页面。
如果旧前端还在运行，需要先停止它，避免 3000 被占用或浏览器仍打开旧项目。

## 配置

根目录 `.env` 使用 `KEY=value` 格式，不加引号。支持 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD`、`LLM_BASE_URL`、`LLM_MODEL`、`LLM_API_KEY`、可选的 `EMBEDDING_BASE_URL`、`EMBEDDING_MODEL`、`EMBEDDING_API_KEY`、`RERANK_BASE_URL`、`RERANK_MODEL`、`RERANK_API_KEY`、`GITHUB_TOKEN`、`SERVER_PORT`。Embedding 三项留空时使用本地哈希向量基线；填写 OpenAI 兼容 Embedding 服务后，新导入文档会保存真实向量。Rerank 三项留空时使用本地元数据规则；填写兼容 `/rerank` 的服务后使用模型重排。默认连接 `127.0.0.1:3306/myflow`；密码只留在本地 `.env`，不要提交。
模型名继续沿用你自己已验证可用的配置，不在代码中假定某个供应商型号。
系统环境变量可覆盖文件配置，改后重启。密钥只用于服务端 HTTP 请求，不进入工具参数或执行日志。
`AGENT_BACKEND_URL` 可在 `frontend/.env.local` 设置，只用于 Next.js 服务端代理，默认 `http://127.0.0.1:8001`。

### SQLite 一次性迁移到 MySQL

先停止 Java 后端，在 `.env` 填好 MySQL 连接信息并启动 MySQL80 服务。从项目根目录运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\migrate-sqlite-to-mysql.ps1
```

脚本备份旧 SQLite 文件、创建 `myflow` 库和表、编译 Java 迁移程序；迁移程序要求目标表为空，复制普通记录和原始 `rowid` 顺序，并从正文重建知识与项目记忆的 MySQL 词项索引。所有数据在同一 MySQL 事务里提交，失败时回滚；旧 SQLite 文件及备份不删除。当前这台机器已经完成迁移，再运行会因目标表非空而拒绝，不需要重复执行。
定时周报默认关闭。要启用，在根目录 `.env` 设置 `WEEKLY_REPORT_REPOS=https://github.com/owner/repo`（多个仓库用英文逗号分隔，最多 5 个），然后重启后端。默认每周一 09:00（Asia/Shanghai）为**上一完整 UTC 周**生成待审核草稿；`WEEKLY_REPORT_CRON` 可改六段 Spring cron。页面也可用 `ACTION_APPROVAL_KEY` 手动触发一次上周任务以演示；同仓库同周只抢占一次，不自动重试失败任务。

## 当前功能

- 仓库健康快照：按仓库主页链接采集开放 Issue、开放 PR 与默认分支近期 Actions 运行；排除 Issues API 混入的 PR，保留分页与部分失败提示；报告可保存、回看、下载，聊天可用 `get_repo_health` 只读工具。
- Issue 评论安全草稿：Agent 工具仅创建本地待确认草稿；发布接口要求独立人工密钥与 GitHub Token，数据库原子领取草稿后最多发出一次 GitHub 写请求。取消与历史回看不发布评论；网络结果不确定标记 `unknown`，不自动重试。
- 项目长期记忆：Agent 可创建待审批候选；审批后才进入按 GitHub 仓库隔离的 MySQL 词项倒排索引，撤销即移出检索。聊天通过 `search_project_memory` 主动召回，记忆来源与 ID 一起返回；历史经验不代替实时 GitHub 事实。
- 聊天上下文预加载：本轮问题含唯一 GitHub 仓库链接时，调用模型前最多检索 3 条已批准记忆，每条注入内容最多 600 字符；执行摘要记录检索状态、仓库范围和记忆 ID。多个仓库或缺少有效关键词时不猜测范围，数据库故障不阻断聊天。
- 聊天消息字符预算：每次模型调用前把 messages JSON 控制在 32000 字符以内；超限先丢最旧的会话历史轮次，再将过长工具正文替换为带显式缺失警告的预览，仍超限就本地返回 422。执行摘要展示丢弃和截断数量。此值不是精确 Token 预算，不含工具定义和回复预留，模型供应商仍可能因真实上下文限制拒绝请求。
- 研发周报草稿：按仓库和 UTC 周读取本地已保存的五类报告，最多选 30 条；模型生成进展、风险和下一步，每条必须引用真实来源 ID。支持手动生成和配置仓库后的后台定时生成、状态回看、JSON 下载。自动任务只生成待审核草稿；使用 `ACTION_APPROVAL_KEY` 人工确认后才写入本地知识库。它不代表 GitHub 一周的完整活动。
- Issue × PR × CI 受控协作图：受约束 Planner 根据输入选择 `pr→ci→observer` 或 `issue→pr→ci→observer`，后端校验节点、依赖和预算后才路由；按 SHA 防止混用 PR/Job 版本；阶段失败保留部分结果，工作流快照可下载和回看。
- 并行协作调度：异步工作台使用有界 DAG 调度器，Issue 与 PR 无依赖时并发，CI 等待 PR，Observer 在失败阶段后仍可汇总；每个任务有超时、失败/跳过状态和 TaskRun 轨迹。旧 `/api/workflows` 保留串行 LangGraph 兼容路径。
- MCP 与 Skill Runtime：`/api/mcp/tools` 提供工具发现，`/api/mcp/tools/call` 复用 ToolRegistry 执行；Skill 通过后端白名单、调用预算、超时和串行/并行模式组合工具，不允许模型动态扩大权限。
- 工作流质量评估：历史快照可执行本地确定性审计，输出计划合法性、阶段完成率、版本一致性、Finding 证据引用率和人工复核要求；不重新调用模型、GitHub 或协作图。
- 工作流运行指标：从最近 100 条快照计算状态分布、平均耗时、模型调用、阶段失败率和待确认数量，支持后端 Agent 的执行治理与故障定位。
- Agent 运行观测：异步启动 Chat/协作图后，以 AgentRun → WorkflowRun → TaskRun 三层记录持久化执行轨迹；`run_events` 作为事件日志，通过 SSE 增量推送，断线可用 `seq`/`Last-Event-ID` 从 MySQL 回放。
- 本地项目知识检索：Markdown/TXT 文本导入、基础脱敏、重叠分段、内容哈希、重复导入去重、MySQL 词项倒排与 BM25、可插拔 Embedding、RRF 融合和可插拔 Rerank（默认本地规则）、按仓库管理当前版本、来源/行号/引用 ID；聊天通过 search_knowledge 使用当前仓库范围的证据。
- 仓库代码证据：按默认分支当前提交列目录，再用同一 SHA 读取单个 UTF-8 文件的有限行；聊天可调用 `list_repo_code` 和 `read_repo_code`，必须在本轮问题里明确仓库 URL。PR 审查还会尝试读取最多两个改动文件在 `head_sha` 上的周边代码；问题引用仍须来自 patch 原文。返回可核对的 GitHub 文件行链接，不克隆仓库、不执行代码。
- 单个 GitHub Issue 的分诊：读取标题/有限正文、标签和已有负责人；分类、优先级和复杂度分别附原文引用；提取待执行行动项和缺失信息；独立报告保存、分页、筛选、详情与下载。
- 单个 GitHub Actions Job 的日志诊断：有界下载、基础脱敏、错误片段提取、带引用的根因假设与处理建议；报告落库、分页历史、按 Job 筛选和 JSON 下载。

- OpenAI 兼容协议模型接入；DeepSeek 官方接口默认非思考调用。
- LangGraph4j 真实状态图：模型节点、工具节点、条件路由、强制总结。
- 每次请求最多三轮工具、五个调用名额；一轮重复请求缓存；错误工具结果可供模型修正。
- 会话历史、同会话串行锁、最多 100 个内存会话、最近五轮聊天。
- GitHub PR、CI 检查、文件差异与 head/base 前后版本核验。
- 结构化 PR 报告、字段与代码引用校验、最多一次纠正。
- 执行摘要与完整报告分别保存、列表分页、执行结束原因筛选、详情回看。
- MyBatis-Plus 提供 Entity/Mapper/ServiceImpl；SQL 使用参数绑定，Spring Boot 使用 MySQL JDBC 数据源，启动时幂等建表。
- 存储失败保留回答/报告，显式返回 `execution_saved` / `report_saved` 和 warnings，不重复模型调用。

## DevFlow 目标范围

本项目的目标覆盖 [DevFlow 介绍的八项核心能力](https://www.xiaolincoding.com/project/devflow.html)，当前实现与目标分开标注，避免把规划写成已完成：

| 能力 | 当前状态 | 后续完整化方向 |
|---|---|---|
| 仓库健康全景 | 有限 GitHub 快照与历史已实现 | 增量同步、全量/分页汇总、检查规则与跨时间趋势 |
| Issue 智能分诊 | 单 Issue 分诊已实现 | 负责人推荐、批量与新 Issue 触发 |
| PR 风险审查 | 有限 diff、CI 与最多两个改动文件的 head 提交周边代码已实现 | 高风险路径策略、更多跨文件上下文、证据约束下的合入建议 |
| CI 智能排障 | 单 Job 日志诊断已实现 | 多 Job 汇总、失败链路与代码关联 |
| 多 Agent 协同决策 | 受约束动态计划、依赖调度、Issue/PR 并行与 Observer 汇总已实现 | 模型生成计划、跨实例调度、冲突检查、Synthesis 与确认点 |
| 长对话与记忆 | 有限会话历史、人审召回、有界预加载和消息字符预算已实现 | 长对话摘要压缩、精确 Token 预算、语义 Embedding 记忆与过期治理 |
| 自动周报与沉淀 | 手动/配置后定时生成有来源的草稿、调度记录与人工确认后写入知识库已实现 | 真实活动增量同步、跨周补偿、编辑审阅与重复来源消歧 |
| 安全草稿机制 | Issue 评论草稿、人工确认与状态流转已实现 | 完整审计事件、更多写操作类型、账号级权限与人工核对流程 |

当前已实现本地哈希向量与 BM25 的混合检索、RRF 融合、可插拔重排、SSE 运行轨迹、MCP HTTP adapter、Skill Runtime 和有界并行 DAG 调度；仍需补齐真实 Embedding/Milvus、检索评测、标准 MCP stdio/SSE transport、跨实例调度和 Agent Eval Harness。SSE 当前为单实例 `SseEmitter`，数据库回放可跨刷新，但跨实例实时广播仍需 Redis/Kafka。上述未实现项不能在简历中写成已经交付。当前 Planner 是程序规则，不是让模型自由生成可执行节点；简历应写“受约束动态规划”，不能写成自主规划平台。

## 接口

| 接口 | 用途 |
|---|---|
| GET /health | 健康检查 |
| GET /api/models | 当前配置模型（不暴露密钥） |
| POST /api/sessions | 新建内存会话 |
| POST /api/chat | message 与可选 session_id；返回 reply、execution、execution_saved、warnings |
| GET /api/executions | limit、offset、可选 finish_reason |
| GET /api/executions/{id} | 执行详情 |
| POST /api/reviews | pr_url；生成并保存报告 |
| GET /api/reviews | 报告分页 |
| GET /api/reviews/{id} | 完整报告 |
| POST /api/ci/diagnoses | job_url；读取一个失败 Job 的日志并诊断 |
| GET /api/ci/diagnoses | limit、offset、可选 job_url；只读已保存历史 |
| GET /api/ci/diagnoses/{id} | 按 diagnosis_id 读取完整诊断报告 |
| POST /api/issues/triages | issue_url；生成并尝试保存 Issue 分诊报告 |
| GET /api/issues/triages | limit、offset、可选 issue_url；只读分诊历史 |
| GET /api/issues/triages/{id} | 按 triage_id 读取完整分诊报告 |
| POST /api/knowledge/documents | title、source_ref、content、可选 repo_url；导入手工提供的文本 |
| GET /api/knowledge/documents | limit、offset；文档元数据分页 |
| GET /api/knowledge/documents/{id} | 文档详情与脱敏正文 |
| POST /api/knowledge/documents/{id}/activate | 将指定历史文档设为同一来源的当前检索版本 |
| GET /api/knowledge/search | q、limit（1～10）；本地全文检索，不调用模型 |
| POST /api/workflows | pr_url、job_url；同仓库单 Job 的协作分析 |
| GET /api/workflows/ci-jobs | pr_url；只读查找同提交的有限 Actions Job 候选，不调用模型 |
| GET /api/workflows | limit、offset；只读工作流历史 |
| GET /api/workflows/{id} | 工作流快照与阶段结果 |
| GET /api/workflows/{id}/evaluation | 对已保存快照做确定性质量审计，不重新执行工作流 |
| GET /api/workflows/metrics | 聚合已保存工作流指标，不重新执行工作流 |
| POST /api/agent-runs/chat | 异步启动 Chat Agent，返回 AgentRun ID 与 SSE 地址 |
| POST /api/agent-runs/workflow | 异步启动 PR × CI 协作图，返回 AgentRun ID 与 SSE 地址 |
| GET /api/agent-runs/{id} | 聚合读取 AgentRun、WorkflowRun、TaskRun 与事件历史 |
| GET /api/agent-runs/{id}/events | SSE 实时订阅；支持 `after_seq` 与 `Last-Event-ID` 续传 |
| GET /api/mcp/tools | MCP 风格工具发现，返回名称、描述和 input schema |
| POST /api/mcp/tools/call | MCP 风格单工具调用，复用 ToolRegistry 安全边界 |
| GET /api/skills | Skill 白名单、调用预算、超时和并行能力清单 |
| POST /api/skills/{name}/run | 按 Skill 策略串行或并行执行多个工具调用 |
| POST /api/repo-health | repo_url；采集有限仓库健康快照并尝试保存 |
| GET /api/repo-health | limit、offset；只读快照历史 |
| GET /api/repo-health/{id} | 只读单次快照详情 |
| GET /api/repo-code/entries | repo_url、path、可选 commit_sha；列出该提交的目录项 |
| GET /api/repo-code/file | repo_url、path、commit_sha、start_line；读取有限源码行 |
| POST /api/action-drafts | issue_url、body；仅保存本地待确认评论草稿 |
| GET /api/action-drafts | limit、offset；只读草稿历史 |
| GET /api/action-drafts/{id} | 草稿状态与原文 |
| POST /api/action-drafts/{id}/confirm | X-Action-Approval-Key；人工确认后向 GitHub 发布一次 |
| POST /api/action-drafts/{id}/cancel | 取消待确认草稿，不调用 GitHub 写接口 |
| POST /api/project-memories | repo_url、content、source_ref；创建待审批候选 |
| GET /api/project-memories | limit、offset；候选和历史 |
| GET /api/project-memories/search | repo_url、q、limit；仅查已批准的同仓库记忆 |
| POST /api/project-memories/{id}/approve | X-Action-Approval-Key；批准并加入检索索引 |
| POST /api/project-memories/{id}/revoke | X-Action-Approval-Key；撤销并移出检索索引 |

Java 接口现在统一返回 Result：success、errorMsg、data、total。业务数据位于 data 中，分页总数位于 data.total，内层业务字段保持 snake_case。Swagger 使用明确 DTO/VO；前端代理会自动拆出 data。直接调用 Java API 的脚本需要同步改为读取 response.data。

## 目录与学习入口

```text
backend/src/main/java/com/myflow/
  controller/          按聊天、执行记录、审查报告拆分 HTTP 入口
  dto/                 请求参数、模型输出参数和 Result
  vo/                  页面需要的明确业务对象
  entity/              ExecutionRecord、ReviewRecord 数据表实体
  mapper/              BaseMapper + 自定义历史分页 SQL
  service/             IChatService、IExecutionService、IReviewService
  service/impl/        ServiceImpl 业务实现
  agent/               LangGraph4j 工具循环和会话
  github/              GitHub HTTP 与证据处理
  llm/                 模型协议
  review/              ReviewAnalyzer 分析与引用校验
  exception/           BusinessException 和统一异常处理
  config/              本地配置、数据源、Mapper 扫描
  utils/               分页检查
  common/              JSON 工具
```

先读 `LEARNING.md`，按接口 → Service → 图 → 工具 → 存储的顺序学习。

对象按职责保留 DTO / VO / Entity；小型子项使用静态内部类。`ModelListVO.ModelInfo`、`ExecutionVO.ToolExecution`、`ReviewReportVO.Finding` 与父对象放在同一文件，其中审查问题条目由模型输出和页面报告共用，字段及引用校验仍保留。详见学习文档的“对象精简”。

## 验证与打包

```powershell
.\mvnw.ps1 test
.\mvnw.ps1 package
cd backend
& 'D:/install/jdk-17/bin/java.exe' -jar target/myflow-java-0.1.0.jar
```

测试使用模拟模型和 GitHub 响应，不需要真实密钥或额度。已提供 Java CI。
开发者可使用标准 Maven 3.6.3+ 构建，不必依赖 PowerShell 脚本：`mvn -f backend/pom.xml verify`。

当前验证：124 项 Java 检查及 JAR 打包通过，前端 TypeScript 检查通过；草稿状态流转、记忆审批与仓库隔离、聊天预加载和故障降级均有模拟验证，消息字符预算覆盖历史删除、工具截断及本地超限拒绝，周报覆盖仓库边界、来源引用、知识库写入、UTC 周边界、调度防重复与失败记录。知识库覆盖同来源在两个仓库分别管理版本及聊天工具的后端范围注入；代码工具覆盖提交固定、带行号读取、分页、路径校验、文件大小和跨仓库拒绝；PR 周边代码覆盖 head SHA、读取失败降级及 patch 专属引用校验；工作流评估覆盖有效快照与待人工复核分支。新增 AgentRun/WorkflowRun/TaskRun 聚合、事件游标回放和 SSE 代理已完成编译验证。GitHub/模型响应在 Java 检查中使用模拟数据，数据库与图执行使用真实实现；现有 MySQL 库升级后 3 份旧文档保留、未归属范围搜索命中。当前执行环境无法连接 `api.github.com:443`，新增代码读取链路尚未完成真实 GitHub 网络联调。在 frontend 中执行 `node scripts/check-ci-proxy.cjs` 可验证原有工作流、CI、Issue、知识库及代码浏览代理。
未调用真实模型和 GitHub 做付费/在线业务验收；第一次业务验收请从工作台时间工具开始。

## CI 日志诊断使用

页面：http://localhost:3000/ci-debug 。Swagger 使用 POST `/api/ci/diagnoses`：

```json
{"job_url":"https://github.com/用户名/仓库/actions/runs/运行编号/job/任务编号"}
```

在 GitHub Actions 打开某次运行，再点左侧具体失败任务，复制地址。Run 包含多个 Job，不能只填 Run 或 PR 链接。
后端核对 Job ID、Run ID 和 head_sha；对完成且失败的 Job 下载日志。
日志下载 API 返回 302，后端手动验证下载地址，第二次请求不携带 GitHub Token。
目前支持 GitHub 返回的 HTTPS Azure Blob 下载域名；其他下载域名明确报告不可用，不盲目跟随。
权限按 GitHub 设置而定，细粒度 Token 的日志接口要求 Actions: read；公开资源部分接口支持匿名访问。
参考：https://docs.github.com/en/rest/actions/workflow-jobs#download-job-logs-for-a-workflow-run

边读取边限制前 256 KiB，最多 8 个片段，每片段最多 1500 字符。截断、关键词提取可能遗漏真正错误。
后端会屏蔽已配置密钥和常见 Token 格式，不能保证识别所有敏感内容。
`diagnosis_status`：analyzed 表示生成了带引用假设；insufficient_evidence 表示证据不足；not_failed 表示未观察到可诊断的已完成失败。
模型最多调用两次（含一次纠正）。证据不可用不调用模型。引用校验不证明假设正确。
聊天工具 `get_github_ci_job` 只收集证据，不在工具内部再调用模型。
独立诊断接口正常返回的结果会尝试写入 MySQL `ci_diagnoses` 表，包括 analyzed、insufficient_evidence 和 not_failed。`report_saved` 表示本次保存是否成功；失败时仍保留报告，并提供 warnings 和 JSON 下载。校验失败、模型超时等导致请求报错时，当前不保存失败请求记录。

页面自动读取分页历史，支持按 Job 链接筛选和查看详情；这些 GET 操作不调用模型或 GitHub。`model_calls` 是报告生成时的历史调用次数。同一 Job 每次重新诊断都有独立 `diagnosis_id`，不会覆盖原报告；当前 POST 尚未实现幂等去重，不自动重试。

重启后端会自动增量建表，无需手工执行 SQL。历史报告代表采集当时的证据，不能当作当前 CI 状态。聊天工具查询 CI 仍只生成聊天执行摘要，不会自动创建独立 CI 诊断报告。当前并行调度只针对经过 Planner 校验的本地任务 DAG，不是跨实例队列，也不自动匹配所有 CI、执行 GitHub 写操作或重跑 CI。

本次升级前只存在浏览器内存中的 CI 诊断无法自动补回；持久化适用于升级后新生成且 report_saved=true 的报告。
自动化验证使用模拟模型与 GitHub 响应；不等于已经完成真实账号权限和真实模型输出的在线业务验收。

## Issue 分诊使用

页面：http://localhost:3000/issue-triage 。Swagger 使用 POST `/api/issues/triages`：

```json
{"issue_url":"https://github.com/用户名/仓库/issues/编号"}
```

仅支持具体的 GitHub Issue，不支持 Issue 列表、PR 或任意网站。GitHub 的 issues API 也可能返回 PR，后端检查 pull_request 字段并拒绝误用。参考：[GitHub Issues API](https://docs.github.com/en/rest/issues/issues#get-an-issue)。

采集一次元数据，记录 fetched_at 和 issue_updated_at；标题最多 300 字符，正文最多 8000 字符，标签与已有负责人最多各 20 项，敏感 Token 采用基础脱敏。正文是取已下载文本的前缀，不声称已经完整审查 Issue、评论或仓库。

analysis 内的 category、priority、complexity 共用 Decision 结构：value、explanation、references。category 支持 bug/feature/question/documentation/maintenance/unknown；priority 支持 P0/P1/P2/P3/unknown；complexity 支持 small/medium/large/unknown。每项判断必须引用 1～3 条存在的原文；unknown 是合法结果。行动项是建议，不是已执行动作。引用校验只证明文本存在，不证明分类或优先级正确。

无可用证据时不调用模型，analysis=null、triage_status=insufficient_evidence；有证据时最多调用两次模型，第二次只纠正输出。正常报告保存到 issue_triages 表；保存失败仍返回报告和 warnings。请求报错不保存为报告。

同一 Issue 每次生成独立 triage_id。历史 GET 只读数据库，支持 issue_url 精确筛选；不调用 GitHub 或模型。聊天 Agent 的 get_github_issue 工具只采集证据，聊天不会自动创建独立分诊报告。当前不推荐未知负责人，不打标签、不指派、不评论或关闭 Issue；单次元数据读取不是原子快照，尚未接入评论、代码归属、RAG 或多 Agent。

手工体验可以在自己的 GitHub 仓库创建真实的需求 Issue，例如“支持 CI 诊断历史按状态筛选”，写清当前表现、期望行为和用途，再复制新 Issue 链接进行分诊；不假定 /issues/1 一定是普通 Issue。

## 项目知识库使用

页面：http://localhost:3000/knowledge 。重启后端自动创建 MySQL 文档表、片段表和词项索引表。
选择 `docs/knowledge-demo.md`（UTF-8）导入，或粘贴 title、source_ref、content。正文上限 60000 字符，基础脱敏、统一换行后每 1200 个 Java 字符分段，相邻片段约重叠 200 字符。

导入时可填写 GitHub 仓库主页 `repo_url`。相同仓库、标题、来源标签和正文会复用原文档，修改正文会生成新版本；每组 `(repo_url, source_ref)` 只指向一个当前文档。不同仓库可使用相同 `source_ref`，版本互不影响。新文档导入成功后设为当前，重复导入已有记录不切换版本。旧版本仍可查看，在页面点击“设为当前”可切回。

来源标签采用精确字符串分组，仓库范围由 `repo_url` 明确指定；标签不是经过验证的文件路径，后端不主动读取对应路径或 URL。未填仓库时归入“未归属资料”范围，原有文档也保留在该范围。旧文档若要归属某仓库，需在页面填写仓库主页重新导入。文档、片段、索引和当前指针在同一事务中提交，导入失败时旧版继续生效。

升级后自动为缺少指针的来源选择最后插入的一版；以后重启不会覆盖手工选择。切换只影响之后执行的检索，不改写已返回的片段或聊天回答。同一来源并发切换按最后成功提交的操作生效，当前没有乐观锁冲突提示。

检索“启动后端”“report_saved”等关键词，查看原文、行号、SHA-256 和引用 ID。页面检索只查所填仓库范围，留空只查未归属资料；不调用模型。聊天工作台在**本轮消息**写出唯一的 GitHub 仓库 URL 后，后端才把 `search_knowledge` 限定到该仓库；模型不能自行指定范围。已确认发布的周报会进入对应仓库范围。

当前检索先用 MySQL 词项倒排计算 BM25，再用固定维度本地哈希向量计算余弦相似度，使用 RRF 融合两个召回列表，最后对标题和来源做轻量重排。中文采用双字词、英文转小写分词，最多取 16 个不同查询词；只在所选仓库的当前版本片段上检索。接口的 `rank` 是负重排分数，越小越靠前；`vector_score`、`rrf_score`、`rerank_score` 用于解释排序，不是置信度。当前没有真实 Embedding 模型、Milvus、Rerank 模型或自动同步，聊天引用也没有强制程序校验。旧片段没有向量时查询阶段懒计算；新导入片段会保存向量。详细实现见 LEARNING.md 第 17、18、37 节。

## 仓库代码证据使用

打开 http://localhost:3000/repo-code ，填 GitHub 仓库主页，点击“读取默认分支目录”，再逐层进入目录和文件。页面展示固定的 `commit_sha`、带行号的文件片段和可核对的 GitHub 链接。目录仅列一层最多 100 项且路径总长最多 12000 字符；文件最多 64 KiB、每次 60 行、每行 240 字符。`truncated` 表示本次没有展示完整内容。页面不会调用模型，也不会将代码保存到 MySQL。

聊天工作台本轮消息必须明确写出唯一仓库 URL，Agent 才能使用 `list_repo_code` / `read_repo_code`。首次目录请求可以让后端从默认分支取得提交 SHA，之后应复用这个 SHA。分析 PR 时应使用 PR 的 `head_sha`，默认分支代码不能直接当作 PR 来源分支的证据。GitHub 权限或请求失败不等于文件不存在。实现细节和练习见 LEARNING.md 第 32 节。

## Issue × PR × CI 协作图使用

页面：http://localhost:3000/workflows 。提交同一仓库的 PR 链接和具体 Actions Job 链接，可选填同仓库 Issue 链接。页面可先用 PR 链接查询同提交 Actions Job 候选，选中一个后填入 Job；也可以手工填写。Issue 由用户指定；同仓库校验不证明 Issue 与 PR 真实关联，也不证明需求已实现。当前不会发现全部 CI 或自动选择 Job，也不支持跨仓库 Job。

候选发现使用 GitHub Actions 的 `head_sha` 过滤：最多取 3 次运行，每次最多 20 个最新尝试的 Job；仅接受返回的同 run、同 SHA 记录，构造规范 Job URL。查询前后再次比较 PR 的 head/base，发生变化时丢弃候选。`available`、`empty`、`incomplete`、`stale` 表示本次发现状态；候选包含失败和成功 Job，选择权交给用户。部分 PR 的 Actions 在合成提交上运行，按 PR head SHA 可能查不到 Job；这种 Job 可单独在 CI 诊断页分析，当前协作图会因 SHA 不同跳过联合 CI 分析。发现结果不是完整检查清单，执行工作流仍重新核验 SHA。参考：[GitHub 列出工作流运行](https://docs.github.com/en/rest/actions/workflow-runs#list-workflow-runs-for-a-repository)与[列出运行的 Job](https://docs.github.com/en/rest/actions/workflow-jobs#list-jobs-for-a-workflow-run)。

CollaborationGraph 与聊天 ChatGraph 是两张独立的 LangGraph4j 图。固定 Planner 根据是否提供 Issue 选择路径；可选 Issue 节点复用分诊 Service，PR 节点复用审查 Service，CI 节点先采集 Job 并比较 head_sha，版本一致才复用 diagnoseEvidence；Observer 不调用模型，按规则检查 Issue 关联未核实、版本、失败、差异缺口和未完成诊断。Issue 失败仍继续 PR；PR 节点失败后条件路由直接进入 Observer；节点失败不自动重试。

正常返回的 Issue/PR/CI 子报告仍按各自 Service 的规则尝试保存；workflow_runs 另外保存本次图执行的完整结果快照。子报告保存失败时，工作流快照仍可保留结果。工作流保存失败不会重跑模型，会返回 report_saved=false 和下载提示。列表与详情 GET 不调用模型或 GitHub。当前没有数据库长事务包住图，也没有跨子报告表的原子提交保证。

status：partial=阶段失败后的部分结果，evidence_mismatch=不同提交，needs_attention=存在待确认事项，ready_for_human_review=有限证据已整理，仍需要人工复核。所有状态的 merge_readiness 都是 not_assessed，不能理解为允许合并。

失败阶段现在额外返回 `error_kind`：如 `github_access_denied`、`github_evidence_unavailable`、`pr_version_changed`、`model_output_invalid`、`model_upstream_unavailable`、`model_configuration_invalid`。工作流快照与页面只保留固定分类和安全提示，不保存模型原文、Token 或异常详情；旧快照可能没有此字段。HTTP 502 仍是接口层状态，不能单凭它判断具体根因。

计划由程序约束且执行顺序受依赖控制，不是模型自由任务分解。异步工作台中 Issue 与 PR 可并发，CI 依赖 PR，Observer 允许失败依赖后汇总；旧同步接口仍走串行图。选填 Issue 模型最多两次，PR 最多两次、CI 最多两次；model_calls 只统计正常返回报告中的次数，异常期间的用量未知。同 SHA 只支持提交一致性，不能证明提供的 Job 属于该 PR 或代表所有必需检查；不同查询时点也不是原子快照。新增异步 AgentRun 支持后台执行、SSE 事件和按 seq 回放，但仍没有图检查点断点恢复、自动修复或跨实例实时广播。

手工体验可选择自己的 Issue，输入真实 PR 后点击“查询同提交 Job 候选”，选择一个 Job；列表为空时可从 PR 的 Checks/Actions 查看具体 Job 并核对其 SHA，合成提交的 Job 在独立 CI 诊断页分析。之前的演示 Job 若对应旧提交，会明确提示版本不一致，这是预期行为，不应修改判断来强行通过。学习路线与代码讲解见 LEARNING.md 第 19～21 节。

## 其他边界

- Java 服务现在只连接本机 MySQL `myflow` 库。旧 Java SQLite 文件保留在 `backend/data/myflow.sqlite3`，本机已另存迁移前备份 `backend/data/myflow-pre-mysql-20261203.sqlite3`；旧 Python 工程的数据仍独立，不自动导入。
- 不迁移旧进程内存会话。重启 Java 后会话也会丢失；已保存记录不丢。
- 报告保存的是分析结果与版本标识，不是完整仓库快照或模型内部推理。
- 版本检查是前后观察，不是原子快照；CI 成功不等于可合并；引用存在不证明模型判断正确。
- 当前为本机单用户开发服务，未实现登录、用户隔离、持久化会话、写 GitHub 操作。
- 尚未实现 DevFlow 的完整能力：Issue 评论/代码关联和人员推荐、PR 自动发现全部 CI 与必需检查、真实 Embedding/Milvus 与检索评测、标准 MCP stdio/远程 transport、跨实例任务队列、长对话摘要、周报全量活动同步及完整账号权限等。当前知识库的混合检索是可插拔服务加本地哈希向量基线，不应把未配置远程模型时表述为语义 Embedding 检索；SSE 也不等同于跨实例消息总线或 OpenTelemetry 全链路追踪。

本项目是独立学习实现；前端来自原项目，保留根目录 LICENSE 中原作者声明。简历应围绕你实际实现并能解释的能力，不宣称已有未落地的功能。
