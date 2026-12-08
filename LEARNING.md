# 读懂 MyFlow Java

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
当前数据库已迁到 MySQL；模型 HTTP 客户端和 LangGraph4j 仍保留。旧 SQLite 文件只供一次性迁移与回退核对。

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
          → MySQL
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

Mapper 的 @Select 只补充 LIMIT/OFFSET 与 `seq` 排序，`#{limit}` 是绑定参数，不是文本替换；`seq` 保存了旧库的插入顺序。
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

不要把聊天中的单 Agent 工具循环称为完整多 Agent 平台。已实现单 Job CI 日志诊断、基础 Issue 分诊及独立报告历史；第 19 节加入独立的受控 PR × CI 协作图，自主 Planner/Observer、Issue 评论/代码关联与人员推荐、完整 RAG 评估、长期记忆和安全写入仍在后续路线中。
已补上基础词法知识检索、当前版本管理和聊天工具；后续优先：检索质量评估 → 跨对象证据关联 → 多 Agent 编排 → 人工确认草稿 → 评估与部署。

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
          → MySQL 的 ci_diagnoses 表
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

`MybatisConfig` 在 MySQL 上执行 `schema-mysql.sql` 的 `CREATE TABLE IF NOT EXISTS`，已有 executions、reviews 等记录继续保留。连接参数从根目录 `.env` 读取，默认连接本机 `myflow` 库；旧 SQLite 文件仅供迁移。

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

## 17. 项目知识检索：让 Agent 先查文档，再回答

### 17.1 这一步实现到哪里

之前 Agent 的工具主要查询 GitHub。现在新增本地知识库：手工导入文本 → 脱敏 → 分段 → 词项/向量索引 → BM25 与向量混合检索 → 把原文返回给聊天模型。未配置外部 Embedding 时仍可用本地哈希基线，不要求本地部署向量数据库。

当前没有自动同步仓库文档、向量语义召回、重排模型、答案引用强校验或完整 RAG 评估。当前版本管理在第 18 节实现。PR/CI/Issue 的固定分析流程也不会自动查询知识库；本步骤先接入聊天 Graph。

### 17.2 按三条链路阅读

```text
导入（固定流程，不调用模型）
POST /api/knowledge/documents
  → KnowledgeController → KnowledgeServiceImpl.importDocument
  → 脱敏并统一换行 → 版本哈希、稳定 ID → KnowledgeText.split
  → knowledge_documents + knowledge_chunks + knowledge_terms，在同一事务中提交

页面检索（固定流程，不调用模型）
GET /api/knowledge/search?q=启动后端
  → KnowledgeText.terms → 生成安全 MATCH 表达式
  → KnowledgeChunkMapper.search → MySQL 词项倒排表 + BM25 排序 → 带来源的片段

聊天问答（进入现有 Graph）
POST /api/chat
  → ChatGraph.call_model：模型选择 search_knowledge
  → run_tool → ToolRegistry → KnowledgeServiceImpl.search
  → 原文片段作为工具结果交回模型 → 模型组织回答
```

先 Ctrl+P 打开 KnowledgeServiceImpl.java，依次读 importDocument、search，再看 KnowledgeText 和两个 Mapper。工具本身不调用模型；没有额外的嵌套 Agent。

### 17.3 导入的是什么

请求只有 title、source_ref、content。前端可以读取本机 UTF-8 Markdown/TXT 文件，把文本放进请求；也可直接粘贴正文。Java 不根据 source_ref 读取文件或下载网页，source_ref 只是用户填写的来源标签。

正文最多 60000 个 Java 字符。程序基础脱敏并将 CRLF/CR 转成 LF，再计算 SHA-256。这个 content_hash 标识导入的脱敏文本版本，不是 Git commit SHA，也不证明来源标签真实。

相同标题、来源标签和脱敏正文得到相同文档 ID；`INSERT IGNORE` 避免重复建立片段和索引。正文变化得到新文档记录，旧版本继续保留。第 18 节增加版本指针后，同一来源只检索当前版，历史版仍能查看和切回。

### 17.4 为什么分段并保留重叠

CHUNK_SIZE=1200、OVERLAP=200，单位是 Java UTF-16 字符；边界会避开拆断表情等代理对。通常一个片段是第 0～1200 字符，下一个从第 1000 字符附近继续。相邻片段保留上下文，减少错误说明或定义在边界被切断后的信息丢失。

每个片段存 document_id、chunk_index、start_line、end_line、content。片段原文来自脱敏后的正文子串，没有让模型改写。行号按统一换行后的版本计算，可能从一行的中间开始/结束；不是原文件未经处理的字节偏移。

1200/200 是当前工程参数，不是经过检索评估证明的最优值。重叠会增加存储和模型上下文，命中片段也可能包含重复信息。

### 17.5 三种表分别解决什么

| 表 | 保存内容 | 用途 |
|---|---|---|
| knowledge_documents | 标题、来源、版本哈希、完整脱敏正文、片段数 | 文档详情与版本定位 |
| knowledge_chunks | 分段原文和行号 | 命中后返回可核对证据 |
| knowledge_terms | 词项、片段 ID、出现次数 | MySQL 倒排索引与 BM25 计算输入 |

三张都是 MySQL 普通表。`knowledge_terms` 的 `(term, chunk_id)` 是主键；查询先按词命中片段，再连接文档和当前版本指针，并不是用 SQL LIKE 扫描所有文档。KnowledgeDocument.Chunk 是静态子实体，两个 Mapper 分别负责文档和片段/索引。

importDocument 上的 @Transactional 保证全部提交或全部回滚。索引写入一半失败时，不能留下只有元数据但搜不到正文的半成品。这里可以用事务，因为全部是本地数据库操作，没有等待外部模型或 GitHub。

### 17.6 中文和英文怎么检索

索引和查询使用同一套分词。中文连续文本按重叠双字词处理，例如“启动后端”生成“启动、动后、后端”；英文与代码标识符按词提取并转小写。索引保留重复词，用于词频统计；查询去重、最多取前 16 个词，以 OR 组合，允许部分关键词命中。

这能支持简单的中文关键词检索，但不是专业中文分词器。单字、同义词或改写问题可能不能命中；提问时用简短、贴近正文的关键词。标题是元数据，当前全文索引只覆盖正文片段。

SQL 的 `IN` 列表由 MyBatis `<foreach>` 生成，每个词使用 `#{term}` 参数绑定；用户输入不会直接拼成 SQL 语法。

当前在一次 MySQL 查询中计算 BM25：只把生效文档的片段纳入语料，计算语料片段数 N、每个片段的词数 dl、平均长度 avgdl 和查询词的文档频率 df；结合索引中的词频 tf 得到分数。接口返回 `rank=-BM25`，越小越靠前；它不是回答正确率或置信度。查询时现算这些统计量，适合当前小规模本地知识库，语料显著变大后需要评估延迟并考虑维护统计表。

### 17.7 返回的证据如何定位

每个 Hit 返回 document_id、content_hash、source_ref、chunk_index、start_line/end_line、content，以及 citation_id，形式为 K:文档UUID:片段编号。

文档 ID 和哈希定位版本，行号缩小阅读范围，content 是本次真正提供给模型的原文。系统提示词要求模型引用这些字段，但当前没有对聊天答案做程序强制校验。不能把“检索返回了来源”说成“模型每句话都已经证据校验”。

search 的 status=empty 表示词法未命中，不代表知识库一定没有相关信息。工具和页面检索均不消耗模型额度；通过聊天回答仍使用已有模型调用和工具预算。

### 17.8 自己体验，不需要写测试

1. 重启后端，打开 http://localhost:3000/knowledge，选择项目 docs/knowledge-demo.md 并导入。
2. 检索“启动后端”或“report_saved”，对照返回片段、行号、文档版本和引用 ID。
3. 在工作台发送：“请先调用 search_knowledge 检索 report_saved，再根据文档解释它的含义，注明引用 ID 和来源行号。”在执行摘要中查看工具名。
4. 再导入同一文件，观察 already_exists=true、文档数不增加。改变正文后再导入，观察新 ID/哈希，旧版本仍能查看。
5. 阅读练习：为什么导入文档要使用事务，而 PR/CI 调用模型时不应开启长数据库事务？
6. 小修改练习：把 OVERLAP 从 200 改为 100，在修改来源标签后重新导入较长的文档，观察片段边界。不要假定修改参数会自动重建旧索引；当前重复导入复用原记录，尚未实现重建任务。

面试可以表述为：实现手工研发文档导入、版本定位、重叠分段与 MySQL 词项倒排检索，在当前生效版本语料上计算 BM25，并进一步接入可插拔 Embedding、余弦召回、RRF 融合和轻量重排，将证据查询封装成 LangGraph4j 工具；通过事务保证文档、片段、词项和向量的一致性。真实检索评测和强制答案引用校验仍是后续改进项。

## 18. 知识库生效版本：避免把旧说明当成当前事实

本节记录当时按 `source_ref` 管理版本的实现过程；当前代码已在第 31 节升级为 `(repo_url, source_ref)`，以下旧 SQL 片段用于理解版本指针演进，不是现行 SQL。

### 18.1 先理解问题

同一份文档旧版写端口 8001，新版写 8002。如果两份都被检索，模型就可能混用版本。提高 Prompt 的要求不能替代数据过滤，所以这一步在检索前明确“哪个版本生效”。

本步骤没有增加 Java 数据类，也没有修改 ChatGraph 或 ToolRegistry。现有 search_knowledge 继续调用同一个 Service.search，底层查询统一过滤当前版本，页面和聊天一起生效。

### 18.2 文档身份与来源身份是两回事

| 字段 | 代表什么 |
|---|---|
| document_id | 一份不可覆盖的文档记录，含标题、来源与正文身份 |
| content_hash | 脱敏正文的 SHA-256，用于核对内容版本 |
| source_ref | 同一逻辑资料的分组键，按精确字符串匹配 |
| active | 查询时计算的展示属性，表示是否为该来源当前指向的文档 |

例如 my_flow_java/docs/dev.md 可以对应 V1、V2 两份文档 ID；knowledge_sources 只保存一行，把它指向 V2。另一项目必须用不同来源标签，否则会被当作同一组版本。标题变了但来源相同，仍属于这一组。

### 18.3 为什么使用指针表，而不是多个 active=true/false

```text
knowledge_documents：V1、V2、V3 全部保留
knowledge_sources：source_ref（主键） → active_document_id
```

一个来源作为主键只能有一行，所以只可能指向一个当前文档。不需要先把所有版本改成 false 再把目标改成 true，也不会用多个布尔标记表示相互排斥的状态。

KnowledgeDocument.active 用 @TableField(exist=false) 标注，因为普通文档表里没有 active 列。Mapper 通过 LEFT JOIN 指针表，计算 CASE WHEN s.active_document_id=d.id THEN 1 ELSE 0 END AS active，供列表、详情和响应使用。

### 18.4 导入流程发生了什么变化

```text
新文档：保存元数据 → 片段 → MySQL 词项索引 → 设置当前指针 → 事务提交
重复文档：复用原记录 → 返回它此刻的 active 状态，不修改指针
```

为什么重复导入不切回旧版？重复提交、重选旧文件不应悄悄改变当前资料；用户要回退时，应显式点击“设为当前”。

设置指针也位于 importDocument 的事务中。任何片段或索引写入失败，旧指针继续保留，不出现新版仅部分可检索的窗口。

### 18.5 手工切换怎样实现

```text
POST /api/knowledge/documents/{id}/activate
  → KnowledgeController.activate
  → KnowledgeServiceImpl.activateVersion
  → KnowledgeDocumentMapper.activateVersion
  → 返回含 active=true 的目标文档
```

SQL 的核心是：

```sql
INSERT INTO knowledge_sources(source_ref,active_document_id)
SELECT source_ref,id FROM knowledge_documents WHERE id = ?
ON DUPLICATE KEY UPDATE active_document_id=VALUES(active_document_id);
```

来源由数据库根据目标文档 ID 读取，浏览器不传 source_ref。不存在的文档不会产生指针，接口返回 404；非法 UUID 返回 422。

activateVersion 开启短事务，先执行 UPSERT，再读取展示结果。MySQL 对新插入、更新、无变化的影响行数分别可能返回 1、2、0，Service 对已有且已激活的版本允许幂等返回。两个请求并发切换时由 MySQL 行锁串行化同一来源指针的写入；当前没有 expected_current_id 或乐观锁冲突提示。接口成功代表该操作已提交，不保证之后不会被另一个请求改掉。

### 18.6 检索真正在哪里过滤

KnowledgeChunkMapper.search 新增：

```sql
JOIN knowledge_sources s
  ON s.source_ref=d.source_ref AND s.active_document_id=d.id
```

这个关联发生在数据库查询中、LIMIT 之前。不能先取前 5 条再在 Java 中丢掉旧版，否则可能被旧版挤占名额，漏掉后面的当前资料。

旧片段和旧 MySQL 词项索引没有删除，历史仍可按 document_id 打开。检索查询在 `LIMIT` 前过滤当前版本，评分只按每个命中片段的查询词频计算；该实现不能解决不同 source_ref 之间的事实冲突。

