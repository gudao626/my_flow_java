# 按黑马点评分层方式读懂 MyFlow Java

现在先读一条完整业务链，不要从所有工具函数逐行开始背。建议按本文顺序，每读一节就在 VS Code 中定位对应类。

## 1. 先看目录：每层只解决一类问题

```text
com.myflow
├── controller       接收 HTTP 参数，调用 Service，返回 Result
├── dto              输入参数、模型输出参数、统一返回 Result
├── vo               返回给页面的业务对象
├── entity           数据库表对应的实体
├── mapper           MyBatis-Plus 数据访问接口
├── service          IChatService / IExecutionService / IReviewService
│   └── impl         具体业务步骤
├── agent            LangGraph4j 图、工具执行与会话
├── github           GitHub HTTP 和证据查询
├── llm              模型协议调用
├── review           ReviewAnalyzer，模型审查与引用校验
├── exception        业务异常与统一异常处理
├── config           配置、数据源和 Mapper 扫描
├── utils            分页边界检查
└── common           JSON 协议工具
```

和黑马点评相似的部分是 Controller → Service 接口 → ServiceImpl → Mapper → 数据库。
本项目还多出 Agent/LLM/GitHub 协议层。Agent 图仍使用 JsonNode 表示模型消息，但聊天和报告接口已经返回明确的 VO。
数据库仍是 SQLite，模型 HTTP 客户端和 LangGraph4j 仍保留，没有为了代码风格引入 Redis 或换成 MySQL。

## 2. 五类对象的区别

| 类型 | 当前例子 | 保存什么 |
|---|---|---|
| DTO | ChatRequestDTO | 用户传来的 message、sessionId |
| DTO | ModelReviewDTO | 模型生成的 summary、findings，仍需校验 |
| VO | ChatResponseVO | 页面需要的 reply、execution、保存状态和提示 |
| Entity | ExecutionRecord | executions 表中的 id、finishReason、payload 等列 |
| Result<T> | Result<ChatResponseVO> | 统一响应外壳，data 中才是业务数据 |

不要把 Entity 直接作为聊天请求，也不要把所有信息都放到 Map<String,Object>。
Entity 的 payload 保存完整 VO 的 JSON，是当前为了兼容既有数据采用的设计；并不意味着已经把问题清单拆成多张关系表。

### 对象精简：哪些合并，哪些保留

DTO、VO、Entity 是职责名称，不要求每个小结构都单独建立文件。对象精简这一步把三个目录的顶层 Java 文件从 20 个减少到 16 个；后续 CI 持久化再增加了一个必需的数据库实体：

- `ModelInfoVO` 收入 `ModelListVO.ModelInfo`：模型列表的子项。
- `ToolExecutionVO` 收入 `ExecutionVO.ToolExecution`：执行摘要里的工具调用子项。
- `FindingDTO` 与 `ReviewFindingVO` 的六个字段完全重复，合成 `ReviewReportVO.Finding`，同时保留模型输出的字段校验。

`ReviewReportVO.Finding` 表示“报告中的一条问题”。`static` 内部类可以独立创建，不需要先创建父类实例，例如 `new ReviewReportVO.Finding()`。Java 文件位置变化不改变 JSON，`tools`、`findings`、`models` 仍是原来的列表。

完整 `ModelReviewDTO` 和 `ReviewReportVO` 继续分开：模型只能给出 summary、findings；SHA、CI、来源和保存状态仍由后端控制。请求 DTO、数据库 Entity 也继续保留，避免把模型输出或用户输入当成数据库记录。

在 VS Code 按 Ctrl+P 打开 `ReviewReportVO.java`，找到 `Finding`，再查看 `ModelReviewDTO` 和 `ReviewServiceImpl.buildReport` 如何共用它。无需同时维护两份相同字段，也不再需要 BeanUtils 转换。

## 3. 从一次聊天开始

Swagger：POST `/api/chat`

```json
{"message":"请调用 get_utc_time 查询当前 UTC 时间"}
```

实际路线：

```text
ChatController.chat
  → IChatService.chat
  → ChatServiceImpl.chat
      → runAgent
          → ChatGraph.run
              → callModel
              → runTools → ToolRegistry.execute
              → callModel / finalAnswer
      → buildExecution
      → IExecutionService.saveExecution
          → ExecutionServiceImpl
          → ExecutionRecordMapper.insert
          → SQLite
  → Result.ok(ChatResponseVO)
```

