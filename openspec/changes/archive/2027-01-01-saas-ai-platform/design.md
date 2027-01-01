# Design — 2027-01-01-saas-ai-platform

## 1. 背景与目标

在冻结 MVP 本地分机链路与预留真实线路插槽的前提下，把系统升级为四层单进程架构：主库迁至 PostgreSQL + pgvector，新增 Elasticsearch 承担关键词召回，以统一渠道无关契约支撑语音与 IM 的知识检索和 AI 对话，并全量补齐通话指标与第三方调用日志。六项 G1 待定参数的定稿如下：

| # | 参数 | 定稿 | 依据与替代方案 |
|---|---|---|---|
| 1 | Embedding 模型与维度 | 阿里云百炼 `qwen3.7-text-embedding-flash`，固定 1024 维，`vector(1024)` + `vector_cosine_ops` | 官方默认 1024 维，支持 256/512/768/1024，最大输入 131072 tokens，单价 ¥0.125/百万 tokens，RPM 24000；OpenAI 兼容端点可指向客户自备地址。不选 256/512 维以保语义召回，不选 1536/2048 维（该模型不支持）以免锁死更高的索引内存 |
| 2 | ES 中文分词与镜像 | ES 8.19.x + IK 插件同版本，构建期固化进自定义镜像 | 官方最佳实践要求 IK 与 ES 版本逐字符一致；Dockerfile 构建期 `--batch` 安装，离线镜像随 `docker save` 交付，避免运行时安装导致重建丢失。不采用运行中容器手动装插件，不采用官方 `smartcn` 单字切分效果差的方案 |
| 3 | 检索默认参数 | HNSW `m=16 / ef_construction=64 / ef_search=40`；RRF `k=60`；每路过采样 3 倍；检索总硬超时 250 ms | pgvector 官方 HNSW 默认值（10 万向量 recall@10 ≈95%、中位 2.4 ms）；RRF `k=60` 为 Cormack 论文默认；`ef_search` 运行时可调无需重建；250 ms 落在 G1 规格的 200–300 ms 区间 |
| 4 | IM 渠道范围 | 最小文本适配器 `ImChannelAdapter` + 跨渠道契约测试 | 覆盖 `POST /api/v1/im/chat` 与等价检索断言，证明内核渠道无关；不实现 IM 会话管理、消息推送与多端产品 |
| 5 | DDL 管理 | Flyway（`flyway-core` + `flyway-database-postgresql`），版本化脚本 | 扩展创建、向量列、HNSW 与按月分区依赖执行顺序，手写 `schema.sql` 难以保证幂等；不引入在线双写迁移 |
| 6 | 单机资源基线 | 以 8C16G 主机为基线：PG 容器 2g / `shared_buffers=512MB`，ES 容器 2g / `-Xms1g -Xmx1g`，app 容器 3g / `-Xmx2g` | PG 官方建议 `shared_buffers` 为容器内存 25%；ES 官方建议 Xms=Xmx 且不超过容器内存 50%、上限 31GB；剩余内存留 OS 页缓存供两者使用。4C8G 降级档：ES 512m、PG 256MB、app `-Xmx1g` |

## 2. 架构与状态

### 2.1 核心状态

会话权威留在单进程内存，状态机迁移沿用 MVP：`CREATED → GREETING → LISTENING → THINKING → SPEAKING → LISTENING`，`TRANSFERRING` 为转人工态，`ENDED` 为终态。内存会话对象持有 `callId`、`tenantId`、`scriptVersion`、`state`、`messages`、`traceId`、`transferCount`、`cancellation` 与阶段进度；挂机时一次落库 `calls`、`turns`、`call_metrics`、`usage_events`，异步触发 `call_insight`。单进程宕机允许中断进行中通话，已落库记录与流水不丢。

检索链路状态由 `indexVersion` 标识：PostgreSQL `knowledge_doc.version` 递增，ES 文档以 `docId:version:chunkIndex` 作为 `chunk_id` 对齐；重建索引不改事实源版本，只重灌派生索引。

### 2.2 模块边界