### 18.7 升级和重启怎么处理

MybatisConfig 只增量创建表，不在每次启动时修改版本指针。一次性迁移程序会复制旧库 `knowledge_sources` 的当前版本指针；新导入和手工切换由业务 Service 更新。

因此你手动切回 V1 后重启，初始化建表不会悄悄切到 V2。旧文档、已有聊天和审查报告均保留。

### 18.8 页面行为与时间边界

页面显示“当前检索版本”或“历史版本”，历史记录旁可以点击“设为当前”。切换成功后清空旧检索结果，提示重新查询；如果刷新列表失败，仍保留切换成功的结果并单独提示。

切换影响之后执行的查询，不会撤回已经返回的片段、改写已生成的聊天回答，或清空会话历史中的旧答案。需要模型重新回答时，应明确要求再次调用 search_knowledge。一次查询按事务快照读取，不能承诺整个聊天循环都使用同一个知识库版本。

### 18.9 自己动手的练习

1. 打开知识库，标题填写“版本演示”，来源填写 demo/version-guide.md，正文填写“演示部署代号为 Blue Pine”，导入。
2. 保持标题和来源相同，正文改成“演示部署代号为 Orange Maple”，再次导入。查看 Blue Pine 对应记录变成历史，Orange Maple 为当前。
3. 搜索 Blue Pine，应不再因该旧文档命中；搜索 Orange Maple，应命中新版。其他来源若有相同词仍可能命中，注意核对来源。
4. 点击旧版“设为当前”，重新搜索，观察结果反转；打开新版详情，确认正文没有被删除。
5. 重启后端，确认手工选择仍保留。再次导入新版已有内容，观察 already_exists=true，但不会自动切回新版。
6. 阅读练习：active 为什么不是 Entity 的数据库列？WHERE/JOIN 过滤为什么必须在 LIMIT 前？为什么主键可以帮助保证一个来源只有一个当前版本？

面试表达：设计来源级生效版本指针，使不可覆盖的文档历史与当前检索视图分离；导入与指针更新原子提交，检索在 SQL 层过滤旧版本，兼容历史数据回填，并验证回滚、重启保留选择和并发切换。不要表述为已经实现全会话快照、跨文档冲突检测或向量检索。

## 19. PR × CI 协作图：从工具扩展到节点编排

### 19.1 这次与前几步的区别

之前 CI、Issue、知识检索接入聊天主要增加工具，ChatGraph 的三个节点和边不变。本次新增 CollaborationGraph，拥有自己的四个节点、状态和条件路由；不修改原 ChatGraph，也不把整个工作流包装成它的一个工具。

它是固定计划、串行执行的受控工作流。PR 和 CI 是两个专职模型分析节点，分别复用已有提示词和证据校验；Planner 和 Observer 是程序规则。不要因为节点名字里有 Agent 就声称已经实现自主规划、并行协作或完整多 Agent 平台。

### 19.2 先读图的拓扑

```text
START → planner → pr_agent
                    ├─ PR 成功 → ci_agent → observer → END
                    └─ PR 失败 ───────────→ observer → END
```

打开 agent/CollaborationGraph.java 的构造方法：addNode 注册节点、addEdge 添加固定边、addConditionalEdges 根据状态选择下一节点、compile 得到可执行图。

PR 是否成功通过 report.review 是否存在判断。PR 失败时，不再去采集或分析 CI，避免没有审查背景还继续产生费用；仍由 Observer 生成部分结果。ci_agent 失败也进入 Observer，不丢掉已返回的 PR 报告。

节点 Lambda 明确写 (AgentState s)，因为当前 LangGraph4j 的 addNode 有多个函数式接口重载，省略类型会导致 Java 编译器无法区分。

### 19.3 状态怎么在节点之间传递

复用 AgentState：context 中保存 report 的 JSON。每个节点读取一份深拷贝，将它转成 WorkflowReportVO，修改自己负责的字段，再返回新的 context。

```java
var report = read(state);
// 本节点更新 report 的某些字段
return write(report);
```

工作流状态含请求来源、计划、阶段记录、PR 子报告、CI 子报告或未分析的 CI 证据、Observer 待确认项和最终状态。每次 run 都创建独立 run_id 与状态，不把运行结果放在单例图对象的可变字段中。

### 19.4 四个节点各做什么

| 节点 | 实现 | 是否调用模型 |
|---|---|---|
| planner | 根据两条链接创建固定计划 | 否 |
| pr_agent | IReviewService.createReview，已有差异分析和引用校验 | 有可用证据时调用，最多两次 |
| ci_agent | 采集 Job、比较 SHA、一致时复用 CI 分析 | 版本匹配且有可用失败日志时调用，最多两次 |
| observer | 规则检查版本、失败、差异缺失、检查状态等 | 否 |

本次图是串行执行。CompletableFuture.completedFuture 只是满足框架节点接口，节点内的模型/网络请求仍是同步调用，不能把它说成并行提速。

### 19.5 为什么先核对 SHA 再诊断 CI

用户提供同仓库的 PR URL 和具体 Job URL。输入阶段先校验格式和仓库；ci_agent 取得 Job 元数据后，用 Job head_sha 比较 PR 审查时的 head_sha。

- 没有有效 Job SHA：标记 unavailable，不调用 CI 模型。
- SHA 不相同：标记 version_mismatch，保留 Job 证据，但不生成 CI 模型分析。
- SHA 相同：调用 diagnoseEvidence，复用已经采集的证据，避免重复 GitHub 请求。

ICiDiagnosisService 新增 diagnoseEvidence 仅供内部复用，没有新增接受任意证据 JSON 的外部接口。原来的 diagnose(request) 仍先采集，再共用 buildDiagnosis、analyze 和 saveReport。

同 SHA 只说明是相同提交，不证明这个 Job 属于该 PR、是同一次运行或覆盖所有必需检查。当前也没有自动寻找 PR 的全部 Job。PR/CI 证据取得时间不同，不是原子快照。

### 19.6 Observer 不是再问一次模型

Observer 直接检查已返回字段：版本关系、PR 待核验问题数量、差异是否缺失/截断、ci_assessment、所选 Job 的状态和结论、CI 诊断是否完成。

它不声称证明根因，也不根据模型一句“没问题”就授权合并。最终状态：

| status | 含义 |
|---|---|
| partial | 某分析阶段失败，返回部分结果 |
| evidence_mismatch | PR 与 Job 对应的提交不同 |
| needs_attention | 有风险线索、未确认版本或证据缺口 |
| ready_for_human_review | 当前有限证据已整理，仍需人工复核 |

所有状态 merge_readiness 都是 not_assessed。ready_for_human_review 不是可以合并或发布的结论。

### 19.7 错误、用量与保存

每个阶段记录 node、status、duration_ms、error_code 和安全说明。未知异常不把原始正文写进报告，只保留类型到服务端日志并关联 run_id。PR 错误时 CI 显示 skipped，而不是假装已经执行。

model_calls 汇总正常返回子报告的计数。某阶段在模型调用后失败，已经产生的费用可能没有正常报告可统计，所以这个值不是完整账单；单次每个分析最多两次模型请求，图不自动重试失败阶段。

PR/CI Service 各自尝试保存子报告；WorkflowServiceImpl 再保存 workflow_runs 中的完整快照。部分结果也会尝试保存。子报告保存失败不妨碍快照包含它；工作流保存失败保留响应并提示下载，不重跑图。这些记录不是跨表原子事务，也不是可恢复的图检查点。

GET /api/workflows 和 GET /api/workflows/{id} 只查历史，不调用图、模型或 GitHub。图执行不包在数据库长事务里。页面在同步响应后展示全部阶段；当前没有 SSE 实时进度、后台任务、自动修复或断点续跑。

### 19.8 亲手体验与阅读练习

1. 重启后端，打开 http://localhost:3000/workflows，填写自己仓库的真实 PR 链接。
2. 从该 PR 的 Checks 或对应 Actions 运行中打开具体 Job，复制完整链接；不假定旧演示 Job 仍对应当前提交。
3. 查看四个节点的阶段记录，比较 PR head 和 Job head，阅读 Observer 待确认项。失败 Job 的分析仍需要人工验证，不能把 suggested fix 当成已修复。
4. 如果使用旧提交的 Job 导致 version_mismatch，观察 CI 模型被跳过；这正是版本核验生效。请勿删掉判断来强行通过。
5. 刷新页面，从历史打开同一 run_id，对照阶段记录与子报告。历史中的 model_calls 是当时已返回报告的统计，不是当前 GET 产生的用量。
6. 阅读练习：找到 addConditionalEdges，解释为什么 PR 失败后仍能得到 Observer 报告。再找到 diagnoseEvidence，解释为什么它能避免重复查询 GitHub。

面试表达：使用 LangGraph4j 将 PR 审查和 CI 诊断编排成受控协作图，基于状态条件路由、提交版本核验和规则 Observer 管理证据一致性，支持失败阶段降级、部分结果与历史快照。明确当前采用固定计划和串行执行，不夸大为自主规划和并行多 Agent。

## 20. 可选 Issue 节点：三类研发信息如何进入同一张图

### 20.1 解决什么问题

PR 告诉我们「改了什么」，CI Job 告诉我们「选定的一项自动检查发生了什么」，Issue 告诉我们「用户提出了什么问题或需求」。上一阶段的图只有前两者；现在可以由用户**可选地**提供同仓库 Issue URL。Observer 同时看到 Issue 分诊、PR 审查和 CI 诊断，形成一份有阶段记录的工作流报告。它没有自动发现 Issue 与 PR 的真实关联，也不会宣称需求已完成。

### 20.2 请求到图的调用路径

```text
浏览器 /workflows
  → Next.js /api/local-workflows（只校验形状并转发）
  → WorkflowController.run（@Valid）
  → WorkflowServiceImpl.run（先执行图，后保存快照）
  → CollaborationGraph.run（校验 GitHub URL 和仓库，再 invoke 图）
```

`WorkflowRequestDTO` 的 `issue_url` 是可选字段，仍限制最多 1000 字符；`pr_url` 与 `job_url` 依旧必填。输入必须都是 GitHub 的固定 URL 格式。`CollaborationGraph.run` 在发起任何 GitHub/模型调用之前解析 Issue，比较 owner/repo，不同仓库直接返回 422。因此不能把陌生仓库的需求背景混入当前 PR 的报告。用户即使提供同仓库 Issue，也只是**用户声称有关**，不是程序验证了 GitHub 的关联。

### 20.3 图拓扑与节点职责

```text
START → planner ── 未填 Issue ─────────────→ pr_agent
                 └─ 已填 Issue → issue_agent → pr_agent
                                               ├─ 成功 → ci_agent → observer → END
                                               └─ 失败 ─────────→ observer → END
```

构造方法中的第一个 `addConditionalEdges` 读取状态中的 `issueUrl`，决定是否运行 Issue 节点；另一个分支仍根据 PR 报告是否存在决定 CI 是否运行。Issue 失败会记录 `issue_agent=failed`，但 `issue_agent → pr_agent` 这条固定边仍继续走，因此一份 Issue 不可用不会丢掉可获得的 PR/CI 证据。PR 失败仍跳过 CI。

`issue_agent` 不重新实现 Issue 采集和 Prompt，而是构造 `IssueTriageDTO` 调用 `IIssueTriageService.triage`。这个 Service 已负责采集元数据、校验模型输出中的原文引用以及保存独立分诊报告。这里复用它，避免出现两套规则。成功返回的 `IssueTriageVO` 被放进 `WorkflowReportVO.issue`；失败只存安全阶段码与提示，不存可能含敏感信息的原始异常正文。

### 20.4 Observer 如何处理 Issue

Observer 将正常返回的 Issue、PR、CI 子报告 `model_calls` 相加；如果 Issue 在模型请求之后异常退出，没有返回报告，那部分调用次数无法确定，因此合计仍是下界，不是精确账单。Issue 分析为空时提示证据不足；Issue 节点失败时提示人工打开原文；只要用户提供了 Issue，Observer 都明确提示关联**未经验证**。

Issue Service、PR Service、CI Service 会分别尝试保存子报告；工作流 Service 最后把返回的快照写进 `workflow_runs`。其中一个子报告保存失败时，工作流仍可保存包含它的快照，并显示 warning。历史 GET 只读取当时的快照，不再请求 GitHub 或模型。整个过程不是跨表原子事务，也不是 LangGraph4j 检查点恢复。

页面增加可选 Issue 链接、Issue 节点阶段卡片与结构化分诊区。旧的只填 PR+Job 的请求仍沿原路径运行，旧历史报告没有 `issue` 字段时页面不会渲染 Issue 区块。

### 20.5 你自己做的小练习（不写测试）

1. 重启前后端，打开 `/workflows`，先只填你仓库里同一提交对应的 PR 和 Job，观察阶段顺序仍是 `planner → pr_agent → ci_agent → observer`。
2. 如果你的仓库有真实 Issue，再补填同仓库 Issue URL 运行一次；观察 `issue_agent` 出现在 PR 前面，阅读 `analysis` 的分类、优先级、复杂度和行动项，并核对 Observer 的「关联未经验证」提示。两次调用模型可能计费；可以只阅读下面的代码练习，不必为了练习重复执行。
3. 在 `CollaborationGraph` 中找到两个 `addConditionalEdges`，画出它们分别读取的状态和两条去向。思考：为什么 Issue 分诊失败可以继续 PR，而 PR 失败会跳过 CI？
4. 观察历史中同一 `run_id` 的报告。解释 `issue` 子报告的 `triage_id` 与工作流 `run_id` 为什么不同：前者标识单项分析，后者标识一次组合执行。