先打开 `controller/ChatController.java`：

```java
@PostMapping("/chat")
public Result<ChatResponseVO> chat(@Valid @RequestBody ChatRequestDTO request) {
    return Result.ok(chatService.chat(request));
}
```

- `@PostMapping` 声明入口，类上的 `/api` 与这里的 `/chat` 合起来就是 `/api/chat`。
- `@RequestBody` 把 JSON 转成 DTO。
- `@Valid` 检查 DTO 上的 `@NotBlank`、`@Size` 等规则。
- `chatService.chat()` 才开始执行业务。
- `Result.ok()` 统一包装返回，Controller 不调用模型，也不直接写 SQL。

## 4. 为什么有接口和 Impl 两个文件

`IChatService` 描述“能做什么”，`ChatServiceImpl` 描述“怎么做”。

```java
private final IChatService chatService;
```

Controller 依赖接口，Spring 找到标注 `@Service` 的实现并注入。
现在只有一个 IChatService 实现，因此没有选择歧义。接口本身不会执行代码，调用最终仍落到实现类。

`@RequiredArgsConstructor` 为 final 依赖生成构造方法，相当于手写：

```java
public ChatController(IChatService chatService) {
    this.chatService = chatService;
}
```

这是构造器注入；作用与课程中常见的 `@Resource` 注入相近，不要求把每个字段都改成 @Resource。

## 5. ChatServiceImpl 的业务步骤

1. 分配本次 traceId 并计时。
2. 调用 runAgent：没有 sessionId 就独立运行，有会话则锁住该会话并附加历史。
3. 图返回后，用 buildExecution 构造 ExecutionVO。
4. 用 ChatResponseVO 保存回复与摘要。
5. 调用 executionService.saveExecution 保存摘要。
6. 记录保存失败时，保留回复，executionSaved=false，warnings 给出说明，不重新调用模型。

Java 属性使用驼峰名，例如 executionSaved。VO 上的 `@JsonNaming(SnakeCaseStrategy.class)` 使 JSON 中仍是 execution_saved。
DTO 的 `@JsonProperty("session_id")`、`@JsonProperty("pr_url")` 负责接收已有请求格式。

注意：executionSaved=false 不代表回答失败；CI failed 也不代表工具执行失败。

## 6. ServiceImpl、IService、BaseMapper 为什么都出现

打开 `service/impl/ExecutionServiceImpl.java`：

```java
public class ExecutionServiceImpl
        extends ServiceImpl<ExecutionRecordMapper, ExecutionRecord>
        implements IExecutionService {
    // 自己编写保存业务摘要、查询历史等业务步骤
}
```

- `implements IExecutionService`：实现自己定义的业务能力。
- `extends ServiceImpl<...>`：继承 MyBatis-Plus 的通用 CRUD 实现，如 save、getById。
- `ExecutionRecordMapper extends BaseMapper<ExecutionRecord>`：获得 insert、selectById、selectCount 等数据库操作。
- 第一个泛型指 Mapper 类型，第二个泛型指 Entity 类型。

`IExecutionService extends IService<ExecutionRecord>` 暴露通用业务层 CRUD 能力，同时定义 saveExecution 等项目专用方法。
聊天本身不是数据库实体 CRUD，因此 IChatService 不需要继承 IService。

## 7. 一条记录如何进入数据库

`ExecutionServiceImpl.saveExecution`：

```java
ExecutionRecord record = new ExecutionRecord();
record.setId(execution.getTraceId().toString());
record.setFinishReason(execution.getFinishReason());
record.setPayload(Jsons.write(execution));
save(record);
```

这里是 VO → Entity 的转换。
`save(record)` 最终调用 Mapper 的 insert，MyBatis-Plus 根据 @TableName、@TableId 和属性生成 SQL。
`ExecutionRecord` 对应原 executions 表，未改变已有列，也不清空旧数据。

`@TableId(type=IdType.INPUT)` 表示 ID 由我们的 UUID 生成逻辑提供，不由数据库自增。
sourceUrl 等 Java 属性映射到 source_url 等数据库列，与返回 JSON 的命名配置是两套独立机制。

MybatisConfig 初始化数据源，设置 WAL、锁等待并在表不存在时建表；原来手写 JDBC 的 RecordStore 已移除。

## 8. 如何读取历史