| 层 | 包 | 职责 | 依赖方向 |
|---|---|---|---|
| L1 表现 | `web`、`security`、`console` | REST/SSE、静态控制台、租户解析与鉴权拦截、trace_id 生成、统一响应 | 向下依赖 L2 |
| L2 编排 | `call` | 唯一会话权威、状态机、转人工、静默超时；只经渠道适配进入内核 | 向下依赖 L3；经接口调用 `ai.channel` |
| L2 编排 | `ai.channel` | `VoiceChannelAdapter`、`ImChannelAdapter`，只做协议与文本转换 | 向下依赖 `ai.core` |
| L2 编排 | `ai.core`（含 `ai.rag`、`ai.tool`、`ai.agent`） | 渠道无关对话内核：检索增强、意图槽位、阶段目标、工具循环、挂机分析 | 向下依赖 `knowledge`、`metrics`、`integration` 接口 |
| L2 编排 | `ai.voice` | `AsrClient`、`TtsClient`、VAD 与 PCM 帧处理，仅语音渠道 | 向下依赖 `integration` |
| L2 编排 | `media` | `/audio` WebSocket、播放队列、打断三步、audio_fork 生命周期 | 向下依赖 `integration` |
| L2 编排 | `trunk` | `TrunkProvider` 接口与 `LocalExtensionProvider` 默认实现 | 向下依赖 `integration` |
| L3 服务 | `tenant`、`config` | 租户上下文、RBAC、租户级配置与话术版本 | 向下依赖 `store` |
| L3 服务 | `knowledge` | 切片、Embedding、双写、HNSW 向量召回、ES BM25 召回、RRF 融合、重建 | 向下依赖 `store`、`integration` |
| L3 服务 | `metrics`、`integration` | 只追加指标流水、通话汇总、第三方调用装饰器与脱敏日志 | 向下依赖 `store` |
| L3 服务 | `policy` | `CallPolicy` 接口与 `AllowAllPolicy` 默认实现 | 无外部依赖 |
| L4 设施 | `store`、`fs`、`common` | MyBatis-Plus 与租户拦截器、Flyway 迁移、ESL 控制面、纯函数 `EslCommand` | 最底层 |

七条依赖硬规则：① 单向向下，禁止反向引用；② 跨层只依赖接口，实现类由 Spring 装配；③ `media`/`ai.voice`/`fs` 不持有会话状态，只经回调与 `Cancellation` 与 `call` 交互；④ `security` 写 `TenantContext`，`store` 拦截器强制注入 `tenant_id`，业务代码不手写租户条件；⑤ `metrics` 由 `call`/`web` 埋点调用，不反向调用 `call`/`media`；⑥ `ai.voice`/`trunk`/`knowledge` 的对外 HTTP/WS 调用必须经 `integration`，禁止裸调客户端；⑦ `ai.core`/`knowledge` 不依赖 `call`/`media`/`ai.voice`/`ai.channel`/`store` 实现类，`ai.rag` 只经 `KnowledgeRetriever` 接口检索。由 JUnit 包依赖扫描测试在 G4 强制校验。

## 3. 接口与数据契约

### 3.1 统一检索契约

Java 接口 `KnowledgeRetriever.retrieve(RetrievalRequest req)` 返回 `RetrievalResponse`。请求字段：`tenantId`（BIGINT，内核以 `TenantContext` 强制覆盖，与请求值与不一致时返回 403）、`channel`（枚举 VOICE/IM/API，仅用于统计、配额与日志）、`sessionId`（文本，可空）、`query`（文本，1–8192 tokens）、`topK`（整数 1–8，默认 4）、`filters`（JSONB 风格键值映射，支持 docId、标签、版本）、`timeoutMs`（整数 50–250，默认 250）、`traceId`（32 位十六进制）。响应字段：`hits`（含 `chunkId`、`docId`、`content`、`score`、`source`、`metadata`）、`degraded`（布尔）、`degradeReason`（枚举）、`latencyMs`、`traceId`、`indexVersion`。

`POST /api/v1/retrieval` 为同一契约的 REST 形态；降级返回 HTTP 200 与 `degraded=true`，不抛渠道相关异常。错误码：`400 INVALID_ARGUMENT`、`401 UNAUTHENTICATED`、`403 TENANT_MISMATCH`、`422 QUERY_TOO_LONG`、`429 RATE_LIMITED`、`500 INTERNAL`。

知识库管理接口：`POST /api/v1/knowledge/docs`（multipart，txt/md，单文件 ≤5 MB）、`GET /api/v1/knowledge/docs`、`POST /api/v1/knowledge/reindex`（按 `docId + version` 幂等）、`DELETE /api/v1/knowledge/docs/{docId}`（软删除并同步移除 ES 文档）。IM 最小端点 `POST /api/v1/im/chat` 接收 `sessionId` 与 `message`，返回回复文本、`hits` 与 `traceId`。

### 3.2 检索编排与默认参数

总预算 250 ms 按累计 deadline 控制：阶段一并行启动 ES BM25 查询与 query Embedding（上限 120 ms）；阶段二在 Embedding 返回后执行 pgvector HNSW 向量召回（上限 120 ms）；阶段三执行 RRF 融合与截断（上限 10 ms）。两路各取 `topK × 3` 候选，RRF 得分 `Σ 1/(60 + rank)`，同分按 `chunk_id` 升序稳定排序后取前 `topK`，注入上下文的片段预算 ≤1500 tokens。