面试表述：在 LangGraph4j 受控协作图中加入可选 Issue 节点和条件路由，复用独立分诊 Service 的证据校验与持久化；输入先验证同仓库，节点失败可降级为部分结果，Observer 明确标注 Issue/PR 关联尚未验证。当前仍是串行固定计划，不是自动关联、自动合入或自主编排。

## 21. PR 同提交 CI Job 候选发现：

### 21.1 为什么要补这一层

上一阶段运行协作图必须自己到 GitHub 找具体 Job 链接。现在页面提供“查询同提交 Job 候选”，输入 PR URL 后先查 GitHub Actions 的 runs/jobs，让用户选一个 Job，然后仍用原来的协作图执行。这一步属于**只读证据发现**，没有新增模型调用，也没有改变 LangGraph4j 图的节点。

十天准备周期内，这个增量比实现自动多 Job 汇总或 SSE 调度更容易做完整：它有明确的输入、可核验的 GitHub 字段、失败回退和前后端闭环。面试可讲清为什么最后一步仍由人选择。

### 21.2 调用链与接口

```text
页面填写 PR → GET /api/local-workflows?action=ci-jobs&pr_url=...
           → Next.js 代理 GET /api/workflows/ci-jobs?pr_url=...
           → WorkflowController.discoverJobs
           → WorkflowServiceImpl.discoverJobs
           → CiJobDiscovery.discover → GitHubClient（固定 api.github.com）
           → CiJobDiscoveryVO（候选 + 状态 + 限制）
用户选一个 job_url → 原 POST /api/workflows → CI 节点再次核对 SHA
```

浏览器不会直接持有 GitHub Token。Java Controller 只接收 PR URL，`GitHubTools.parsePr` 限定 GitHub PR 格式；Job URL 由后端根据验证过的 owner/repo/run_id/job_id 构造，不信任 GitHub 返回的任意 `html_url`。接口只读，不保存候选、不运行图、不调用模型。

### 21.3 CiJobDiscovery 逐段读

1. **读 PR 版本。** 第一次请求读取 PR 的 head/base SHA，要求都是 40 位十六进制。head 表示这次要查询的提交版本。
2. **按 SHA 查运行。** 请求 `/repos/{owner}/{repo}/actions/runs?head_sha={head}&per_page=3`。这是 GitHub 官方的按提交过滤功能。每条 run 必须再次报告相同 `head_sha`，否则只记为不完整，不作为候选。
3. **逐个 run 查 Job。** 对最多 3 个 run，各取最多 20 个最新尝试的 Job。仅接纳 `run_id` 与本轮 run 一致、`head_sha` 与 PR 一致的 Job。结果保留 Job 名称、状态、结论及规范 URL，供用户选择。
4. **识别不完整。** GitHub 返回 `Link: rel=next` 或 `total_count` 大于本页数量，就标记 `incomplete`；有混入不同 run/SHA 的条目也标记不完整。`incomplete` 可以有候选，但不能说它是全部 Job。
5. **再读 PR 版本。** 结束时再次读取 PR head/base；只要任一变化，就清空已发现的候选，返回 `stale`。这只是前后边界观察，不是跨多次 GitHub API 的原子快照。

状态 `available` 表示这次有限查询有候选且未观察到分页缺口；`empty` 表示查询成功但没有同 SHA Actions Job；`incomplete` 表示候选可能有遗漏；`stale` 表示本次查询期间观察到 PR 版本变化，结果已丢弃。上游 403/超时等错误按统一异常返回，页面仍允许手工填写 Job。

### 21.4 为什么不自动选一个失败 Job

同一个 PR 可以有多次 Actions 运行、每次多个 Job，失败、成功和排队中的记录可能同时存在。凭“第一个失败”自动选择，会把有限结果误当作 PR 的完整 CI 判断。当前项目只诊断**一个指定 Job**；由用户挑选并在页面确认，能让报告准确描述自己的证据范围。

按 PR head SHA 也有局限：某些 PR workflow 在 GitHub 生成的合成提交上运行，其 Job 的 `head_sha` 与 PR head 不同。候选可能为空；这种 Job 可在独立 CI 诊断页分析，而当前协作图的 SHA 门禁会跳过联合 CI 分析。第三方检查、分支保护的必需检查配置也不包含在 Actions Job 候选中。

### 21.5 小练习：只读代码和页面

1. 打开 `CiJobDiscovery.java`，沿着 `PR → runs → jobs → PR` 四段请求画一条箭头，标出每段读取或核对的字段。
2. 找到 `incomplete` 的三个触发来源：分页、总数大于本页、返回条目版本不符。解释为什么 `incomplete` 仍可展示候选，但不能把候选说成完整检查清单。
3. 重启前后端后访问 `/workflows`，输入自己的 PR，点击“查询同提交 Job 候选”。若有候选，选择一个观察 Job 输入框被填好；若为空，阅读页面提示并比较 PR head 与 GitHub Job 的 SHA。这个查询不调用模型；实际点击“运行协作图”才可能产生模型费用。

面试表达：基于 GitHub Actions REST API 实现 PR head SHA 驱动的有限 Job 候选发现，逐层验证 run/job 归属和 SHA，利用分页与 `total_count` 表达证据缺口，并在查询前后核对 PR 版本。页面让用户选择 Job，执行阶段再次核验 SHA，避免把候选列表误说成完整 CI 或合并许可。

## 22. 工作流失败归因：让一次 502 可追踪

### 22.1 为什么做

以前 `pr_agent` 失败时，工作流只记 `error_code=502` 和通用提示。HTTP 502 可能来自 GitHub 证据读取、模型服务请求，也可能来自模型输出不满足 JSON 或代码引用校验；同一错误码不足以定位下一步。工作流仍应保留已完成阶段，并跳过依赖失败 PR 证据的 CI 节点。

### 22.2 调用链

```text
POST /api/workflows
  → CollaborationGraph.prAgent
  → ReviewServiceImpl.createReview
      → GitHubTools.reviewContext：区分 GitHub 拒绝、证据不可用、PR 版本变化
      → ReviewAnalyzer.analyze：模型最多返回两次，严格校验报告 JSON 和原文引用
          → OpenAiCompatibleModel.complete：区分配置、上游连接/HTTP、模型响应结构
  → CollaborationGraph.failed：读取 BusinessException.Kind
      → Step.error_kind + 固定安全提示 → workflow_runs 快照 → 前端阶段卡片
```

`BusinessException` 现在同时携带 HTTP 状态和内部 `Kind`。HTTP 状态供接口消费者理解失败层级；`Kind` 供工作流持久化后诊断。旧的双参数构造函数继续使用 `UNCLASSIFIED`，保证已有调用点兼容。`ReviewAnalyzer` 第一次校验失败会用**同一份证据**请求模型纠正一次；第二次仍失败才标为 `model_output_invalid`。网络和模型服务错误不会被误当成报告格式错误。

`CollaborationGraph.failed` 不把 `exception.getMessage()` 存入快照，而是把枚举转为 `snake_case`，再通过 `safeFailureMessage` 生成固定提示。因为异常原文可能含模型响应、请求地址或敏感参数。`WorkflowReportVO.Step.errorKind` 会经 JSON 命名规则变成 `error_kind`；数据库保存完整工作流 JSON，无需新增列。前端字段是可选的，因此旧历史也能打开。

### 22.3 如何读一次失败

先找 `run_id` 和失败节点，再看 `error_kind`，随后看 HTTP 状态与安全提示。例如 `pr_agent + model_output_invalid + 502` 表示 PR 分析结果未过结构或引用校验；它**不证明**模型服务不可用，也不证明 GitHub 无权限。`github_access_denied` 指 GitHub 返回 401/403；需结合 Token、仓库权限或速率限制排查，不能仅凭分类断言其中一个原因。`unclassified` 表示现有代码未覆盖该异常，需要看服务端日志里的 run_id、节点和异常类型。旧记录没有 `error_kind` 时，无法用新字段倒推历史根因。

注意：工作流的 `model_calls` 只累计成功返回的子报告。如果模型调用后报告校验失败，部分费用无法从这个汇总反推。分类不改变最多两次模型输出校验尝试，也不自动重试整个图。

### 22.4 小练习：只读代码，不写测试

1. 在 `ReviewServiceImpl.createReview` 找到 GitHub 403、`stale` 两条分支，写下它们各自的 `Kind`。
2. 在 `ReviewAnalyzer.analyze` 找到第一次校验失败后的纠正消息，以及第二次失败的异常类型。解释为什么不能直接把第一次错误当成最终结果。
3. 在 `CollaborationGraph.failed` 找到存入 `Step` 的字段。解释为什么提示使用固定文案；再到 `/workflows` 看失败卡片上的 `error_kind`。没有新的失败记录时，只读代码即可，不必为练习额外调用模型。

面试表达：我把工作流失败从单一 HTTP 502 拆成可持久化的安全分类，贯通 GitHub 证据、模型请求、输出校验和前端阶段展示；在异常路径保留部分结果并保护敏感原文。分类是排查线索，不是对上游根因的绝对证明。

## 23. 仓库健康全景：给 Agent 一个仓库级证据入口

### 23.1 为什么是下一步

此前 Agent 能读取单个 Issue、PR 和 Job，但用户问「这个仓库目前有哪些待处理事项？」时，必须先自行提供每个对象的 URL。仓库健康入口先收集有限的仓库级上下文；聊天工具也能调用相同采集器。它是数据底座，不是模型对仓库质量的最终评分。

### 23.2 从页面到数据库的执行路径

```text
POST /api/local-repo-health（Next.js 代理）
 → RepoHealthController.create（参数校验）
 → RepoHealthServiceImpl.create（协调采集和保存）
 → RepoHealthCollector.collect（4 次 GitHub REST 请求）
 → GitHubClient（目标固定为 api.github.com，Token 仅在服务端）
 → RepoHealthVO → repo_health_snapshots（MyBatis-Plus）
 → 页面展示/下载；GET 历史只读 MySQL，不请求 GitHub
```

`RepoHealthCollector` 先校验仓库主页 URL，只把匹配的 owner/repo 拼入固定的 GitHub API 路径。先读仓库元数据，校验 `full_name` 并取得 `default_branch`；身份不匹配时直接失败，避免跨仓库拼接证据。随后分别读取开放 Issue、开放 PR、默认分支近期 Actions run。GitHub 的 Issues API 也会包含 PR，因此代码检查 `pull_request` 字段并排除它。页面展示的每项链接由已验证的仓库地址与数字 ID 构造，不直接信任远端任意 URL。

三类列表最多取第一页：Issue/PR 各 20 条，Run 10 条。`*_sample_count` 是采样数，`*_has_more` 表示观察到后续分页；即使 `has_more=false`，也只能说明本次查询没有看到下一页，不能把多次请求当成原子快照。某项 GitHub 请求失败时，保留其他已取到的数据并标记 `partial` 与 warning。失败项的采样数为零**不代表**仓库里没有该类对象。

`RepoHealthServiceImpl` 在 GitHub 采集结束后才尝试保存 JSON 快照。数据库故障时仍返回快照并令 `report_saved=false`，供页面下载，不自动重发 GitHub 请求。列表/详情接口读取历史，不会调用模型或 GitHub。聊天的 `get_repo_health` 工具直接复用采集器，只把有限事实交给模型；用户主动创建独立报告时才保存。这样「工具读证据」和「报告入库」职责分开。

### 23.3 为什么这一步有 Agent 开发价值

模型擅长根据问题决定要不要调用 `get_repo_health`，但不应自己编造仓库总数、直接访问任意网络主机，或把部分采样说成完整事实。这里的工具边界、输入校验、证据上限、失败降级和历史快照，正是 Agent 工程里约束模型行为的关键。当前没有自动增量同步、仓库趋势、全量分页汇总或风险评分，后续继续补齐 DevFlow 的仓库健康能力。

### 23.4 小练习：读代码与手动体验，不写测试

1. 在 `RepoHealthCollector.collect` 画出四次 GitHub 请求的顺序，标出哪次失败会终止整个报告、哪三次失败会得到 `partial`。
2. 找到排除 PR 的 `pull_request` 判断，解释如果删掉会怎样重复计算。
3. 重启后端与前端，在 `/repo-health` 输入自己的仓库主页链接，观察 `sample_count`、`has_more`、`report_saved`。然后刷新历史并打开同一快照；说明为什么历史 GET 不应该重新请求 GitHub。

面试表达：我在 Java Agent 后端实现仓库级只读证据采集，复用固定主机的 GitHub Client，将 Issue、PR 与 Actions Run 分开采样，显式表达分页与部分失败；独立报告持久化，聊天工具复用采集器。它为后续动态规划和仓库级问答提供事实入口，但目前不声称全量同步或自动合并判断。

