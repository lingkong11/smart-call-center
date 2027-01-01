# Tasks — 2027-01-01-saas-ai-platform

> 变更：`2027-01-01-saas-ai-platform`；分支 `feat/2027-01-01-saas-ai-platform`；每任务独立 commit：`<type>(2027-01-01-saas-ai-platform): T<n> <一句话>`。
> 验证原则：卡级只跑定向 + 影响面测试（`-Dtest=<类>`）；**change 级**才跑全量 + 覆盖率。
> Lint：提交前 `--staged` 零 block；change 收口 `--dupes` 零 block。
> 依赖：T1 → T2 → T3；T2+T3 → T4；T3+T4 → T5 → T6 → T7；T5+T7 → T8；T3+T4+T8 → T9；T6+T9 → T10；T1+T6+T7+T10 → T11；T1..T11 → T12。
> 状态：2027-01-01，G1–G3 已确认，T1–T12 全部完成单卡提交并进入 `in_review`（`done` 仅用户可置；归档与合并 `dev` 属 G4.5）。

## 任务总览

| 任务 | 目标 | 卡 id | 依赖 | 状态 | commit |
|---|---|---|---|---|---|
| T1 | PostgreSQL + pgvector + Flyway 底座替换 MySQL | T1 | 无 | in_review | `01ecc06` |
| T2 | 多租户上下文与全表 tenant_id 持久化隔离 | T2 | T1 | in_review | `05c141f` |
| T3 | 第三方调用装饰器与通话指标采集底座 | T3 | T2 | in_review | `4dd5044` |
| T4 | 四层分包边界与线路/策略插槽收敛 | T4 | T2, T3 | in_review | `0dcf06a` |
| T5 | 统一检索契约与 IM 最小适配器 | T5 | T3, T4 | in_review | `07b0a79` |
| T6 | 知识文档切片入库与 PG/ES 双写 | T6 | T5 | in_review | `aaf4882` |
| T7 | pgvector + ES 混合检索、RRF 与降级 | T7 | T6 | in_review | `4f14516` |
| T8 | 渠道无关 AI 内核与 Agent 工具循环 | T8 | T5, T7 | in_review | `a93edce` |
| T9 | 语音渠道接入内核、指标汇总与挂机分析 | T9 | T3, T4, T8 | in_review | `16f2d48` |
| T10 | 控制台查询页与 CSV 导出 | T10 | T6, T9 | in_review | `0beef52` |
| T11 | 四容器部署、IK 镜像与私有化交付 | T11 | T1, T6, T7, T10 | in_review | `3532f5e` |
| T12 | G4 全量门禁与证据收口 | T12 | T1..T11 | in_review | 本卡提交 |

## T1 切换 PostgreSQL 与 Flyway 底座

- 目标：以 PostgreSQL + pgvector 与 Flyway 迁移替换 MySQL 与 schema.sql，保持上下文冒烟与既有 API 绿。
- 文件：`pom.xml`、`application.yml`、`application-test.yml`、`db/migration/V1__core_tenant.sql`、`src/test/resources/schema-test.sql`、`ContextSmokeTest.java`。
- 验证：`mvn -q -Dtest=ContextSmokeTest test`
- DoD：
  - [x] 移除 mysql-connector-j，加入 postgresql 与 flyway-core/flyway-database-postgresql
  - [x] V1 建 pgvector 扩展、租户与四张改造业务表，含 tenant_id 与复合索引
  - [x] 测试库用 H2 PostgreSQL 模式与等价核心 DDL，ContextSmokeTest 全绿
- 卡：`cards/T1.md`
- commit：`01ecc06`

## T2 多租户上下文与持久化隔离

- 目标：请求拦截器写入 TenantContext，MyBatis-Plus 租户拦截器强制注入 tenant_id，缺失身份返回 401/403。
- 文件：`security/`、`tenant/`、`store/config/`、`store/entity/`、`store/service/`、`web/CallController.java` 及单测。
- 验证：`mvn -q -Dtest=CallRecordServiceTest,CallControllerTest,ContextSmokeTest test`
- DoD：
  - [x] 无身份调用业务接口返回 401，跨租户读取返回 404/403 且不泄露存在性
  - [x] 异步任务显式传递租户上下文；私有化单租户配置关闭租户切换
  - [x] 业务代码零手写 tenant_id 过滤，单测断言生成 SQL 带租户条件