ES 索引 `knowledge_chunk_v1`：`number_of_shards=1`、`number_of_replicas=0`，`content` 入库分析器 `ik_max_word`、查询分析器 `ik_smart`，`tenant_id`/`chunk_id`/`doc_id`/`index_version` 为 keyword，`tenant_id` 由 Java 层统一注入 term filter，不接受调用方传入。PG 侧 SQL 固定带 `WHERE tenant_id = ?`，单查询使用 `SET LOCAL hnsw.ef_search = 40`。文档切片目标 500–800 tokens、重叠 100 tokens，单批 Embedding ≤20 条。

### 3.3 数据模型与 Flyway 脚本

| 迁移脚本 | 内容 |
|---|---|
| `V1__core_tenant.sql` | `CREATE EXTENSION IF NOT EXISTS vector`；`tenant`、`tenant_user`、`app_config`、`script_version`、`calls`、`turns`、`orders`；全业务表 `tenant_id BIGINT NOT NULL` 与 `(tenant_id, created_at)` 复合索引；主键 `BIGINT GENERATED BY DEFAULT AS IDENTITY`，时间 `TIMESTAMPTZ`，结构化字段 `JSONB` |
| `V2__knowledge_metrics.sql` | `knowledge_doc`、`knowledge_chunk`（`embedding vector(1024)` + HNSW `vector_cosine_ops`，`m=16, ef_construction=64`）、`call_metrics`、`usage_events`、`third_party_call_log`、`call_insight`；`usage_events` 与 `third_party_call_log` 按月 `PARTITION BY RANGE (occurred_at)`，保留 6 个月 |

MyBatis-Plus 使用 `DbType.POSTGRESQL` 与 `TenantLineInnerInterceptor`，仅 `tenant` 表与 Flyway 系统表在忽略清单；异步任务通过显式 `TenantContext` 快照传递。`third_party_call_log` 字段：`tenant_id`、`call_id`、`trace_id`、`provider`、`api`、`endpoint_masked`、`request_digest`、`response_digest`、`status`、`code`、`latency_ms`、`first_byte_ms`、`tokens_in`、`tokens_out`、`bytes_in`、`bytes_out`、`retry_count`、`error_code`、`error_message_masked`、`occurred_at`，索引 `(tenant_id, provider, occurred_at)`、`(call_id)`、`(trace_id)`。脱敏器屏蔽 Authorization、API Key、11 位手机号保留前 3 后 4 位，只记录请求体摘要与长度。

## 4. 状态机与错误处理

| 场景 | 处理 |
|---|---|
| Embedding 无凭证、超时或报错 | 仅用 ES 关键词召回，返回 `degraded=true`、`DEGRADE_REASON=EMBEDDING_UNAVAILABLE` 或 `EMBEDDING_TIMEOUT` |
| PG 向量召回超时或失败 | 仅用 ES 结果，`PG_TIMEOUT` 或 `PG_ERROR` |
| ES 关键词召回超时或失败 | 仅用 PG 结果，`ES_TIMEOUT` 或 `ES_ERROR` |
| 两路均失败或累计 deadline 耗尽 | 返回空命中与 `ALL_ARMS_FAILED` 或 `DEADLINE_EXCEEDED`，LLM 退回基础闭环，通话不中断 |
| 检索开关关闭 | 跳过检索且不置 `degraded`，按基础闭环继续 |
| 文档双写时 ES 写入失败 | PG 为事实源，标记 `knowledge_doc.es_synced=false`，由 `reindex` 补偿，不回滚 PG |
| 重复提交同 `docId + version` 入库或重建 | 按唯一约束幂等覆盖，不产生重复切片或向量 |
| 指标或日志批量落库失败 | 降级为本地文件追加并记告警，不阻塞 8 kHz 音频帧处理 |
| Agent 工具循环超轮次上限或单轮超时 | 终止循环，基于已有工具结果生成回复，记录超限事件与降级原因 |
| 模型不可达或SPEAKING 期间起话 | 沿用 MVP 兜底文案与 `killAudio`、清播放队列、取消 TTS 三步，`turns` 记 `barge_in=1` |

## 5. 文件影响

- 新增：`knowledge/`、`metrics/`、`integration/`、`tenant/`、`policy/`、`trunk/`、`ai/core/`、`ai/voice/`、`ai/channel/`、`security/`；`src/main/resources/db/migration/V1__core_tenant.sql` 与 `V2__knowledge_metrics.sql`；`elasticsearch-ik.dockerfile`；`scripts/private-init.sh`。
- 改造：`pom.xml`（移除 mysql-connector-j，增 postgresql、pgvector JDBC 兼容、Flyway；JaCoCo 范围扩到新包）；`docker-compose.yml`（四容器 + 内存与健康检查）；`application.yml`；`src/main/resources/schema.sql`（由 Flyway 取代）；`call`、`media`、`ai`、`fs`、`store`、`web` 包按新边界迁移；`scripts/doctor.sh`、`README.md`、`AGENTS.md`（环境指纹、契约边界、覆盖率排除项）。
- 删除：MySQL 驱动与连接配置、旧全局 `app_config` 加载逻辑、内存余弦检索相关类（若存在）。