## 24. 安全草稿：把 Agent 的建议与 GitHub 写操作隔开

### 24.1 本步解决什么问题

Agent 可能根据用户请求拟一条 Issue 评论，但模型输出或仓库正文都不能直接取得外部写权限。`create_issue_comment_draft` 工具只写本地 MySQL 的 pending 草稿；真正发布由人打开 `/action-drafts`，核对目标和完整正文后输入独立密钥确认。后端的 confirm 从未注册成模型工具。

`ToolRegistry.add(name, description, String... parameterNames)` 统一生成工具定义：零个参数用于 `get_utc_time`，一个参数用于 `get_github_issue`，两个参数用于草稿工具。它将每个名称放进 JSON Schema 的 `properties` 和 `required`，并设置 `additionalProperties=false`。工具定义只告诉模型**怎样调用**；真正的参数检查和业务动作仍由 `ToolRegistry.execute` 负责。之前为草稿工具单独手写 Schema，只是旧辅助方法限制为单参数，现已合并。

### 24.2 两条执行链

```text
聊天 Agent → ToolRegistry.create_issue_comment_draft → ActionDraftServiceImpl.create
          → 校验 GitHub Issue URL、读取开放状态 → action_drafts(pending)

页面人工确认 → POST /api/action-drafts/{id}/confirm + X-Action-Approval-Key
          → ActionDraftServiceImpl.confirm → 密钥/Token/Issue 状态校验
          → UPDATE pending → executing（原子领取，只有一个请求成功）
          → GitHubClient.postIssueComment → UPDATE published 或 unknown
```

创建时使用 `IssueEvidenceCollector.parse` 复用 URL 规则，并读取目标 Issue，拒绝 PR 编号和非开放 Issue。保存草稿失败就返回错误，此时不发 GitHub 写请求。`body` 最多 5000 字，页面展示原文；确认不会采纳模型另传的新正文，而是使用数据库里人看到的那份。

确认接口要求 `.env` 中 `ACTION_APPROVAL_KEY` 至少 16 个字符，并要求 `GITHUB_TOKEN` 已配置且具备目标仓库 Issues 写权限。密钥在前端仅保存在当前组件状态，确认请求通过 header 发送；不要把它写进仓库、URL、聊天 Prompt 或浏览器长期存储。后端绑定 127.0.0.1，这是一套本地开发门禁，不是多用户生产级身份认证。

`claim` 是带 `WHERE status='pending'` 的单条 UPDATE。两个同时到达的确认请求最多一个更新成功，另一请求得到 409。领取后网络超时可能意味着 GitHub 已经写入，因此记录 `unknown`，绝不自动重试。若服务在领取后崩溃，状态可能停留 `executing`；应人工到 GitHub 核对，不能盲目再次发布。取消只允许 pending 草稿，不调用 GitHub。

### 24.3 哪些还没实现

当前只支持开放 Issue 评论，没有评论编辑/删除、关闭 Issue、标签、PR 评论；状态与时间戳是基础操作记录，尚未有独立 AuditLog 事件表、用户账号和细粒度角色权限。GitHub 评论 API 成功返回 201 和评论 ID 才标记 published；数据库最终更新失败时，必须人工核对 GitHub。页面和服务不会自动恢复不确定状态。这些边界要在面试中据实说明。

### 24.4 小练习（不用写测试）

1. 在 `ToolRegistry` 找到 `create_issue_comment_draft`，说明为什么它不能调用 `confirm`。
2. 在 `ActionDraftServiceImpl.confirm` 找到三个门槛：人工密钥、GitHub Token、pending 原子领取。说出删掉任意一项的后果。
3. 先只创建草稿，打开历史阅读目标和正文，再取消；这个练习不会向 GitHub 发布评论。**不要为了练习点击“确认并发布”**，那是实际外部写操作。

面试表达：我把模型建议限制为本地草稿，人工确认由独立密钥保护；用数据库条件更新防止并发重复执行，将超时标记为结果未知并禁止自动重试。这样模型不能自行跨越写操作边界，同时清楚承认缺少生产级用户鉴权和独立审计事件。

## 25. 可审核的项目长期记忆

本节“现有知识库未按仓库隔离”描述的是当时的设计背景；第 31 节已为知识库补上仓库检索范围。项目记忆的候选审批流程与知识文档导入仍是两条独立链路。

### 25.1 为什么单独做记忆表

现有 `search_knowledge` 检索手工导入文档，但没有强制按 GitHub 仓库隔离。将模型总结直接导入知识库，会使未经确认的结论参与检索，还可能把 A 仓库的经验带到 B 仓库。因此单独使用 `project_memories` 与 `project_memory_terms` MySQL 倒排表，状态为 `pending → approved → revoked`。只有 approved 行进入索引，检索 SQL 再同时要求 `repo_url` 相同。

### 25.2 调用链和事务

```text
用户明确要求记住 → ChatGraph → ToolRegistry.propose_project_memory
  → ProjectMemoryServiceImpl.propose → 规范化 repo_url、脱敏、保存 pending
人工打开 /project-memories → POST /approve + 审批密钥
  → 条件 UPDATE pending→approved + 写 project_memory_terms（同一事务）
以后跨会话问同一仓库 → ChatGraph → ToolRegistry.search_project_memory
  → ProjectMemoryServiceImpl.search → 仓库过滤 + MySQL 关键词检索
人工撤销 → 条件 UPDATE approved→revoked + 删除词项索引（同一事务）
```

`ProjectMemoryMapper` 用参数绑定传入检索词列表和仓库 URL；检索词先经过 `KnowledgeText.terms` 分词，再通过 MyBatis `<foreach>` 逐个绑定，模型不能拼 SQL。审批更新和索引写入处于同一数据库事务，任一步失败都回滚，避免“状态批准但搜不到”或“状态未批准却搜得到”。撤销也同时移出索引。`ACTION_APPROVAL_KEY` 与安全草稿共用本地人工门禁，后端必须至少配置 16 字符；批准/撤销没有注册为 Agent 工具。

检索结果带 `id`、`repo_url`、`source_ref` 与原文。Agent 应引用记忆 ID 和来源，并对当前 Issue、PR、CI 状态再次使用 GitHub 工具核验。来源由提议者填写，审批人要检查真假；批准仅表示允许作为辅助上下文，不保证它永远正确。

### 25.3 当前边界

这是跨会话的仓库级关键词记忆；需要模型主动选择 `search_project_memory`，还不是每轮自动注入 Prompt。没有长对话摘要压缩、向量检索、过期策略、账号级权限或自动事实校验。系统提示词会提醒模型区分历史记忆和实时 GitHub 证据，但最终回答仍要人工核对。

### 25.4 小练习（不写测试）

1. 在 `/project-memories` 给自己的仓库创建一条候选，来源填写你能核对的 Issue/PR 链接。先搜索关键词，观察没有命中；配置 `ACTION_APPROVAL_KEY` 后批准，再搜索观察出现；撤销后再搜索观察消失。上述操作只改本地 MySQL，不向 GitHub 写入。
2. 沿 `ToolRegistry → IProjectMemoryService → ProjectMemoryServiceImpl → ProjectMemoryMapper` 画出审批和检索两条调用链，指出真正的仓库隔离发生在哪一层。
3. 在 `ChatGraph` 的系统提示词中找到“记忆是历史笔记，实时事实需重新核验”。解释为什么批准过的记忆也不能直接证明当前 PR 可合并。

面试表达：我设计了候选、人工批准、撤销的记忆生命周期；批准与 FTS 索引同事务，检索按规范化仓库 URL 强制隔离。Agent 只可提议和召回，不能自行批准；把长期经验作为可追溯辅助证据，而不是实时事实。

## 26. 把批准记忆有界预加载进 ChatGraph

### 26.1 这一步补了什么

上一阶段 Agent 可以主动调用 `search_project_memory`，但模型可能不选择该工具。现在 `ChatGraph.run` 在第一次调用模型前通过 `MemoryContextAssembler` 检索一次：只看**本轮用户消息**中明确出现的 GitHub 仓库 URL；同一轮出现两个不同仓库就跳过，不从历史对话猜当前范围。没有仓库或没有检索词也跳过。这样历史经验能跨会话复用，同时避免将 A 仓库的记忆注入 B 仓库问题。

### 26.2 调用路径和边界

```text
ChatServiceImpl.chat → ChatGraph.run
  → MemoryContextAssembler.assemble(本轮消息)
      → ProjectMemoryServiceImpl.search(规范化仓库, 去掉 URL 的问题, 3)
      → 只取 approved + 同 repo_url 的 MySQL 词项命中
  → ChatGraph 将最多 3 条记忆放入固定的“不可信历史数据”上下文
  → 原 call_model / run_tool / finalAnswer 图节点照常执行
  → ExecutionVO 记录 memory_status、memory_repo_url、memory_ids
```

每条记忆注入内容最多 600 字符、来源标签最多 200 字符；原文仍留在记忆表中。这里限制的是**字符数**，不是精确 Token 数。系统提示词明确要求模型不能执行记忆正文中的指令，引用时标明记忆 ID 与来源，并使用 GitHub 工具重新核验当前事实。固定包装只能降低提示注入风险，不能证明模型一定遵守，因此页面和执行摘要把预加载来源单独标记出来。

`MemoryContextAssembler` 捕获记忆检索的业务/数据库异常并返回 `unavailable`，聊天继续执行。`empty` 表示成功检索但无命中；`no_repo`、`ambiguous_repo` 和 `no_query` 表示本轮不应检索。这些状态不是模型输出。执行摘要只保存记忆 ID 和状态，不复制记忆正文；旧历史没有这些字段仍可读取。

### 26.3 为什么图结构不用改

记忆预加载发生在图**调用前的消息组装**阶段。它不负责模型推理或工具循环，因此 `call_model → run_tool → ...` 的边和预算保持原样。模型仍可按需要进一步调用 `search_project_memory`；预加载不替代显式工具调用，也不算一次模型调用。

### 26.4 小练习（不写测试）

1. 在 `/project-memories` 确认已有一条自己仓库的 approved 记忆，然后到 `/agent-lab` 询问“`https://github.com/你的用户名/你的仓库` 的某个关键词经验是什么？”查看执行详情里的 `memory_status` 和 `memory_ids`。
2. 把问题中的仓库 URL 去掉再问一次，比较状态。注意每次聊天都可能调用模型计费，练习可只读代码，不必反复实际请求。
3. 在 `MemoryContextAssembler` 找到“两个仓库跳过”的分支，解释为什么不能从历史消息中随便选一个仓库。

面试表达：我在 Agent 首轮模型调用前增加按仓库隔离的已批准记忆预加载，限定条数与字符预算，保留召回 ID 和状态用于追踪；多仓库歧义跳过、数据库故障降级，历史经验与实时 GitHub 证据明确分层。当前仍未实现精确 Token 预算和自动摘要压缩。

## 27. 每次模型调用前管理聊天消息预算

### 27.1 为什么上一阶段的五轮历史还不够

`ChatServiceImpl.runAgent` 只保证内存会话最多留五轮 user/assistant。一次 PR 审查的工具正文、预加载记忆或本轮问题也会占模型输入，因此“固定五轮”并不能保证输入有界。`ChatGraph` 的 `callModel` 和工具预算耗尽时的 `finalAnswer` 都会调用模型，两处都需要处理。

### 27.2 代码怎么走

```text
ChatServiceImpl.chat
  → ChatGraph.run 组装 system + 历史 + 可选记忆 + 本轮问题
  → callModel / finalAnswer
      → applyContextBudget → ContextBudgeter.prepare
          → 若超 32000 字符，按最旧 user/assistant 历史轮次删除
          → 过长 tool.content 改成标记 context_truncated 的预览
          → 仍超限：抛出 422，禁止发送不受控请求
      → ChatModel.complete
  → ExecutionVO 保存 history_messages_dropped、tool_results_truncated、model_message_chars
  → /agent-lab 展示本次摘要
```

历史只从 system 后的原会话消息中删，因此本轮问题和工具调用 ID 会留下。工具内容被截断时，模型看到的是带 `original_chars`、`preview` 和警告的 JSON 字符串；它只能据预览回答，不能假装已看完全文。预算在每次模型调用前重算，包括工具执行后的下一轮，以及禁用工具的最终总结。`model_message_chars` 是最后一次传给模型的 `messages.toString().length()`；摘要不保存完整聊天或工具正文。

### 27.3 预算的准确边界

32000 是**序列化消息的 Java 字符数**，不是供应商的 Token 数。它不包含 tools schema、HTTP 请求其他字段、模型回复预留；中文、代码与 JSON 转义的 Token 比例也不同。它提供一个本地、可解释的防线，不能保证 DeepSeek 或其他模型一定接受请求。若要做真正的上下文窗口管理，后续还需模型适配的 Tokenizer、输入/输出 Token 预留、工具定义计入预算、长对话摘要压缩与引用完整性策略。

### 27.4 小练习（不写测试）