- 卡：`cards/T2.md`
- commit：`05c141f`

## T3 第三方调用日志与指标采集底座

- 目标：所有出进程调用经统一装饰器落脱敏日志，建立只追加指标流水与通话汇总服务。
- 文件：`integration/`、`metrics/`、`db/migration/V2__telemetry.sql` 及单测。
- 验证：`mvn -q -Dtest=ThirdPartyInvokerTest,CallMetricsServiceTest test`
- DoD：
  - [x] 日志排除 Authorization/API Key，11 位手机号掩码，请求体只记摘要与长度
  - [x] 异步批量落库失败降级本地文件追加，不阻塞音频链路
  - [x] usage_events 只追加，call_metrics 可汇总通话时长与打断/兜底/工具/检索计数
- 卡：`cards/T3.md`
- commit：`4dd5044`

## T4 四层分包边界与线路插槽收敛

- 目标：按设计迁移 media/ai.core/ai.voice/ai.channel/trunk/policy 包，提取 SessionStore 与 TrunkProvider/CallPolicy 接口，保持 MVP 行为不变。
- 文件：`call/`、`media/`、`ai/`、`fs/`、`trunk/`、`policy/`、`web/` 及既有单测迁移。
- 验证：`mvn -q -Dtest=EslCommandTest,CallSessionTest,SessionRegistryTest,CallControllerTest test`
- DoD：
  - [x] 核心包仅通过接口引用线路与策略实现，无供应商实现类 import
  - [x] VAD 打断三步、转人工回切、兜底与静默超时行为保持基线
  - [x] 包依赖方向扫描测试通过，无反向依赖
- 卡：`cards/T4.md`
- commit：`0dcf06a`

## T5 统一检索契约与 IM 最小适配器

- 目标：定义渠道无关 KnowledgeRetriever 契约与 /api/v1/retrieval、/api/v1/im/chat，完成跨渠道契约测试骨架。
- 文件：`knowledge/api/`、`ai/channel/ImChannelAdapter.java`、`web/RetrievalController.java`、`web/ImController.java` 及契约测试。
- 验证：`mvn -q -Dtest=RetrievalContractTest test`
- DoD：
  - [x] 请求含 tenantId/channel/query/topK/filters/timeoutMs/traceId，响应含 hits/degraded/degradeReason/latencyMs/indexVersion
  - [x] tenantId 由 TenantContext 强制覆盖，不一致返回 403；channel 不参与检索分支
  - [x] 语音与 IM 等价请求命中同一片段集合，内核无音频或 IM 消息类型
- 卡：`cards/T5.md`
- commit：`07b0a79`

## T6 知识文档切片入库与双写

- 目标：txt/md 上传、切片、Embedding、PG 向量与 ES 索引双写、按 docId+version 幂等及 reindex 补偿。
- 文件：`knowledge/`（KnowledgeService、Chunker、EmbeddingClient、EsIndexClient）、`db/migration/V3__knowledge.sql` 及单测。
- 验证：`mvn -q -Dtest=ChunkerTest,KnowledgeServiceTest test`
- DoD：
  - [x] Embedding 走 integration 装饰器，配置 qwen3.7-text-embedding-flash 与 1024 维
  - [x] ES 索引用 ik_max_word 入库、ik_smart 查询，带 tenant_id 过滤字段
  - [x] 重复提交同 docId+version 不产生重复切片；ES 写失败标记 es_synced=false 可由 reindex 修复
- 卡：`cards/T6.md`
- commit：`aaf4882`

## T7 混合检索、RRF 融合与降级

- 目标：并行 pgvector HNSW 与 ES BM25 召回，RRF k=60 融合，250 ms 累计预算与降级矩阵。
- 文件：`knowledge/HybridRetriever.java`、`knowledge/PgVectorSearch.java`、`knowledge/EsBm25Search.java`、`knowledge/RrfFuser.java` 及单测。
- 验证：`mvn -q -Dtest=RrfFuserTest,HybridRetrieverTest test`
- DoD：
  - [x] 两路召回强制 tenant_id 过滤；每路取 topK×3，RRF k=60 稳定排序
  - [x] 单路超时或失败返回另一路结果，双路失败返回空命中并标注降级原因，均在 250 ms 内
  - [x] HNSW 使用 m=16/ef_construction=64/ef_search=40