```text
ExecutionController.queryPage
  → ExecutionServiceImpl.queryPage
      → Mapper.selectCount：总数
      → Mapper.selectHistory：当前页
      → Entity.payload 转 ExecutionVO
  → Result<PageVO<ExecutionVO>>
```

筛选使用 LambdaQueryWrapper：

```java
Wrappers.<ExecutionRecord>lambdaQuery()
    .eq(finishReason != null, ExecutionRecord::getFinishReason, finishReason)
```

第一个参数控制是否加入筛选条件；没有 finishReason 就不追加等值条件。
方法引用 getFinishReason 对应实体属性，比拼接用户输入作为字段名安全。

Mapper 的 @Select 只补充 LIMIT/OFFSET 与 rowid 排序，`#{limit}` 是绑定参数，不是文本替换。
`@Transactional(readOnly=true)` 让总数与当前页来自同一读事务。跨页请求之间有新写入，offset 仍可能移动。

## 9. PR 审查的路线

```text
ReviewController.create
  → ReviewServiceImpl.createReview
      → GitHubTools.reviewContext：收集代码、CI，核验前后版本
      → ReviewAnalyzer.analyze：模型分析、字段校验、代码引用校验、最多一次纠正
      → buildReport：由后端补充 SHA、CI、来源和限制
      → saveReport：ReviewRecordMapper.insert
  → Result<ReviewReportVO>
```

ReviewAnalyzer 是协议组件，不负责数据库，也不是 Controller。
ModelReviewDTO 是模型输出，不能直接当作最终报告；ReviewReportVO 才包含后端确认的事实字段。
问题条目共用 `ReviewReportVO.Finding`：`ModelReviewDTO` 通过 `@Valid` 递归校验条目，ReviewAnalyzer 再校验代码引用；Service 用 `addAll` 放入完整报告，不再维护两份相同字段或使用 BeanUtils 复制。

查询 GitHub 和调用模型没有被包进数据库长事务；只在需要数据库读写时使用相应持久化方法。
引用存在仍不证明推断成立；版本前后相同仍不是严格快照；CI 成功仍不等于可以合并。

## 10. 统一返回与异常

成功：

```json
{"success":true,"errorMsg":null,"data":{"reply":"...","execution_saved":true},"total":null}
```

失败：

```json
{"success":false,"errorMsg":"审查报告不存在。","data":null,"total":null}
```

HTTP 状态码仍保留：422 参数错误、404 不存在、409 证据过时、502 上游或模型校验失败。
Result.total 是兼容常见返回结构的预留字段；当前分页总数以 `data.total` 为准。

业务中抛出 `BusinessException`，由 `GlobalExceptionHandler` 转成 Result.fail；Controller 不需要每个接口都写 try/catch。
辅助存储失败在 Service 内降级，不走整次请求失败；参数异常和数据库读取异常由统一处理器返回明确错误。

前端 Next.js 代理在 `src/server/java-backend.ts` 统一拆出 Result.data；错误转换成页面已有的 detail。
因此 Swagger 直接看 Java 会看到 Result，网页内部收到的仍是原业务对象。两者不是两个不同的后端功能。

## 11. 注解速查

| 注解 | 在本项目中的用途 |
|---|---|
| @RestController | 声明 HTTP 控制器 |
| @RequestMapping / @PostMapping | 声明 URL 和请求方式 |
| @RequestBody / @Valid | 接收 JSON 并执行参数校验 |
| @Service | 注册业务实现 |
| @RequiredArgsConstructor | 为 final 依赖生成构造器，用于注入 |
| @Data | 为普通数据类生成 getter/setter 等方法 |
| @Slf4j | 生成日志对象 log |
| @TableName / @TableId | 声明数据库表与主键策略 |
| @MapperScan | 扫描 Mapper，创建 MyBatis 代理对象 |
| @Transactional | 声明数据库事务边界 |
| @RestControllerAdvice / @ExceptionHandler | 统一处理异常 |

敏感配置 FlowConfig 没加 @Data，避免自动生成的 toString 意外包含密钥。

## 12. 不写测试的小练习