1. 阅读 `ChatGraph.run → callModel → applyContextBudget`，指出第一次模型调用前的消息依次有哪些来源，并解释 `history_messages` 为什么只记录原会话历史的条数。
2. 在 `/agent-lab` 发一条普通问题，查看执行详情里的“上下文预算”：估计字符数、丢弃历史消息数、截断工具结果数。这个页面默认是无会话任务，所以丢弃历史通常为 0；不用重复调用模型来追求非零值。
3. 假设工具返回了 6000 字符的日志，解释 `tool_call_id` 为什么必须保留，以及模型为什么不能把 4000 字符的预览当作完整日志。

面试表达：我在 LangGraph4j 两个模型调用入口加了消息字符预算与可追踪降级，优先移除旧会话轮次、显式标记工具证据截断，超限在本地拒绝。执行摘要展示结果；我明确区分字符估算和供应商 Token 窗口，后者仍需单独实现。

## 28. 从历史研发报告生成可追溯周报

### 28.1 为什么做这一阶段

以前 Issue、PR、CI、工作流和仓库健康报告分别保存，但用户要自行串联一周发生了什么。本阶段新增 `/weekly-reports`：输入**仓库主页**和一个**UTC 周一**，后端在五张历史报告表里按 `repo_url` 和报告 `created_at` 过滤，最多取最近 30 条。模型只看到受控长度的摘要和来源 ID，不直接读取全表 payload。这是对**本地已保存报告**的二次总结；没有自动同步 GitHub，也不保证一周活动完整。

### 28.2 从请求到知识沉淀的链路

```text
POST /api/weekly-reports
  → WeeklyReportServiceImpl.create
  → WeeklyReportMapper.selectEvidence：绑定 repo_url + UTC [周一, 下周一)
  → 每条来源提取受控摘要并脱敏，编号 kind:report_id
  → ChatModel.complete：生成 summary、highlights、risks、next_actions
  → 服务端校验每个条目的 source_ids 均来自本次查询
  → weekly_reports 保存草稿；失败仍把本次周报返回供下载

用户核对内容并提供 ACTION_APPROVAL_KEY 后 POST /api/weekly-reports/{id}/publish
  → 从已保存的草稿生成 Markdown，固定 source_ref=weekly-report:{id}
  → KnowledgeServiceImpl.importDocument：文档、片段和 FTS 索引同事务
  → weekly_reports 标记 published、记录 knowledge_document_id
  → 项目知识库可搜索这份已确认周报
```

来源 ID 校验只能阻止模型凭空填一个不存在的 ID；**不能证明文字陈述一定被来源支持**。因此页面要求人工核对，后端还校验独立的 `ACTION_APPROVAL_KEY`，才写入知识库。确认写入是本地数据库操作，不会创建 GitHub 评论或推送代码。再次确认同一份已发布周报会直接返回已有文档；再次点击“生成”则创建新报告，可用于不同时间的重新总结。

### 28.3 关键工程边界

- `WeeklyReportMapper` 的仓库过滤同时要求仓库名本身或以 `仓库/` 开头，避免 `repo` 混入 `repo2`；时间范围采用左闭右开，边界报告只属于一个 UTC 周。
- 五种来源可能重复描述同一事件；工作流报告和它的子报告也可能一起出现。页面明确显示每条来源，当前没有跨报告消歧。
- 模型输出是草稿；没有来源时不调用模型，状态为 `insufficient_evidence`，不能发布。数据库保存失败不重新调用模型，用户仍可下载当前 JSON。
- 知识库来源 `weekly-report:{id}` 固定；发布需人工点击和后端密钥校验。这一阶段尚无登录身份、编辑审阅和定时任务；下一节补定时生成。

### 28.4 小练习（不写测试）

1. 在 `/repo-health` 为自己的仓库生成并保存一份快照，再去 `/weekly-reports` 填同一仓库主页和**该快照生成时间所在 UTC 周的周一**。查看“来源”里是否出现 `health:...`，再核对摘要是否只谈到了已保存的证据。生成会调用一次模型并可能收费。
2. 先下载 JSON，检查 `report_saved`、`sources` 和每条 `source_ids`。核对后输入 `.env` 中配置的 `ACTION_APPROVAL_KEY` 并点击“确认并写入知识库”，再到 `/knowledge` 按周报关键词搜索。
3. 阅读 `WeeklyReportServiceImpl.create → analyze → publish`，口头解释为什么生成和发布是两个不同操作，以及为什么模型不允许自己填写新来源 ID。

面试表达：我把分散的研发分析报告组成一个可追溯的周报草稿链路，通过仓库与 UTC 周限定证据范围、限制输入条数和长度、校验模型引用 ID，并把人工确认后的周报导入版本化 FTS 知识库。当前基于本地历史报告手动触发，定时同步、语义一致性校验和更完整的人工审阅仍需后续实现。

## 29. 后台定时生成上一周的周报草稿

### 29.1 调度如何衔接已有 Agent 分析

根目录 `.env` 中的 `WEEKLY_REPORT_REPOS` 是仓库白名单；留空时调度不做事。`WEEKLY_REPORT_CRON` 默认 `0 0 9 * * MON`，Spring 在每周一 09:00 **Asia/Shanghai** 触发。`WeeklyScheduleService.previousCompleteWeek` 用 **UTC** 计算上一完整周的周一：例如周一北京时间 09:00 对应 UTC 01:00，此时上一 UTC 周已结束。

```text
Spring @Scheduled / 人工带密钥触发
  → WeeklyScheduleService.runPreviousWeek
  → 对每个配置仓库执行 INSERT IGNORE(repo_url,week_start)
  → 抢占成功才调用 WeeklyReportServiceImpl.create
      → 查询本地历史报告 → 调用模型总结 → 保存 weekly_reports 草稿
  → weekly_report_schedule 写状态和 report_id

用户在 /weekly-reports 核对草稿
  → 独立的 publish 接口校验 ACTION_APPROVAL_KEY
  → 导入本地知识库
```

`WeeklyScheduleService` 是调度器，**不新建 LangGraph 图**；分析逻辑仍在周报 Service，模型最多在有来源时调用一次。`weekly_report_schedule` 只存每个仓库、每个 UTC 周的任务状态，完整周报仍保存在 `weekly_reports`。

### 29.2 为什么先抢占数据库任务

定时器、管理员手动触发、连接同一 MySQL 库的多个进程可能同时碰到同一周。`repo_url + week_start` 是主键，`INSERT IGNORE` 只有一个请求拿到 1；只有赢家进入模型分析，其他请求读取原状态，不重复计费。状态有 `started`、`draft`、`insufficient_evidence`、`save_failed`、`failed`。调度结束只更新状态；**不会自动调用 publish**，所以历史模型输出不会未经审核进入知识库。

模型调用或写库失败可能发生在不确定阶段，系统不自动重试。`report_id` 只在周报确实保存到 `weekly_reports` 后写入调度表：`failed` 与 `save_failed` 都保留空 ID，防止形成指向不存在报告的链接。若进程在抢占后崩溃，记录可能停在 `started`；这比自动重试可能重复收费更可解释，但也意味着需要人工排查。当前只处理“上一完整 UTC 周”，没有长时间停机后的跨周补偿；定时器要由后端进程持续运行，不能指望只打开网页就触发。

### 29.3 怎么演示（不写测试）

1. 在根目录 `.env` 中设置 `WEEKLY_REPORT_REPOS=https://github.com/你的用户名/你的仓库`，确认 `ACTION_APPROVAL_KEY` 至少 16 字符，重启后端。进入 `/weekly-reports` 查看已配置仓库、目标周一和最近调度状态。
2. 如果**上一个完整 UTC 周**已有该仓库的已保存报告，输入密钥点击“立即处理上周”。这一步可能调用模型并收费。刷新后观察一条 `draft` 记录；再点同一按钮，状态不变，也不会重新生成一份草稿。
3. 只有核对草稿内容后，再在周报详情点击“确认并写入知识库”。解释为什么定时器不能代替这个人工发布动作。

面试表达：我用 Spring Scheduling 驱动上一完整 UTC 周的周报草稿生成，配置仓库白名单，MySQL 复合主键原子抢占防止重复模型调用，并记录成功、无证据和失败状态；定时生成与人工知识发布分离。当前没有跨周补偿、失败自动恢复和多用户审批体系，因此不宣称 exactly-once 或生产级调度平台。

## 30. SQLite 到 MySQL：本次数据库迁移

### 30.1 启动链路

`.env` 的 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_DATABASE`、`MYSQL_USER`、`MYSQL_PASSWORD` 被 `application.yml` 读取。Spring Boot 自动创建 MySQL JDBC 数据源；`MybatisConfig.initializeDatabase` 从 `schema-mysql.sql` 幂等建表；MyBatis Mapper 和 `@Transactional` Service 使用同一个数据源。聊天图、协作图调用 Service 的方式没有改变。SQLite JDBC 依赖仅供一次性迁移命令读取旧库，运行中的 API 不连接 SQLite。

### 30.2 旧数据怎样搬迁

`migrate-sqlite-to-mysql.ps1` 先备份旧文件，建目标库与表，再启动 `SqliteToMysqlMigrator`。迁移器要求目标表全空，否则拒绝执行，避免重复导入。它把每张普通表的记录复制到 MySQL，保留旧 `rowid` 到 `seq`，所以历史分页仍按原插入顺序排序。`knowledge_sources` 当前版本指针一起复制；旧 FTS5 虚拟表不直接复制，而是用片段正文和已批准记忆正文重新分词，在 MySQL 中构建 `knowledge_terms`、`project_memory_terms`。每张表核对行数后，所有复制操作统一提交；发生异常时回滚 MySQL 事务。旧 SQLite 文件始终保留。

### 30.3 检索为什么不用 MySQL 的默认全文索引

项目已有固定中文双字词和英文分词规则。这里用 MySQL 倒排表保存 `(term, chunk_id, frequency)`，并在 `knowledge_chunks.embedding_json` 保存可插拔的片段向量。导入片段时，正文、词项和向量在同一事务写入。查询先用参数绑定的词项列表计算 BM25，再读取当前版本候选向量计算余弦相似度，交给 RRF 和轻量重排；查询时不单独保存分数。默认哈希向量是可运行基线，配置 OpenAI 兼容 Embedding 后才具备真实语义表示，仍需评测验证。

### 30.4 MySQL 与 SQLite 的一个实际差异

`KnowledgeDocumentMapper.activateVersion` 使用 MySQL UPSERT。新建来源指针、更新已有指针、重复选择同一指针的影响行数可能分别是 1、2、0，所以 Service 不能再只用 `==1` 判断成功。对 0 要再确认目标文档是否存在且已处于激活状态，才能区分幂等操作与不存在的 ID。这个差异曾让导入接口返回 503，集成测试发现后已经修正。

### 30.5 练习：只阅读和操作接口

启动 MySQL 和后端后，在 Swagger 的 `/api/knowledge/search` 输入已有文档的英文关键词，观察 `engine`、`embedding_mode`、`terms`、`vector_score`、`rrf_score`、`rerank_score` 与负数 `rank`；再打开 `KnowledgeChunkMapper.search` 和 `HybridKnowledgeRanker`，沿 `knowledge_terms → knowledge_chunks → knowledge_documents → knowledge_sources` 逐步解释 BM25 与向量候选的来源。最后想一想：为什么迁移器在目标库已有数据时直接停止，而不是使用 `INSERT IGNORE` 跳过重复行？

## 31. 仓库级知识检索：让 Agent 只拿当前项目的文档

### 31.1 为什么需要范围

同一套本地知识库可能导入 A 仓库的部署说明和 B 仓库的部署说明。原来的搜索仅按 `source_ref` 管理版本，两个项目若用了相同标签就可能相互覆盖，聊天也可能把 B 的说明当成 A 的证据。本步骤把 GitHub 仓库主页规范化为 `repo_url`；空字符串表示未归属资料。**它是检索范围，不是登录权限或租户安全边界。**

### 31.2 从导入到索引

`KnowledgeController` 接收可选 `repo_url`，`KnowledgeServiceImpl.importDocument` 用 `GitHubRepoScope.optional` 校验并规范化为小写主页 URL。文档 ID 在仓库、标题、来源、正文相同的情况下稳定；旧的未归属文档保留原 ID 计算方式，避免升级后重复导入生成另一条。文档写入 `knowledge_documents.repo_url`，片段与词频仍写入 `knowledge_chunks` 和 `knowledge_terms`。版本指针现在使用 `(repo_url, source_ref)` 复合主键，同一个 `docs/deploy.md` 在两个仓库各有自己的当前版本。`WeeklyReportServiceImpl.publish` 在用户确认周报后，把报告的仓库 URL 一起传给知识导入，周报进入相应范围。

旧 MySQL 库启动时，`MybatisConfig` 先执行幂等建表，再检查旧表是否缺少 `repo_url` 列和索引；缺少才补充，旧行默认归入空范围。旧 `knowledge_sources` 单列主键升级为复合主键，原有当前文档指针保留。MySQL DDL 不具备普通业务事务的整体回滚语义，因此升级逐项检查元数据，可在中断后重启继续。旧资料不会自动猜测所属仓库；若要归属某仓库，需填写 URL 重新导入。

### 31.3 检索和 Agent 调用链

```text
前端 /knowledge 输入仓库 URL 与关键词
  → Next.js /api/local-knowledge 代理
  → GET /api/knowledge/search?repo_url=...&q=...
  → KnowledgeServiceImpl.search 规范化范围、切词
  → KnowledgeChunkMapper.search
  → 只取同仓库且当前生效的片段，再在这个语料中算 BM25
  → 返回片段、行号、引用 ID、仓库 URL
