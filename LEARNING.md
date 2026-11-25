# 按黑马点评分层方式读懂 MyFlow Java

现在先读一条完整业务链，不要从所有工具函数逐行开始背。建议按本文顺序，每读一节就在 IDEA 中定位对应类。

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
`BeanUtils.copyProperties` 将已校验 FindingDTO 的同名属性复制到 ReviewFindingVO，避免把输入对象直接暴露成外部协议。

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

不要把当前单 Agent 工具循环称为已完成多 Agent；未实现的 CI 日志诊断、Issue 分诊、RAG、Planner/Observer、长期记忆和安全写入仍在后续路线中。
后续优先：CI 日志诊断 → Issue 分诊 → 项目知识检索 → 多 Agent 编排 → 人工确认草稿 → 评估与部署。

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
当前结果不写入历史数据库，不要把页面刷新后丢失误认为数据库保存失败。