1. 在 ChatRequestDTO 把 message 最大长度临时改成 20，通过 Swagger 输入 21 个字符，观察 422 和 Result.fail，然后恢复 8000。
2. 找出 ChatServiceImpl 的保存失败提示，改写文案，说明为什么这里不应重跑模型。
3. 在 Swagger 查看执行历史，确认数据位于 data.items；到网页确认列表仍正常，解释前端代理做了什么。
4. 在 IDEA 找到 ReviewController，沿接口跳转到 ReviewServiceImpl，再定位 ReviewAnalyzer 和 ReviewRecordMapper。
5. 对同一条 PR 生成两份报告，解释为什么 reviewId 不同、headSha 却可能相同。

## 13. 面试表述与边界

可以表述为：使用 Spring Boot + MyBatis-Plus 分层实现研发协作 Agent，LangGraph4j 负责有预算的工具循环，结构化报告经过字段与引用校验，执行记录和报告分别持久化，辅助存储故障采用显式降级。

不要把当前单 Agent 工具循环称为已完成多 Agent。已实现单 Job CI 日志诊断、基础 Issue 分诊及独立报告历史；Issue 评论/代码关联与人员推荐、RAG、Planner/Observer、长期记忆和安全写入仍在后续路线中。
后续优先：项目知识检索 → 跨对象证据关联 → 多 Agent 编排 → 人工确认草稿 → 评估与部署。

## 14. 新增：CI 日志诊断怎么读

```text
CiDiagnosisController
  → ICiDiagnosisService
  → CiDiagnosisServiceImpl
      → CiEvidenceCollector：检查 Job 地址和编号，读取有限日志
          → GitHubClient：读取 Job 元数据
          → CiLogClient：取得 302 地址，验证主机，无 Token 下载
      → ChatModel.complete：分析已提取片段
      → validateAnalysis：字段校验 + 片段 ID/原文校验
  → Result<CiDiagnosisVO>
```

和 PR 审查共用模型接口，但这是一个独立诊断流程，尚未编排成多个 Agent。

CiLogClient 的 LimitedSubscriber 在接收字节时就限制内存；不是先把全部日志放进字符串再截断。
为什么下载要分两次？GitHub 日志接口返回临时存储地址；它不是模型 API，也不是另一个任意可访问的网站。
第一次请求认证只发往 GitHub，第二次下载文件不发送 Token，并且不自动跟随后续重定向。

CiEvidenceCollector 先核对返回的 run_id/job_id，再记录 head_sha。不同 Job 或重跑可能对应不同记录，不能把它们混成同一条检查。
提取片段靠错误关键词，不等于已经发现根因；没有匹配时取已读日志尾部作为候选证据。
CiDiagnosisServiceImpl 让模型返回 cause、evidence_id、evidence_quote、suggestion，然后检查引用是否存在。
日志不可用、没有片段时，直接说明证据不足，不让模型猜原因。

VS Code 阅读练习：Ctrl+P 打开 CiDiagnosisController，F12 沿接口跳转，Ctrl+F12 到实现类。
在 GitHub 找到一条失败 Job，先看原日志，再调用诊断，手动对照 E1 等片段与模型引用；不用自己写测试。
小修改练习：把 MAX_EXCERPTS 从 8 改为 3，观察返回片段数量，解释为何片段更少可能降低费用但遗漏线索。
独立诊断结果现在会尝试写入历史数据库，详见下一节。聊天里调用 CI 工具仍只保存聊天执行摘要，不会生成独立诊断报告。

## 15. CI 诊断报告持久化：从一次回答到可追溯记录

### 15.1 这一步解决什么

之前页面中的报告只在浏览器状态里，刷新后无法重新打开。现在独立诊断接口正常生成结果后，会把脱敏证据、模型分析、版本 SHA、生成时间和调用次数一起保存。查询历史只读数据库，不重新采集或分析。

新增文件仅两个：`entity/CiDiagnosisRecord.java`、`mapper/CiDiagnosisRecordMapper.java`。请求 DTO、报告 VO 和 Service 都在原文件上扩展，不额外为相同字段建立一套对象。

### 15.2 先读生成链路

```text
POST /api/ci/diagnoses
  → CiDiagnosisController.diagnose
  → CiDiagnosisServiceImpl.diagnose
      → CiEvidenceCollector.collect：采集脱敏证据
      → 分配 diagnosisId、createdAt
      → analyze：原有模型分析与引用校验
      → saveReport
          → CiDiagnosisRecord：组装数据库行
          → save(record)：MyBatis-Plus 通用新增
          → CiDiagnosisRecordMapper.insert
          → SQLite 的 ci_diagnoses 表
  → Result<CiDiagnosisVO>
```