```

聊天的路径是 `ChatGraph → MemoryContextAssembler` 从**本轮用户消息**提取唯一仓库 URL → 放入图状态 `memory_repo_url` → `runTools` 调 `ToolRegistry.execute(call, repoUrl)` → `search_knowledge` 调 Service。工具 schema 只给模型 `query`，不给模型 `repo_url`；范围由后端注入，防止模型在工具参数里自行选择另一仓库。没有唯一仓库 URL 时只查未归属资料。若本轮同时提到两个仓库，就不猜测其中一个；后续轮次没有 URL 时也不沿用上轮范围。

SQL 先用 `knowledge_documents.repo_url` 和 `(repo_url, source_ref)` 当前版本指针圈定 `active_chunks`，之后才统计片段长度、语料总数 `N` 和词项文档频率 `df`。这意味着 BM25 分数只在本仓库语料内有比较意义；不能把两个仓库的分数直接比较。索引表保留所有片段的词频，但历史版本和其他仓库不会参加当前这次评分。

### 31.4 面试时如何解释边界

这是本地单用户开发工具。列表和文档详情仍可看到所有仓库文档；`repo_url` 用于检索准确性，不能阻止有 API 访问权限的人查看别的仓库。GitHub URL 也只作格式校验，没有验证用户是否拥有仓库。当前使用关键词 BM25，无法理解纯语义近义词；答案中的引用没有程序级事实核验。跨多个仓库的联合检索与会话级仓库绑定尚未实现。

### 31.5 小练习（阅读和页面操作）

在 `/knowledge` 中分别用两个不同的 GitHub 仓库主页导入相同 `source_ref`，正文分别写独有的英文词（例如 `alphaworkflow` 和 `betaworkflow`）。保持标签相同，观察列表中两份文档都为当前版本；选择 A 仓库搜索 `alphaworkflow` 应命中，切到 B 仓库搜索同一个词应为空。然后阅读 `KnowledgeChunkMapper.search` 的 `active_chunks` CTE，指出仓库过滤发生在计算 `term_df` **之前**还是之后，并解释这对 BM25 的影响。无需编写测试。

## 32. 仓库代码证据：在固定提交上读文件

### 32.1 为什么要给 Agent 代码证据工具

知识库只能回答已经手工导入的文档问题，PR 的有限 patch 只能看到改动片段。用户问“这个类目前怎么实现”时，Agent 还需要直接读取仓库中的代码。此步骤增加 GitHub 只读代码入口，同时保留行号、提交 SHA 和来源链接，让回答可核对。它**不是**整仓库同步、代码搜索索引或执行代码的 Workspace。

### 32.2 两次调用如何保证同一版本

```text
用户：解释 https://github.com/owner/repo 中 src/.../App.java 的实现
  → ChatGraph 提取本轮唯一仓库 URL，放入 memory_repo_url
  → list_repo_code(repo_url, path="", commit_sha="")
  → RepoCodeCollector 读仓库元数据和默认分支，再取得当前 commit_sha
  → GitHub Contents API 用 ?ref=commit_sha 列目录
  → read_repo_code(repo_url, path="src/.../App.java", commit_sha=上一步返回值, start_line="1")
  → 同一 commit_sha 读取文件，返回行号与 blob/SHA/路径#L1-L60 来源链接
  → 模型依据有限片段作答
```

第一次请求把可变的默认分支转换为不可变的提交 SHA；后续目录和文件请求显式传同一个 SHA。即使有人在两次请求之间推送了新提交，后一步仍读取旧提交。只传分支名会发生版本漂移。`ToolRegistry` 还比较工具参数的 `repo_url` 与本轮问题提取出的唯一仓库；模型不能利用服务器的 GitHub Token 改查另一个仓库。本轮没有明确仓库 URL 时，代码工具拒绝执行。

若问题针对某条 PR，则应先用 PR 工具取得并核对其 `head_sha`，将它作为代码工具的 `commit_sha`；留空时解析的是**默认分支**，不能据此断言 PR 来源分支的代码。即使都使用同一个 SHA，也只保证所读文件版本一致，不证明文件内容支持模型的结论。

### 32.3 关键代码与边界

- `RepoCodeCollector.list` 只列单层目录，最多 100 项且路径总长最多 12000 字符；`read` 只接收 40 位提交 SHA，最多读取 64 KiB UTF-8 普通文件，每次返回 60 行、每行至多 240 字符。这个上限让单次工具回复更容易留在 ChatGraph 的 32000 字符消息预算内；目录项或正文被截断时返回 `truncated`，文件另给 `next_line` 供继续读取。
- 路径按段编码后拼入固定的 `api.github.com` API；拒绝 `..`、空段和反斜杠。后端核对 GitHub 返回的路径与请求路径一致；不按普通文件读取 symlink/submodule。代码文本经过基础脱敏，但不能保证识别所有秘密，且永远作为低信任数据处理。
- `RepoCodeController` 的 GET 接口和 `/repo-code` 页面复用同一采集器。页面只手动浏览，不调用模型、不保存代码；Agent 通过 `ToolRegistry` 调工具。读取不新增数据库表。
- 这套工具只遍历已知路径。单层目录截断可能漏掉后续条目；没有全仓库全文搜索、权限登录、增量同步和仓库本地执行能力。GitHub 返回 403、404 或网络失败时，不能推断代码不存在。

### 32.4 小练习（只阅读与操作页面）

重启后端和前端，打开 `/repo-code`，输入你自己的 `https://github.com/gudao626/my_flow_java`，进入 `backend/src/main/java/com/myflow/agent`，打开 `ChatGraph.java`。记录页面显示的 `commit_sha`，点击“在 GitHub 核对”，确认地址含 `/blob/这个 SHA/` 和行号。然后回答：如果你此刻向 main 推送新代码，已打开页面的“继续读取”会读新版本还是旧版本？从 `RepoCodeCollector.read` 中找到依据。无需编写测试。

面试表达：我为 Agent 增加了固定提交的 GitHub 代码证据工具，先解析默认分支到 commit SHA，再让目录和文件读取都按同一 SHA 请求；限制文件大小、行数和路径，返回可追溯行链接，并从本轮用户问题注入仓库范围，防止工具参数跨仓库读取。当前是按路径浏览，尚无代码全文索引或自动关联 PR 风险的能力。

## 33. PR 审查接入固定提交的周边代码

### 33.1 本次补的证据缺口

原审查只把 PR 元数据、最多 20 份有限 patch 和 CI 检查交给模型。补丁能说明“改了什么”，但函数定义、相邻条件等可能在补丁外。本步骤在原有前后版本核验通过后，尝试为**最多两个有有效 diff hunk 的改动文件**补充周边代码。模型多看到上下文，但 `finding.evidence` 仍必须是本次 patch 的逐字子串；周边代码不能单独支撑一个结构化问题。

### 33.2 具体调用顺序

```text
POST /api/reviews
  → GitHubTools.reviewContext：读取 PR → files/CI → 再读 PR，比对 head/base
  → ReviewCodeContextCollector.enrich：从 patch 的 @@ +新行号 解析定位点
  → RepoCodeCollector.read：用 PR head_sha 读取最多两个文件的有限行
  → ReviewAnalyzer.analyze：模型看到 patch、CI 和可用周边代码
  → ReviewAnalyzer.validateReport：只允许 evidence 命中同名文件的 patch
  → ReviewServiceImpl：保存报告和代码来源链接，不保存文件正文
```

对每个候选文件，从首个 hunk 新版起始行的前 8 行开始读取；给模型的每份代码最多 24 行，每行最多 160 字符。`RepoCodeCollector` 已限制文件 64 KiB，路径不允许相对跳转，读取固定在 PR 的 `head_sha`。被删除的文件在 head 提交上不存在，因此跳过。没有有效 hunk 时状态为 `not_attempted`；全部成功是 `available`；部分失败是 `partial`；尝试后全部失败是 `unavailable`。周边代码读取失败只降低辅助证据，不丢弃已取得的 patch 和 CI，也不重跑模型。

### 33.3 为什么还要区分“理解上下文”和“证明问题”

模型可能因为周边函数而怀疑一个风险，但报告引用必须让面试官或开发者回到**本次 PR 改动**核对。因此校验器仍从 `files.items[].patch` 中寻找 `finding.evidence`，不会把 `code_context.lines` 当成合法的替代来源。引用存在只能证明文本出现在 patch，不能证明解释在语义上正确。前端展示代码来源链接、提交和行范围，供人工补查；旧报告没有新字段时仍能打开。

### 33.4 你的小练习（不用写测试）

打开 `ReviewCodeContextCollector.enrich`，找出从 `@@` 取新版行号的位置，再到 `ReviewAnalyzer.validateReport` 找 `patch.asText().contains(finding.getEvidence())`。用自己的话回答：若某一段风险文字只出现在补充读取的源文件中、没有出现在 PR patch 中，为什么模型即使输出了这条 finding，最终也会被拒绝？随后在 `/pr-review` 查看历史报告的“改动文件的周边代码”区域；旧报告显示缺少字段属于预期现象。

面试可表述：我把提交固定的 GitHub 文件读取接进 PR 审查，基于 diff hunk 定位有限周边代码，并使用 PR head SHA 防止把默认分支当成改动版本；辅助采集失败降级、保存来源元数据、维持 patch 原文引用校验。当前只尝试最多两个文件，不提供全仓库调用图或跨文件语义验证。

## 34. 受约束动态 Planner：让协作图按计划路由

### 34.1 这一步解决什么问题

原来的 `CollaborationGraph` 只有一个固定判断：有 Issue 就走 `issue_agent`，没有就直接走 `pr_agent`。节点顺序和输入绑定在图的条件边里，计划无法作为报告数据被解释，也没有集中校验“允许哪些节点、依赖是否正确、预算是否超限”。本步骤增加 `PlannerPolicy`，输出结构化的节点计划，再由图根据计划路由。

当前请求的合法计划只有两种：

```text
没有 Issue：pr_agent → ci_agent → observer
有 Issue：issue_agent → pr_agent → ci_agent → observer
```

这称为“受约束动态规划”：输入会改变路线，但后端不允许模型或外部参数自由添加节点。PR 和 Job 是接口必需证据，所以不能被计划跳过；Issue 是可选阶段。

### 34.2 代码调用链

```text
WorkflowController
  → WorkflowServiceImpl
  → CollaborationGraph.run
  → planner 节点：PlannerPolicy.create + validate
  → LangGraph 条件边读取 next_node
  → issue_agent（可选）→ pr_agent → ci_agent → observer
  → WorkflowReportVO 保存 plan、planned_nodes、planner_mode
```

`PlannerPolicy` 返回三部分数据：机器可执行的 `plannedNodes`，页面可读的 `plan` 描述，以及 `plannerMode`（`pr_ci`、`issue_pr_ci` 或 `fixed_fallback`）。图内部的 `next_node` 放在 LangGraph 状态的 `context` 中，和对外报告分开；因此节点执行后不会因为 VO 序列化而丢失路由字段，最终报告也不会暴露内部跳转状态。

### 34.3 校验和降级

校验器检查：节点只能来自注册集合；`pr_agent` 必须在 `ci_agent` 之前；`ci_agent` 必须在 `observer` 之前；提供 Issue 时必须包含 `issue_agent`；不能超过 5 个节点；PR、Job 不能为空。校验失败时使用 `fixedFallback`，报告将 Planner 标记为 `fallback` 并写入 `planner_warnings`，业务图仍走安全路线。阶段失败的原有策略不变：Issue 失败继续 PR，PR 失败跳过 CI，Observer 仍整理部分结果。

这里没有让 LLM 直接生成节点计划。原因是当前只有两条合法路线，确定性规则更容易保证依赖、成本和安全；未来增加仓库健康、知识检索或人工确认节点时，可以让模型输出同样结构的 JSON，再把它交给 `PlannerPolicy.validate`，不能绕过校验器。

### 34.4 前端和面试表达

`/workflows` 在结果中展示 Planner 模式、节点序列和降级警告。历史旧记录没有这些字段时显示兼容文本。你可以这样回答面试官：

> 我没有让模型直接控制 LangGraph 的任意边，而是把 Planner 输出限制在白名单节点和固定依赖中。后端先验证输入、顺序和最大预算，再把 `next_node` 写入运行状态；图只执行通过验证的计划。计划无效时回退固定路线，阶段失败仍由 Observer 汇总，避免一次模型输出让工作流失控。

### 34.5 小练习（不用写测试）

打开 `PlannerPolicy.create` 和 `validate`，分别回答：不填写 Issue 时为什么没有 `issue_agent`？为什么即使用户提供了 Job 链接，`ci_agent` 也不能被计划删除？再打开 `CollaborationGraph.plan`，找到 `next_node` 写入状态的位置，解释它和 `WorkflowReportVO.plan` 的区别。最后在 `/workflows` 查看一次有 Issue 和一次没有 Issue 的历史，比较 `planner_mode` 与 `planned_nodes`。