## 6. 测试策略

- 纯逻辑必测：RRF 融合与稳定排序、双路 `tenant_id` 过滤（PG SQL 生成断言与 ES QueryBuilder 断言）、250 ms 预算与降级矩阵全分支、切片与幂等、脱敏器、通话指标汇总、Agent 轮次上限与超时、包依赖方向扫描。
- 集成与契约：`ContextSmokeTest` 连接 compose 的 postgres 校验 Flyway 迁移与分页方言；跨渠道契约测试对同一 query 分别经 `VoiceChannelAdapter` 与 `ImChannelAdapter` 调用，断言命中片段集合一致；`doctor.sh` 覆盖 pgvector 扩展、ES 连通、ESL、mod_audio_fork、分机注册、模型探测与 440 Hz 环回；MVP 原有 `EslCommandTest` 与 ContextSmokeTest 用例全量保留。
- 回归范围：卡级改动按 AGENTS.md 影响面规则跑定向 + 影响面测试；G4 跑 `mvn test` 与 `mvn verify`。

## 7. 覆盖率方案

- 阈值：App ≥90%、Server ≥90%，整体行覆盖率，沿用 AGENTS.md 并扩展到新增包。
- 排除项与理由：网络与容器适配类 `EslGateway`、`AudioForkEndpoint`、`EmbeddingClient`、`EsHttpClient`、`ThirdPartyInvoker` 底层 HTTP 实现、`LocalExtensionProvider` 的 ESL 下发部分，依赖真实 ESL、ES、PostgreSQL 与供应商端点，由容器级联调与契约测试覆盖；排除项写入 `pom.xml` JaCoCo 配置并评审。
- 不得排除：RRF 融合、双路租户过滤、超时降级、双写与索引重建、Agent 工具循环、脱敏器、指标汇总。

## 8. 风险与回滚

| 风险 | 影响 | 缓解 |
|---|---|---|
| 双写短时不一致 | ES 命中与 PG 事实源短暂偏差 | PG 为唯一事实源，`es_synced=false` 标记与 `reindex` 补偿 |
| 双路过滤遗漏 | 跨租户知识片段泄露 | 两路过滤生成器单测 + 跨租户验收 + 包依赖门禁 |
| IK 与 ES 版本漂移 | 自定义镜像启动失败 | `.env` 锁 `STACK_VERSION`，Dockerfile 用同一变量拼装插件 URL；doctor 探测分词结果 |
| 向量维度锁定 1024 | 换 Embedding 模型需重建向量列 | 维度常量集中在配置类，`V3` 迁移提供重建路径；供应商端点可配置 |
| 单机资源竞争 | ES 或 PG OOM 影响实时通话 | 容器级内存限制、ES Xms=Xmx、PG `shared_buffers` 25%、OS 页缓存余量、250 ms 检索硬超时 |
| 无外部模型凭证 | 知识检索与 AI 对话不可用 | Embedding 降级为 ES 单路，模型不可达播报兜底文案并留档 |

回滚：Flyway 不执行自动 down。保留已归档 MVP 的 compose 与镜像 tag，回滚时停止四容器、用归档 mysql compose 与对应 jar 重建，回放归档验收证据；若仅检索链路异常，可关闭 RAG 开关退回基础 ASR→LLM→TTS 闭环，无需回滚数据库。

## 9. 迁移与发布

1. 分包重构、租户与 Flyway PG 迁移、指标与第三方日志装饰器落地，验收 `mvn verify` 与本地分机闭环。
2. 混合检索底座与统一契约落地，验收双路召回、RRF、降级矩阵、跨渠道契约测试与 `reindex`。
3. 渠道无关 AI 内核与语音适配、控制台查询页落地，验收工具循环、挂机分析与端到端外呼。
4. 四容器离线镜像、doctor 自检、私有化单租户初始化脚本落地，执行 G4 全量门禁与容器级联调。

## Approval

```text
gate    : G1
status  : accepted
by      : 用户
channel : 对话
at      : 2027-01-01
quote   : 1，qwen3.7-text-embedding-flash 2，选网上最佳实践 3，按照经验给出合理的默认值 4，按照最小适配 5，Flyway 6，选网上最佳实践
scope   : 回答 G1 全部 6 项 Open Questions，视同确认 proposal 与 8 个 delta spec

gate    : G2
status  : submitted
by      : none
channel : 对话
at      : 2027-01-01
quote   : 同上六项参数答复
scope   : 提交 design.md；不含 tasks、卡与代码，待用户确认后进入 G3
```