- 卡：`cards/T7.md`
- commit：`4f14516`

## T8 渠道无关 AI 内核与 Agent 工具循环

- 目标：检索增强、意图槽位、阶段目标与工具调用循环落地，带轮次上限与超时降级。
- 文件：`ai/core/`、`ai/tool/`、`ai/channel/VoiceChannelAdapter.java` 及单测。
- 验证：`mvn -q -Dtest=AgentLoopTest,RetrievalAugmentorTest test`
- DoD：
  - [x] LLM 前注入命中片段，记录 retrieval_ms、rag_chunk_ids、意图与槽位
  - [x] 工具循环受轮次上限与单轮超时约束，超限基于已有结果生成回复
  - [x] 任一在线智能环节超时或异常退回基础闭环，ai.core 无渠道与持久化实现依赖
- 卡：`cards/T8.md`
- commit：`a93edce`

## T9 语音渠道接入、指标汇总与挂机分析

- 目标：CallSession 经渠道适配进入内核，落 turns 扩展字段、call_metrics 汇总与异步 call_insight 分析。
- 文件：`call/CallSession.java`、`store/entity/Turn.java`、`metrics/CallMetricsService.java`、`ai/core/InsightAnalyzer.java` 及单测。
- 验证：`mvn -q -Dtest=CallSessionTest,VoiceChannelAdapterTest,InsightAnalyzerTest test`
- DoD：
  - [x] 通话挂机时 call_metrics 与 turns 汇总一致，带同一 trace_id
  - [x] 挂机分析异步产出摘要、意图情绪标签、线索分级与质检建议，失败不影响通话记录
  - [x] PCM 帧与 VAD 类型不传入 ai.core 与 knowledge
- 卡：`cards/T9.md`
- commit：`16f2d48`

## T10 控制台查询页与 CSV 导出

- 目标：控制台补齐知识库管理、检索、第三方日志查询、指标查询与 CSV 导出入口。
- 文件：`static/index.html`、`web/` 查询导出端点及单测。
- 验证：`mvn -q -Dtest=ConsoleApiTest test`
- DoD：
  - [x] 支持按租户、供应商、状态与耗时筛选日志，按通话查询指标与挂机分析
  - [x] CSV 导出不含密钥与明文手机号，结果与数据库一致
- 卡：`cards/T10.md`
- commit：`0beef52`

## T11 四容器部署、IK 镜像与私有化交付

- 目标：Compose 编排 postgres/elasticsearch/freeswitch/app，固化 IK 镜像，扩展 doctor 与私有化初始化。
- 文件：`docker-compose.yml`、`elasticsearch-ik.dockerfile`、`Dockerfile`、`scripts/doctor.sh`、`scripts/private-init.sh`、`.env.example`、`README.md`、`AGENTS.md`。
- 验证：`bash -n scripts/doctor.sh scripts/private-init.sh && mvn -q -Dtest=ContextSmokeTest test`
- DoD：
  - [x] ES 8.19.x 与同版本 IK 构建期固化，单节点模式且 Xms=Xmx=1g，PG shared_buffers=512MB
  - [x] doctor 覆盖 pgvector、ES、ESL、mod_audio_fork、分机注册、模型探测与 440 Hz 环回
  - [x] 私有化初始化脚本固定单租户，运行不依赖平台侧 SaaS 服务
- 卡：`cards/T11.md`
- commit：`3532f5e`

## T12 G4 全量门禁与证据收口

- 目标：全量测试、每模块覆盖率 ≥90%、静态与重复段落检查、契约对齐、证据汇总与 tasks 勾选。
- 文件：`evidence.md`、`CHANGELOG.md`、`tasks.md`、`pom.xml`（覆盖率排除项评审）。
- 验证：`mvn -q verify`、`python /e/workspace/oh-my-skills/develop-loop-skill/scripts/dev_loop_lint.py --root . --dupes`
- 全量理由: G4 收口命中全量测试与覆盖率门禁触发条件
- DoD：
  - [x] 全量测试零失败零跳过；App ≥90%、Server ≥90% 行覆盖率
  - [x] dev-loop lint --dupes 零 block；契约逐字段对齐并留证据
  - [x] 证据含 tree、环境指纹、命令退出码与关键输出
- 卡：`cards/T12.md`
- commit：`<本卡提交，见 git log>`