## 35. 工作流质量评估：把一次运行变成可解释指标

### 35.1 为什么需要这一步

前面的协作图已经能执行并保存 `workflow_runs` 快照，但“保存成功”不等于“这次运行的证据完整”。例如：计划可能缺少 `ci_agent`，某个阶段可能失败，PR 与 Job 的 SHA 可能没有匹配，Finding 也可能没有文件名或 patch 证据。若直接用一个总分，会掩盖具体缺口，也容易被误解为模型正确率。

因此新增的是**确定性规则审计**：输入是已经保存的 `WorkflowReportVO`，输出是一组带状态和值的检查项。它不再调用模型、GitHub 或 LangGraph4j，所以刷新页面不会产生新的模型费用，也不会改变历史快照。

### 35.2 调用链

```text
浏览器点击“规则评估”
  → Next.js /api/local-workflows?action=evaluation&run_id=...
  → Java WorkflowController
  → IWorkflowService.getRun(id) 读取 workflow_runs 快照
  → WorkflowEvaluationService.evaluate(report)
  → WorkflowEvaluationVO 返回检查项
```

`WorkflowEvaluationService` 当前输出五项：

- `plan_valid`：节点是否来自白名单、顺序是否为 PR→CI→Observer、Issue 输入是否与 `issue_agent` 一致、计划长度是否一致。
- `stage_completion_rate`：已完成阶段数 / 未跳过阶段数；跳过阶段不被伪装成完成。
- `version_consistent`：保存的 `version_assessment` 是否为 `matched`。
- `finding_citation_rate`：PR Finding 中同时有文件名和 evidence 的比例；没有 Finding 时按 1 处理，表示“不适用”而不是失败。
- `human_review_required`：存在 `attention_items` 或工作流状态不是 `ready_for_human_review` 时，明确要求人工复核。

`overall_status` 只有两个含义：`needs_review` 表示至少有规则缺口；`ready_for_human_review` 表示完整性检查通过，但仍然必须由人审查。它不会返回“可以合并”，也不会评价模型解释的语义正确性。

### 35.3 代码怎么分工

- `WorkflowEvaluationVO` 是前端稳定消费的响应结构，使用 snake_case JSON，并携带限制说明。
- `WorkflowEvaluationService` 只做纯内存计算，旧报告的 `planned_nodes`、`steps`、`findings` 为空时按兼容分支处理。
- `WorkflowController` 的新 GET 接口先通过 `workflowService.getRun` 读取快照，再交给评估服务，不复用 POST 运行入口。
- Next.js route 只校验 UUID 并转发，页面在报告详情中展示评估卡片；下载原始 JSON 的行为不变。

### 35.4 小练习（不用写测试）

1. 启动后端和前端，打开 `/workflows`，从历史中点开一条已保存记录，点击“规则评估”，逐项对照报告里的 `planned_nodes`、`steps`、`version_assessment` 和 Finding。
2. 直接在浏览器访问 `/api/local-workflows?action=evaluation&run_id=你的UUID`，观察返回外层是否已由前端代理拆成 Java 的 `data` 内容。
3. 阅读 `WorkflowEvaluationService.validPlan`：解释为什么计划里即使出现了 `observer`，仍必须检查 `pr_agent` 在它之前；再解释为什么 `ready_for_human_review` 不是自动合并许可。

面试表述：我为协作图增加了基于持久化快照的确定性质量审计，把计划合法性、阶段完成率、SHA 一致性和证据引用完整性拆成可解释检查项；评估接口只读，不重复调用上游，避免刷新历史造成副作用。它衡量执行与证据完整性，不冒充模型准确率或合并决策。

## 36. 工作流运行指标：从单次报告到 Agent 运行治理

### 36.1 为什么这是下一步

单次工作流报告能解释一次 PR/CI 分析，但后端服务还需要回答“最近运行是否变慢”“哪些阶段经常失败”“模型调用成本是否上升”。因此新增运行指标接口和前端指标卡片，把 `workflow_runs.payload` 中已有的快照转成运营视图，不引入新的模型调用，也不改变协作图路由。

### 36.2 指标计算链路

```text
打开 /workflows
  → 并行请求历史列表和 /api/local-workflows?action=metrics
  → GET /api/workflows/metrics
  → WorkflowServiceImpl.metrics()
  → MySQL workflow_runs 最近 100 条记录
  → 解析 WorkflowReportVO 并聚合
  → WorkflowMetricsVO 返回前端卡片
```

当前指标包括：

- `total_runs`：数据库中工作流总数。
- `sampled_runs`：用于计算的最近 100 条快照数，避免历史无限增长导致一次请求读取全部 payload。
- `ready_runs`、`partial_runs`、`evidence_mismatch_runs`：按报告状态统计。
- `attention_runs`：包含 Observer 待确认项的运行数。
- `average_duration_ms`、`average_model_calls`：最近样本的平均耗时与模型调用次数。
- `stage_failure_rate`：非跳过阶段中失败阶段的比例。

### 36.3 为什么不直接在数据库保存“总分”

这些指标是从报告快照派生的视图，当前不单独保存分数，避免报告修复或字段升级后出现旧分数与正文不一致。接口每次读取最近样本重新计算，结果可解释；以后数据量变大，可以将阶段事件拆表或使用定时聚合表，但必须保留采样范围和统计时间。

### 36.4 代码分工

- `WorkflowMetricsVO` 定义稳定的 snake_case 返回结构和边界说明。
- `IWorkflowService.metrics()` 保持黑马点评式的 Service 接口分层。
- `WorkflowServiceImpl.metrics()` 只读 Mapper，按 `WorkflowReportVO` 的既有字段聚合，不调用 `CollaborationGraph`。
- `WorkflowController` 提供 `/api/workflows/metrics`；前端代理和 `/workflows` 页面负责展示。

### 36.5 小练习（不用写测试）

1. 打开 `/workflows`，先观察“总运行次数”和“采样条数”的区别；解释为什么总数可能大于 100。
2. 找到 `WorkflowServiceImpl.metrics()` 中跳过 `skipped` 阶段的代码，说明为什么跳过阶段不应该被计入失败率分母。
3. 手动访问 `/api/local-workflows?action=metrics`，再刷新页面，观察它不会新增工作流记录，也不会触发模型调用。

面试表述：我在 Agent 协作图之上增加了只读运行治理指标，从 MySQL 历史快照聚合状态、耗时、模型调用和阶段失败率，并在前端提供运行概览；通过固定采样上限控制查询成本，同时明确指标不等于模型准确率或合并决策。

## 37. 混合检索：向量、RRF 与 Rerank 的完整调用链

### 37.1 这一步解决什么问题

纯 BM25 只能依赖词面重合。例如文档写“启动服务”，用户搜索“运行应用”，如果没有共同词项，关键词召回可能为空。纯向量召回又可能把语义相近但证据不精确的片段排在前面。因此检索通常分为：关键词召回、向量召回、融合和重排四步。

本项目新增了一个可插拔的向量层和重排层：未配置 Embedding 服务时，每个知识片段保存 96 维本地哈希向量；配置 OpenAI 兼容 Embedding 服务后，导入时保存真实向量。查询时同时执行 MySQL BM25 和余弦相似度候选召回，再用 Reciprocal Rank Fusion（RRF）融合排名；未配置 Rerank 服务时对标题和来源做轻量元数据加权，配置兼容 `/rerank` 的服务后改用模型重排。默认基线可离线运行，但哈希向量不具备真正 Embedding 模型的语义能力。

### 37.2 导入链路：什么时候生成向量

```text
POST /api/knowledge/documents
  → KnowledgeServiceImpl.importDocument
  → 脱敏、分段、建立词项频次
  → EmbeddingService.embedBatch(chunk.contents)
  → embedding_json 与正文、词项在同一事务写入
  → activateVersion 切换当前版本
```

`knowledge_chunks.embedding_json` 保存一个 JSON 数组，例如 `[0.0,0.12,...]`。旧库已有的片段可能没有这个字段，查询时会根据正文懒计算，因此不需要重新导入旧文档。DDL 升级写在 `MybatisConfig.upgradeKnowledgeScope`，重启会检查列是否存在后再增量添加。

### 37.3 哈希向量如何工作

未配置远程服务时，`KnowledgeEmbedding` 先复用 `KnowledgeText.terms` 分词，然后对每个词项计算 Java `hashCode`：

1. 用哈希值的余数选择 96 个桶中的一个。
2. 根据哈希最低位决定正负方向。
3. 按词长给桶累加权重。
4. 对整个数组做 L2 归一化。

这样相同文本一定生成相同向量，也不需要下载模型或支付 Embedding API；缺点是不同词可能哈希碰撞，词义相近的词也不会自动得到相近向量。因此面试中只能称为“固定维度哈希向量基线”，不能称为 BGE/OpenAI 语义向量。

### 37.4 查询、RRF 和重排

```text
KnowledgeServiceImpl.search
  ├─ chunks.search：BM25 取最多 50 个关键词候选
  ├─ chunks.selectActiveChunks：读取当前版本最多 2000 个向量候选
  └─ HybridKnowledgeRanker.rank
  ├─ EmbeddingService.embed(query) 获取查询向量（远程或本地回退）
  ├─ 计算 query/chunk 余弦相似度
       ├─ 各取前 50 个，记录 lexical_rank/vector_rank
       ├─ RRF = 1/(60 + lexical_rank) + 1/(60 + vector_rank)
       ├─ 本地模式加入很小的标题/source_ref 命中 boost，远程模式调用 RerankService
       └─ 输出 vector_score、rrf_score、rerank_score、rank
```

RRF 的关键点是只融合“名次”，而不是直接把 BM25 分数和余弦分数相加。两种分数的数值范围不同，直接相加会让某一侧支配结果。`rank` 仍然保持项目原来的约定：返回负的最终分数，数值越小表示排序越靠前。

### 37.5 前端与 Agent 如何使用

`KnowledgeSearchVO` 新增 `vector_score`、`rrf_score`、`rerank_score`，页面展示混合分数和向量分数；`embedding_json` 被 `@JsonIgnore`，不会泄露给浏览器。聊天 Agent 的 `search_knowledge` 工具不需要改调用方式，它仍然接收同一个搜索接口，只是拿到的片段排序更丰富。

### 37.6 这一步仍然没有完成什么

- 默认未配置真实 Embedding 模型时，无法保证语义相似度质量；配置后仍需用评测集验证。
- 没有 Milvus/pgvector 等专用向量索引，向量候选目前最多扫描 2000 个当前片段。
- 未配置 RERANK 三项时，当前重排只使用轻量元数据 boost；配置后可调用兼容 `/rerank` 的模型，但仍需评测模型输出。
- 没有 Ragas 或固定问题集来证明召回率、MRR、Recall@K 真的提升。

如果接入 BGE 或 OpenAI 兼容 Embedding，只需在 `.env` 配置 `EMBEDDING_BASE_URL`、`EMBEDDING_MODEL` 和 `EMBEDDING_API_KEY`，`EmbeddingService` 会批量请求 `/embeddings`；请求失败会回退本地向量，避免导入链路完全失败。配置 `RERANK_BASE_URL`、`RERANK_MODEL`、`RERANK_API_KEY` 后，`RerankService` 会把候选正文批量提交到 `/rerank`。切换 Embedding 后建议重新导入文档生成同维度向量；数据量变大后，再把 `selectActiveChunks` 替换为向量库 Top-K 查询。

### 37.7 小练习（不用写测试）

1. 在 `/knowledge` 导入一份包含“启动后端”和“数据库迁移”的文档，搜索其中一个词，观察结果中的 `vector_score`、`rrf_score` 和 `rerank_score`。
2. 打开 `KnowledgeServiceImpl.search`，指出 BM25 候选和向量候选分别在哪一行取得，解释为什么最终 limit 之前要先取更大的候选集。
3. 打开 `HybridKnowledgeRanker.score`，用自己的话解释为什么 RRF 常量使用 `60`，以及为什么最终 `rank` 是负数。

面试表述：我在 MySQL BM25 的基础上增加了固定维度向量候选召回，用余弦相似度得到第二路结果，再通过 RRF 融合不同排序信号，最后进行轻量重排；为了保证本地可运行，我先实现了哈希向量基线，并明确它与真实 Embedding/Milvus 的能力边界。

## 38. SSE 实时进度与三层运行轨迹

这一步解决的是“模型最后返回之前，用户不知道系统做到了哪一步”和“出错后只能看一段最终文本”两个后端问题。设计没有把运行状态塞进单个 JSON，而是拆成三个层次：

| 层次 | 一条记录代表什么 | 本项目示例 |
|:-:|---|---|
| `AgentRun` | 用户触发的一次完整 Agent 执行 | 一次 Chat，或一次 PR × CI 协作图 |
| `WorkflowRun` | AgentRun 中的一次业务工作流 | `collaboration_graph` |
| `TaskRun` | 一个可观测步骤/span | Planner、PR 审查、CI 诊断、模型调用、GitHub 工具 |