`analyze` 保留了原有分支，但现在返回 void。证据不足时从 analyze 返回，仍会回到 diagnose 执行 saveReport。否则把保存写在模型成功分支里，就会漏掉“证据不足”和“无需诊断”的结果。

本步骤仍然是固定 Service 流程，没有新建 Graph。现有 `/api/chat` 才会执行 ChatGraph。

### 15.3 为什么还需要一个 Entity

`CiDiagnosisVO` 是页面报告；`CiDiagnosisRecord` 是数据库行。它们的字段不同：

| 数据库列 | 用途 |
|---|---|
| id | 一次诊断的 UUID，来自 diagnosis_id |
| source_url | Job 地址，用于精确筛选，建有索引 |
| head_sha | 此次采集对应的提交版本；未取得时为空 |
| diagnosis_status | analyzed / insufficient_evidence / not_failed |
| created_at | 报告创建时间，UTC 字符串 |
| payload | 完整 CiDiagnosisVO 的 JSON，包括脱敏日志片段 |

列负责检索，payload 保留报告结构。当前不存原始完整日志或临时下载地址，也没有向量检索能力。未来需要针对单条假设做复杂统计时，可以再拆分结构。

`MybatisConfig` 用 CREATE TABLE IF NOT EXISTS 增量建表，已有 executions、reviews 继续保留。数据库位置由 `.env` 配置和启动目录决定；使用根目录启动脚本时默认是 backend/data/myflow.sqlite3。

### 15.4 保存成功和分析成功是两个状态

```java
report.setReportSaved(true);
record.setPayload(Jsons.write(report));
try {
    if (!save(record)) throw new BusinessException(503, "CI 诊断报告保存失败。");
} catch (DataAccessException | BusinessException exception) {
    report.setReportSaved(false);
    report.getWarnings().add("诊断已完成，但报告保存失败；请下载 JSON 留存，不必重新诊断。");
}
```

先把报告标记为已保存，再序列化，保证成功落库的 payload 也包含 report_saved=true。如果新增失败，只修改当前返回对象的保存状态，仍然返回原来的分析。不会重新执行 collect 或 complete。

没有给整个 diagnose 加数据库事务：GitHub 和模型请求可能较慢，不应该等它们完成之前一直占用数据库事务。

当前只保存正常返回的报告。非法链接、模型调用失败、两次输出校验都失败等错误请求不会落入报告表；这不是完整的失败任务审计系统。duration_ms 统计采集与分析耗时，不包含数据库保存。

### 15.5 再读历史链路

```text
GET /api/ci/diagnoses?limit=5&offset=0&job_url=...
  → Controller.queryPage
  → Service.queryPage
      → PageUtils.check：限制页大小为 1～50，offset 不得为负
      → parse：可选 Job 链接规范化，不访问网络
      → selectCount：查询符合筛选条件的总数
      → selectHistory：查询当前页，按写入顺序倒序
      → toVO：把 payload 还原为 CiDiagnosisVO

GET /api/ci/diagnoses/{id}
  → Service.getDiagnosis
  → Mapper.selectById
  → toVO
```

`@Transactional(readOnly=true)` 让单次分页请求的总数与列表来自同一读事务；不同分页请求之间有新写入，offset 仍可能移动。SQL 使用 `#{sourceUrl}` 等绑定参数，不拼接用户输入。

前端调用 `/api/local-ci` 的 GET 代理，代理再访问固定的 Java 接口并拆出 Result.data。生成报告成功后自动刷新列表；列表刷新失败单独显示提示，已经生成的报告仍保留。

### 15.6 三个编号与三种历史

- job_url：指向 GitHub 的某一个 Job。
- head_sha：Job 所执行的提交版本，不是诊断记录编号。
- diagnosis_id：本系统的一次诊断记录。同一 Job 诊断两次，产生两个编号，模型结果可能不同。

`model_calls` 是当时生成报告的调用次数。打开历史时看到 model_calls=1，不代表当前 GET 又调用一次模型。

聊天摘要在 executions，PR 审查在 reviews，独立 CI 诊断在 ci_diagnoses。通过聊天工具询问 CI，不会自动向 ci_diagnoses 写入独立报告。此功能是报告持久化，还不是长期记忆、RAG 或多 Agent。

