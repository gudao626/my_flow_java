# 项目协作约定

- 后端与 Agent 功能统一使用 Java 17、Spring Boot、LangGraph4j，代码在 backend。
- 用户以学习 Agent 后端开发并准备实习面试为目标。直接生成代码，在关键设计处写中文注释。
- 每步完成后解释作用、执行路径和验证方法；练习以接口操作、阅读代码和简单修改为主，不要求用户编写测试。
- 前端可直接代为实现，仍使用浏览器需要的 TypeScript/React，不用 Java 重写浏览器界面。
- 保留 snake_case API 字段。私密配置保存在根目录 .env，禁止打印或提交密钥。
- D:/Codex_code/my_git_flow 是迁移前版本，后续默认只改本目录，不回写 Python 后端。
- 已实现单个 Actions Job 的日志诊断与单 Issue 基础分诊，均有独立报告持久化、分页、来源链接筛选。聊天工具只采集证据，不自动创建独立报告。不声称完整实现 DevFlow：Issue 评论/代码关联与人员推荐、跨 Job/PR 的 CI 关联、RAG、Planner/Observer 多 Agent 等仍需迭代。
- 自动化验证由开发助手负责，不因用户不熟悉测试而省略关键验证。
- 按黑马点评常见风格组织代码：controller、service/I*Service、service/impl、mapper、entity、dto、vo、exception、utils。
- 数据持久化使用 MyBatis-Plus。JavaBean 使用 Lombok，业务接口尽量返回明确 VO，模型/GitHub 协议边界可以使用 JsonNode。
- Java HTTP 响应统一 Result(success,errorMsg,data,total)，业务对象字段保留 snake_case；Next.js 代理统一拆出 data。
- 避免为相同字段重复建 DTO/VO。仅属于父对象的简单子项优先用 static 内部类；完整请求、模型输出、响应报告和数据库实体仍按职责区分。
- 已实现手工文本导入、重叠分段、SQLite FTS5/BM25 检索、按 source_ref 管理当前版本和 search_knowledge 聊天工具。新导入版本设为当前，重复导入不切换；检索只返回当前版，历史可回看/切回。不声称已有 Embedding、向量检索、自动同步、强制答案引用校验或完整 RAG 评估。
- CollaborationGraph 支持可选 Issue 节点：Planner 按是否提供同仓库 Issue URL 选择 Issue → PR 或直接 PR；Issue 失败仍继续 PR，PR 失败跳过 CI；同仓库单 Job 先核验 SHA 再调用 CI 模型。Observer 必须标记 Issue 与 PR 关联未经验证，不能声称需求已实现。图支持阶段记录、部分结果和独立工作流历史；它是串行受控编排，不是自主 Planner/Observer、并行执行或完整多 Agent 平台。
- CI Job 候选发现 GET /api/workflows/ci-jobs 只读：按 PR head SHA 查询有限 Actions runs/jobs，校验同 run、同 SHA 和查询前后 PR 版本，用户选择具体 Job 后仍走协作图的 SHA 核验。不能声称已自动发现所有检查或自动判断能否合并。