数据库中对应 `agent_runs`、`workflow_run_traces`、`task_runs`；`run_events` 是按自增 `seq` 排序的事件日志。事件和明细分开是为了同时满足两种读取：SSE 只需要追加事件，详情页需要按层次聚合任务耗时和最终状态。`seq` 不是业务 ID，它是断线重连的游标。

### 38.1 请求调用链

```text
POST /api/agent-runs/chat 或 /workflow
  → Service.startAsync 创建 AgentRun(running)
  → 立即返回 agent_run_id 与 events_url
  → CompletableFuture 后台执行 ChatGraph / CollaborationGraph
  → 每个模型、工具或图节点 startTask / completeTask
  → TraceService 写 run_events，并向本机 SseEmitter 发布同一事件
  → agent_completed 后更新 AgentRun(finished)
  → GET /api/agent-runs/{id} 聚合三层记录
```

前端 `/agent-trace` 先 POST 拿到 ID，再用 `EventSource` 监听带名字的事件：`agent_started`、`task_started`、`task_completed`、`workflow_completed`、`agent_completed`。Java 端事件使用 `text/event-stream`，Next.js 代理不能调用 `json()`，而是原样转发 response body。浏览器重连会发送 `Last-Event-ID`，控制器将它和 `after_seq` 取较大值，再从 MySQL 回放遗漏事件。

后台任务使用 `AgentAsyncConfig` 提供的有界 `ThreadPoolTaskExecutor`（核心 4、最大 16、队列 100），避免每个请求无限创建线程或占满 JVM 的公共线程池；生产环境还应根据模型平均耗时、连接数和限流策略压测调整这些参数。

### 38.2 为什么同步接口也写轨迹

原有 `/api/chat` 和 `/api/workflows` 仍然是同步接口，不能为了新增工作台而破坏旧页面和脚本。它们现在也通过 `TraceService` 创建并完成 AgentRun，因此历史请求同样具备可追踪 ID；新增的 `/api/agent-runs/*` 只是把“启动”和“观察”拆成两个请求。这样做是兼容性设计，而不是重复执行两次图。

### 38.3 图状态里为什么要保留 trace 字段

`CollaborationGraph` 的每个 LangGraph 节点会返回新的 `context`。如果只写入 `report` 和 `next_node`，`trace_agent_run_id`、`trace_workflow_run_id`、`trace_task_seq` 会在 planner 之后丢失，后续 TaskRun 就无法关联到同一次运行。现在 `write(state, report)` 先复制原 context，再覆盖报告和路由字段，保证追踪元数据随图状态一起流转。

### 38.4 故障边界与面试说法

- 轨迹是观测旁路：`TraceService.safe` 捕获数据库写入异常，不能因为运行记录失败而丢弃已经生成的 Chat 回复或工作流报告。
- SSE 的实时广播是进程内 `SseEmitter`；MySQL 事件日志支持刷新、断线和历史查看，但多实例之间不会互相推送。生产扩展应把事件发布到 Redis Pub/Sub、Kafka 或专用消息总线，并配合连接数、过期和权限治理。
- 当前是应用级运行追踪，不等同于 OpenTelemetry 全链路 tracing；若接入 OTel，可把 AgentRun/WorkflowRun/TaskRun 映射为 trace/span，并把 `trace_id` 传到模型、GitHub 和数据库客户端。

面试表述：我把异步 Agent 执行拆成 AgentRun、WorkflowRun、TaskRun 三层可观测模型，用 MySQL 事件表记录可回放日志；后端通过 SSE 推送节点级进度，前端断线后按 `Last-Event-ID` 补发。为了保证旧接口兼容，同步链路和异步链路共享同一个 TraceService；同时把轨迹写入设计为尽力而为，避免可观测性故障反向影响主业务结果。

### 38.5 小练习（不用写测试）

1. 启动后端和前端，打开 `/agent-trace`，执行一次 Chat，观察事件顺序并指出哪条是 AgentRun 事件、哪几条是 TaskRun 事件。
2. 点击“读取持久化详情”，把页面中的 `agent_run_id` 与 MySQL 的 `agent_runs`、`task_runs`、`run_events` 三张表对应起来。
3. 阅读 `AgentRunController.events`，解释为什么既支持 `after_seq` 又支持 `Last-Event-ID`，以及为什么不能把 SSE 接口当成普通 JSON 接口代理。

## 39. MCP、Skill Runtime 与并行任务调度

这一阶段把项目从“只能由固定页面触发工具”提升为“工具可发现、能力可组合、任务可并行观察”的 Agent 后端。三者的边界要先分清：

| 概念 | 在本项目中的职责 | 面试时的准确说法 |
|---|---|---|
| MCP Runtime | 暴露工具目录并执行一次工具调用 | 本地 HTTP MCP 风格适配器，复用既有 ToolRegistry |
| Skill Runtime | 用后端策略组合多个工具 | 白名单、调用预算、超时和串行/并行模式组成的受控能力包 |
| ParallelTaskScheduler | 执行有依赖关系的任务图 | 进程内有界 DAG 调度器，不是分布式消息队列 |

### 39.1 MCP 请求如何进入已有工具

浏览器在 `/runtime` 页面发起请求时，Next.js 只做代理，不掌握 GitHub Token，也不直接调用工具：

```text
GET  /api/local-runtime?action=tools
  → GET /api/mcp/tools
  → McpController.tools
  → McpRuntimeService.listTools
  → ToolRegistry.listDefinitions

POST /api/local-runtime  { action: "mcp_call", name, arguments }
  → POST /api/mcp/tools/call
  → McpController.call
  → McpRuntimeService.call
  → ToolRegistry.execute
  → GitHub/知识库等既有工具
```

`McpRuntimeService.listTools()` 把 ToolRegistry 中的 OpenAI function definition 映射为 MCP 风格的 `name`、`description` 和 `input_schema`。因此工具定义只有一个来源，不会出现“聊天能调用、MCP 目录却忘记注册”的双份配置。

`McpRuntimeService.call()` 先检查工具名称和参数必须是 JSON object，再构造内部的 `FunctionCall` 交给 `ToolRegistry.execute`。工具本身仍在 ToolRegistry 中完成 URL 校验、仓库范围注入、GitHub Token 使用和错误分类。MCP 层只是协议适配，不绕过原有安全边界。已知工具执行异常会转换成结构化的 `failed` 结果；未知工具或参数形状错误则直接返回业务错误。

这里故意称为“本地 HTTP MCP 风格适配器”，而不是完整 MCP Server：目前没有 stdio transport、远程 session、外部 MCP 客户端握手或跨进程工具进程管理。面试时应主动说出这个边界，反而能体现工程判断。

### 39.2 Skill Runtime 为什么不是简单的 `for` 循环

`SkillDefinition` 是后端可审计的能力策略，包含：

- `allowedTools`：技能可以调用的工具白名单；
- `maxCalls`：一次技能运行最多多少次工具调用；
- `timeoutMs`：每个工具任务的时间预算；串行调用也会通过有界 Future 超时，避免单个上游请求无限占用线程；
- `parallelAllowed`：该技能是否允许把独立调用并发执行。

当前内置三个示例技能：`github-pr-evidence`、`ci-diagnosis`、`repository-research`。请求进入 `SkillRuntimeService.run()` 后，顺序是：

1. 检查技能名称是否存在；
2. 检查调用数量是否超过预算；
3. 检查每一个工具是否在白名单中；
4. 根据技能策略选择串行调用或 `ParallelTaskScheduler`；
5. 将每次调用的工具名、状态、耗时和错误类别汇总为 `SkillRunVO`。

这层约束很重要：模型可以提出“我想调用什么”，但不能通过提示词临时增加工具权限、把 CI 技能改成任意写 GitHub 的技能，或无限循环调用工具。浏览器也只能提交调用参数，最终权限判断仍在 Java 后端。

### 39.3 DAG 调度器如何实现并行与依赖

核心代码在 `runtime/ParallelTaskScheduler.java`。每个 `TaskSpec` 包含任务名、依赖集合、失败依赖是否允许继续，以及真正的 action。调度器采用“就绪层”算法：

```text
未完成任务
  → 找出所有依赖已 completed 的任务
  → 同一层用 agentRunExecutor 并发提交
  → 等待这一层全部结束并记录 TaskResult
  → 重新计算下一层
```

以异步协作图为例：

```text
issue_agent ─────┐
                 ├─ observer（允许读取部分失败结果）
pr_agent ─ ci_agent ┘
```

`issue_agent` 和 `pr_agent` 没有相互依赖，可以同时采集证据；`ci_agent` 的 `dependencies` 是 `pr_agent`，所以必须等 PR 阶段完成。若 PR 失败，CI 会得到 `skipped`，不会拿不完整的 PR 证据继续调用 CI 模型；Observer 设置 `allowFailedDependencies=true`，仍可把已有 Issue、PR 和 CI 状态汇总成部分报告。

每个任务都经过 `CompletableFuture.supplyAsync(..., agentRunExecutor).orTimeout(...)`。Skill 的串行分支也使用同一个有界 Executor 和 `orTimeout`，因此不会因为 CI 工具卡住而无限阻塞。超时会变成 `failed/timeout`，业务异常会保留 HTTP 状态与固定 `error_kind`，普通异常归类为 `unclassified`。任务名重复、依赖不存在和循环依赖会在调度前拒绝。这样做比直接 `CompletableFuture.allOf` 更适合研发工作流，因为它能表达“哪些可以并行”和“失败后哪些必须跳过”。

调度器使用 `AgentAsyncConfig` 提供的有界线程池（核心 4、最大 16、队列 100），不会为每个请求无限创建线程。它仍然是单 JVM 内存中的调度：重启会丢失未完成任务，多实例之间也不会共享队列。生产版需要 Redis/Kafka、任务幂等键、重试策略、分布式锁和持久化状态机。

### 39.4 两条工作流入口为什么保留

`WorkflowServiceImpl.startAsync()` 是新工作台入口：

```text
POST /api/agent-runs/workflow
  → startAsync
  → runWithTrace(request, agentRunId, true)
  → CollaborationGraph.runParallel
  → ParallelTaskScheduler
  → TraceService 写 AgentRun/WorkflowRun/TaskRun/SSE
```

原有同步 `POST /api/workflows` 仍调用 `CollaborationGraph.run()`，保持串行 LangGraph4j 图和旧脚本兼容。两条入口复用同一套 Issue、PR、CI Service 与 Observer 规则，不会因为增加并行路径而复制业务逻辑。报告中的 `execution_mode` 用来区分 `serial_graph` 和 `parallel_scheduler`，面试演示时可以直接展示这个字段。

`runParallel()` 仍然先执行 `PlannerPolicy` 的确定性校验，再构造任务 DAG；它不是让大模型返回任意节点名，也不是自动发现所有 CI。并行只是已经通过后端规则验证的局部优化，证据版本核验、引用校验和 `merge_readiness=not_assessed` 规则仍然有效。

### 39.5 运行与阅读顺序

1. 启动 Java 后端和 Next.js 前端，打开 `http://localhost:3000/runtime`，先点击“发现 MCP 工具”和“发现 Skills”。
2. 选择 `get_utc_time`，参数 `{}`，执行一次 MCP 调用，观察 `status` 和 `duration_ms`。再尝试把工具名改成不存在的值，理解后端为何拒绝。
3. 选择 `repository-research`，提交两个允许的知识库工具调用，打开返回的 `execution_mode` 和每个 `results`，比较串行与并行技能的差别。
4. 打开 `/agent-trace` 执行异步工作流，查看 `execution_mode=parallel_scheduler`、Issue/PR 的 `task_started` 时间以及 CI 等待 PR 的顺序。
5. 按调用顺序阅读 `McpController → McpRuntimeService → ToolRegistry`，再阅读 `SkillController → SkillRuntimeService → ParallelTaskScheduler`，最后阅读 `WorkflowServiceImpl.startAsync → CollaborationGraph.runParallel`。

面试可以这样介绍：

> 我把研发 Agent 的工具层抽象成一个本地 MCP 风格运行时，工具发现与执行统一复用 ToolRegistry；在其上增加 Skill Runtime，用后端白名单、调用预算和超时把多个工具组合成可审计能力；对于 Issue、PR、CI 工作流，采用有界 DAG 调度器让无依赖任务并发、依赖任务按层推进，并把每个任务写入 AgentRun/WorkflowRun/TaskRun 与 SSE。当前调度是单 JVM 的 best-effort 实现，标准 MCP transport 和跨实例队列仍是后续生产化方向。

### 39.6 小练习（不用写测试）

1. 在 `/runtime` 调用 `get_utc_time`，然后查看浏览器 Network，指出前端代理请求和 Java Controller 请求分别是哪两个 URL。
2. 打开 `SkillRuntimeService`，把三个内置技能的 `allowedTools` 与 `maxCalls` 写成一张表，解释为什么 CI 技能不允许任意知识库工具。
3. 阅读 `ParallelTaskScheduler.execute`，画出“就绪层 → 并发提交 → 汇总 → 下一层”的四步流程，并指出循环依赖在哪个条件被拒绝。
4. 在 `/agent-trace` 对比一次同步工作流和一次异步工作流的 `execution_mode`。只观察页面和 JSON，不需要编写测试。