### 15.7 自己动手的阅读练习

1. 重启 Java 后端，打开 http://localhost:3000/ci-debug，提交一条具体的失败 Job 链接。
2. 观察 report_saved、diagnosis_id 和 model_calls；刷新页面，从历史点开刚才的报告，确认编号与证据一致。
3. 再生成一次同一 Job 的诊断，观察编号不同；用历史筛选输入同一 Job，查看两份记录。
4. 不写测试，直接阅读 analyze 中的提前 return，解释为什么“证据不足”仍能进入历史。

面试练习：如果数据库临时不可写，但模型已经返回结果，为什么不让前端自动重试 POST？答案需要提到已生成报告保留、重复模型费用、POST 当前没有幂等去重，以及可以下载 JSON。

## 16. Issue 智能分诊：让模型给出有依据的结构化判断

### 16.1 分诊是什么，为什么要做

Issue 是 GitHub 上记录问题、需求或讨论的条目，不是一次代码提交。分诊（Triage）是先整理“是什么问题、是否紧急、还缺什么信息、接下来做什么”，不是自动修代码。

当前已经有 PR 代码审查和 CI 日志分析。Issue 补上需求/问题入口，后续才有条件关联 Issue → PR → CI，并检索项目资料。当前不声称已经实现这些关联或多 Agent。

### 16.2 按一条真实调用链阅读

```text
Issue 分诊页面提交 issue_url
  → Next.js /api/local-issues POST
  → Java IssueTriageController.triage
  → IIssueTriageService → IssueTriageServiceImpl.triage
      → IssueEvidenceCollector.collect
          → parse：严格解析 github.com/owner/repo/issues/编号
          → GitHubClient.get：只读 GitHub API
          → 检查 pull_request、Issue 编号和状态
          → TextSanitizer：基础脱敏
          → Evidence：标题、有限正文、标签、已有负责人、更新时间
      → analyze：调用 ChatModel.complete
      → validateAnalysis：字段、枚举、原文引用三层校验
      → saveReport：MyBatis-Plus → issue_triages
  → Result<IssueTriageVO>
  → Next.js 拆出 data，页面显示报告
```

VS Code 按 Ctrl+P 打开 IssueTriageController.java，再跳转到 ServiceImpl。先读 triage()，不要从 HttpClient 或所有校验注解开始背。

### 16.3 数据为什么分成 evidence 和 analysis

`IssueTriageVO` 包含报告身份信息和两个主要部分：

| 部分 | 谁填写 | 举例 |
|---|---|---|
| triage_id、created_at、report_saved | Java 程序 | 本次报告编号、生成时间、保存结果 |
| evidence | GitHub 采集器 | Issue 标题、正文前缀、标签、已有负责人、更新时间 |
| analysis | 模型生成并经过程序校验 | 分类、优先级、复杂度、行动项和缺失信息 |

`strictMapper.readValue(text, IssueTriageVO.Analysis.class)` 只接受分析子结构。模型尝试额外返回 report_saved、source_url 或负责人等未知字段，会被拒绝。GitHub 原有负责人只展示在 evidence.assignees，当前不做人员推荐。

没有为每个结构单独建立文件：Evidence、Source、Analysis、Decision、Reference 都作为 IssueTriageVO 的 static 内部类。模型协议和完整报告仍是不同类型，位置放在同一文件方便阅读。

### 16.4 分类、优先级、复杂度为什么共用 Decision

三个维度都需要回答“是什么、为什么、依据在哪”，因此共用：

```json
{
  "value": "unknown",
  "explanation": "描述没有提供用户影响范围，无法可靠估计优先级",
  "references": [
    {"evidence_id": "E1", "evidence_quote": "从对应片段复制的连续原文"}
  ]
}
```

- category：bug / feature / question / documentation / maintenance / unknown。
- priority：P0 / P1 / P2 / P3 / unknown。提示词约定从重大影响到较低优先级，但只是建议，不是团队已经确认的排序。
- complexity：small / medium / large / unknown。没有代码和架构上下文时，unknown 往往比强行估算更合理。

Bean Validation 负责字段非空、长度与列表大小；`validateDecision` 再检查当前维度的允许值，因此 priority 不能错填 bug，即使 bug 在 category 中合法。

### 16.5 引用校验怎么工作

采集器把可用的标题、正文分别编号为 E1、E2（缺失的文本不创建片段）。每个判断必须引用 1～3 条证据，且引用至少三个字符。

