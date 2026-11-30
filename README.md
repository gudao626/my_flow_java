# MyFlow Java：研发协作 Agent

从 `my_git_flow` 当前功能迁移的独立 Java 版本。后续后端与 Agent 开发都在本项目中进行。
技术栈：Java 17、Spring Boot 3.5.7、LangGraph4j 1.9.10、MyBatis-Plus 3.5.14、Lombok、SQLite、Next.js。

## 启动

本机已检测到 `D:/install/jdk-17`。项目内 `mvnw.ps1` 使用独立 Maven 3.9.9，首次自动下载并核验 SHA-512，不替换系统 Maven。

```powershell
cd D:\Codex_code\myflowJava
# 已迁移旧后端的四项本地模型/GitHub配置；若 .env 不存在，复制模板并填写。
# Copy-Item .env.example .env
.\start-backend.ps1
```

启动前停止原来占用 8001 的 Python 后端。不要同时启动两个 8001 服务。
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
- http://localhost:3000/pr-review ：结构化审查、下载、历史和详情。
- http://localhost:3000/ci-debug ：CI 日志诊断、下载与历史。
- http://localhost:3000/issue-triage ：Issue 分诊、证据、行动项与历史。
- http://127.0.0.1:8001/docs ：Swagger。
- http://127.0.0.1:8001/health ：健康检查。

根页面直接进入执行工作台。原前端中的旧 LangGraph SDK 聊天路由没有改造成 Java 协议入口，请使用上面的工作页面。
如果旧前端还在运行，需要先停止它，避免 3000 被占用或浏览器仍打开旧项目。

## 配置

根目录 `.env` 使用 `KEY=value` 格式，不加引号。支持 `LLM_BASE_URL`、`LLM_MODEL`、`LLM_API_KEY`、`GITHUB_TOKEN`、`SERVER_PORT`。
模型名继续沿用你自己已验证可用的配置，不在代码中假定某个供应商型号。
系统环境变量可覆盖文件配置，改后重启。密钥只用于服务端 HTTP 请求，不进入工具参数或执行日志。
`AGENT_BACKEND_URL` 可在 `frontend/.env.local` 设置，只用于 Next.js 服务端代理，默认 `http://127.0.0.1:8001`。

## 当前功能

- 单个 GitHub Issue 的分诊：读取标题/有限正文、标签和已有负责人；分类、优先级和复杂度分别附原文引用；提取待执行行动项和缺失信息；独立报告保存、分页、筛选、详情与下载。
- 单个 GitHub Actions Job 的日志诊断：有界下载、基础脱敏、错误片段提取、带引用的根因假设与处理建议；报告落库、分页历史、按 Job 筛选和 JSON 下载。

- OpenAI 兼容协议模型接入；DeepSeek 官方接口默认非思考调用。
- LangGraph4j 真实状态图：模型节点、工具节点、条件路由、强制总结。
- 每次请求最多三轮工具、五个调用名额；一轮重复请求缓存；错误工具结果可供模型修正。
- 会话历史、同会话串行锁、最多 100 个内存会话、最近五轮聊天。
- GitHub PR、CI 检查、文件差异与 head/base 前后版本核验。
- 结构化 PR 报告、字段与代码引用校验、最多一次纠正。
- 执行摘要与完整报告分别保存、列表分页、执行结束原因筛选、详情回看。
- MyBatis-Plus 提供 Entity/Mapper/ServiceImpl；SQL 使用参数绑定，SQLite 数据源使用 WAL 与锁等待，初始化时建表。
- 存储失败保留回答/报告，显式返回 `execution_saved` / `report_saved` 和 warnings，不重复模型调用。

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

最新 Issue 分诊迭代：56 项 Java 测试通过，JAR 打包成功，前端 TypeScript 类型检查通过。前端代理协议检查：在 frontend 中执行 `node scripts/check-ci-proxy.cjs`，同时验证 CI 和 Issue 的参数校验、筛选转发、详情、Result 解包和错误转换，不访问真实模型或 GitHub。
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
独立诊断接口正常返回的结果会尝试写入 SQLite `ci_diagnoses` 表，包括 analyzed、insufficient_evidence 和 not_failed。`report_saved` 表示本次保存是否成功；失败时仍保留报告，并提供 warnings 和 JSON 下载。校验失败、模型超时等导致请求报错时，当前不保存失败请求记录。

页面自动读取分页历史，支持按 Job 链接筛选和查看详情；这些 GET 操作不调用模型或 GitHub。`model_calls` 是报告生成时的历史调用次数。同一 Job 每次重新诊断都有独立 `diagnosis_id`，不会覆盖原报告；当前 POST 尚未实现幂等去重，不自动重试。

重启后端会自动增量建表，无需手工执行 SQL。历史报告代表采集当时的证据，不能当作当前 CI 状态。聊天工具查询 CI 仍只生成聊天执行摘要，不会自动创建独立 CI 诊断报告。尚未实现 PR 自动匹配所有 CI、跨 Job 汇总、CI 写入/重跑和多 Agent 协作。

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

## 其他边界

- 新 Java 数据库与旧 Python 数据库分开，默认在 `backend/data/myflow.sqlite3`（从启动脚本运行时）。旧记录仍留在原项目，不自动导入。
- 不迁移旧进程内存会话。重启 Java 后会话也会丢失；已保存记录不丢。
- 报告保存的是分析结果与版本标识，不是完整仓库快照或模型内部推理。
- 版本检查是前后观察，不是原子快照；CI 成功不等于可合并；引用存在不证明模型判断正确。
- 当前为本机单用户开发服务，未实现登录、用户隔离、持久化会话、写 GitHub 操作。
- 尚未实现 DevFlow 的完整能力：Issue 评论/代码关联和人员推荐、跨 Job/PR 的 CI 关联、RAG、Planner/Observer 多 Agent、长时记忆、周报、安全草稿等。

本项目是独立学习实现；前端来自原项目，保留根目录 LICENSE 中原作者声明。简历应围绕你实际实现并能解释的能力，不宣称已有未落地的功能。