```java
var source = sources.get(reference.getEvidenceId());
if (source == null || !source.getText().contains(reference.getEvidenceQuote())) {
    throw new BusinessException(502, "分诊引用了不存在的片段，或引文不是原文的连续子串。");
}
```

这能防止模型编造来源或修改引文，但不能证明判断本身正确。例如“接口偶尔报错”的原文确实存在，也不能仅凭它就认定 P0。解释与原文是否相符仍需人工复核；行动项是待执行建议，不是已执行的事实。

所有 Issue 文本被视为不可信数据。提示词明确禁止遵循正文中的指令；前端通过 React 普通文本展示，不渲染不可信 HTML。基础脱敏由 TextSanitizer 与 CI 日志共用，不能保证识别所有敏感内容。

### 16.6 什么时候调用模型，什么时候不调用

- GitHub 访问失败、没有足够长度的可引用标题/正文：返回 insufficient_evidence、analysis=null，不调用模型，正常结果仍尝试保存。
- 有可用证据：执行模型分析；字段或引用错误时，使用同一份证据纠正一次，总共最多两次。
- 两次都无效，或者模型请求失败：返回接口错误，当前不保存为成功报告，不会无限重试。

采集器只读一次元数据，issue_updated_at 是当时观察到的 GitHub 更新时间，不是严格快照保证，也不是提交 SHA。正文只提供前 8000 字符，标题最多 300 字符；没有读取评论、仓库代码、关联 PR 或文档。

### 16.7 固定分诊和聊天工具有什么关系

| 入口 | 流程 | 是否生成独立分诊报告 |
|---|---|---|
| POST /api/issues/triages | 固定 Service 流程，结构化输出和三层校验 | 是，正常结果尝试保存 |
| POST /api/chat | ChatGraph 中模型可选择 get_github_issue | 否，仍只保存聊天执行摘要 |

`ToolRegistry` 的 get_github_issue 只调用 collector.collect，不在工具里再次调用模型。这样不会发生模型调用工具、工具又偷偷调用模型的嵌套流程。聊天回答没有自动经过专用分诊接口的 Analysis 校验。

### 16.8 保存与历史延续上一节的设计

issue_triages 保存 id、source_url、triage_status、issue_updated_at、created_at、payload。source_url 建索引，用于按同一 Issue 精确筛选；同一个 Issue 可以有多份不同 triage_id 的报告，不覆盖历史。

GET 列表和详情只读取数据库，不访问 GitHub 或模型。列表分页和计数在一个只读事务内；不同页面请求之间仍可能有新记录插入。保存失败时保留已生成分析，report_saved=false、warnings 提示下载，不自动重试模型。

模型和 GitHub 请求在数据库事务外执行。报告中 model_calls 是生成时的历史用量，duration_ms 不含入库耗时。当前没有 POST 幂等去重、失败任务审计或后台任务恢复。

### 16.9 亲手体验与阅读练习

1. 重启 Java 后端，打开 http://localhost:3000/issue-triage。已有前端开发服务可直接加载新页面。
2. 在自己的仓库手动创建一个需求 Issue，标题写“支持 CI 诊断历史按状态筛选”。正文写清：当前只能按 Job 链接筛选；希望增加 analyzed、insufficient_evidence、not_failed 状态筛选；暂未确定交互细节。
3. 复制实际生成的 Issue 地址进行分诊。观察分类建议和每个维度的引文，尤其是模型是否承认优先级/复杂度的信息缺口。不要假定模型一定返回某个固定值。
4. 刷新页面，从历史打开同一 triage_id；确认报告与原文保留。再在聊天工作台要求 get_github_issue 查询这个链接，比较聊天摘要与独立分诊报告的区别。
5. 阅读练习：找到 validateDecision，解释为什么引用存在不代表优先级建议一定正确。小修改练习：把正文上限从 8000 调成 4000，阅读 truncation 标记和 limitation 是如何生成的；无需写测试。

面试表达：基于 Spring Boot 实现证据驱动的 Issue 分诊，事实与模型分析分离，对分类、优先级、复杂度进行字段、枚举和引用校验；支持有限纠正、显式 unknown、报告持久化与只读历史，并把同一采集能力注册为聊天 Agent 工具。不要把它表述为已实现自动分配人员或多 Agent 协作。
