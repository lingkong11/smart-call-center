# Proposal — 2027-01-01-saas-ai-platform

## Why

MVP 已在本地分机闭环跑通：8 kHz s16le / 20 ms PCM 契约、会话状态机、VAD 打断、转人工回切、MySQL 四表与同源控制台均有归档验收证据。但当前形态是单租户、全局配置、单进程内存会话，缺少指标汇总、第三方交互日志、知识库与多渠道接口，无法支撑多租户交付和 AI 业务问答。

个人独立开发者拿不到国内合规外呼号码与营销呼出资质，真实线路门槛属于商业边界，技术无法绕过。因此本 change 冻结 MVP 的本地分机链路，把真实线路做成可插拔口子，把主要投入放到多渠道复用的 AI 知识库与对话智能化，并将主库迁至 PostgreSQL、以 pgvector + Elasticsearch 混合检索支撑语义与关键词双路召回。

## Old Behavior Baseline

- 证据基线：`openspec/changes/archive/2027-01-01-mvp-landing/evidence.md` 记录已归档的 G4 全量测试、每模块 JaCoCo ≥90%、容器级联调与 440 Hz 环回验证。
- 旧行为：单租户全局配置、单进程内存会话、1001/1002/1000 本地分机闭环；MySQL 8.0 四表；无知识库、无通话级指标汇总、无第三方调用日志；模型不可达时播报兜底文案并留档。
- 兼容与迁移：音频契约、状态机迁移、打断与转人工语义、现有页面与 API 路径维持不变；数据库从 MySQL 8.0 迁至 PostgreSQL（含 pgvector 扩展），MVP 仅有演示数据，采用一次性重建而非在线双写迁移；新增能力使用版本化接口路径，不影响既有调用方。

## What Changes

- P1 分包重构与多租户：四层单向依赖；租户级配置与话术版本；共享库 tenant_id 行级隔离，私有化交付初始化为单租户；全表指标埋点与第三方调用日志从第一批外部调用即生效。
- P1 数据库与检索底座：MySQL → PostgreSQL（pgvector 扩展），新增 Elasticsearch 容器；文档切片双写、pgvector 向量召回与 ES 关键词召回经 RRF 融合；PostgreSQL 为唯一事实源，ES 为可重建派生索引。
- P1 渠道无关知识契约：定义统一检索请求/响应、增强编排、知识库管理 API 与渠道适配边界，语音与 IM 共用同一内核接口。
- P2 渠道无关 AI 内核：混合检索增强、意图与槽位抽取、阶段化对话目标、工具调用 Agent 决策循环、挂机后摘要与线索分级；在线环节带硬超时与退回基础闭环的降级语义。
- P2 语音渠道适配与控制台：MVP 链路接入统一内核并新增指标、日志、知识库、通话分析的可视查询与 CSV 导出。
- P2 IM 渠道验证：提供最小文本适配器或跨渠道契约测试，证明内核对语音与 IM 产出一致的检索行为。
- P3 交付收口：单机四容器 Compose、离线镜像、doctor 自检扩展与私有化初始化；真实线路相关插槽保留接口和默认实现。

## Non-goals

- 不接运营商 SIP Trunk，不拨打真实手机号，不申请号码与呼叫中心资质；只保留可插拔接口与本地分机默认实现。
- 不做计费规则、估价、出账、支付与发票；只记录通话时长、轮次、链路质量与第三方指标流水。
- 不引入 K8s、消息队列、ACD 坐席工作台、完全离线本地模型、多区域部署、合规审计模块。
- 本版不实现完整 IM 会话产品，IM 仅用于验证渠道无关接口契约。

## Capabilities

### New

- `multi-tenancy`：租户逻辑隔离、租户级配置与话术版本、单租户私有化初始化形态。
- `extension-points`：真实线路与呼前策略的可插拔插槽，以及插槽可替换的验收标准。
- `knowledge-rag`：文档入库、混合检索、RRF 融合、统一检索契约、租户级知识库隔离与索引重建。
- `ai-agent`：渠道无关的工具调用循环、意图槽位、阶段目标与挂机后智能分析。
- `metrics-integration`：通话级与轮次级指标采集、第三方交互日志全覆盖、脱敏与异步落库、查询与导出。
- `postgres-migration`：PostgreSQL 与 pgvector 替换 MySQL、ES 派生索引、迁移与回滚口径。
- `delivery-ops`：四容器单机部署、离线镜像、自检与私有化初始化验收。

### Modified

- `call-core`：保留 MVP 呼入/呼出、状态机、打断、转人工、兜底与静默超时行为，新增统一内核与指标埋点接入，会话权威仍在单进程。

## Acceptance

| # | WHEN | THEN |
|---|---|---|
| 1 | 租户 A 创建知识库并检索，租户 B 用相同关键词检索 | B 得不到 A 的任何片段；两路召回与融合结果均通过 tenant_id 过滤 |
| 2 | 上传 txt/md 文档后立即检索其内容 | pgvector 与 ES 双路均命中该文档切片，响应带版本号与命中片段来源 |
| 3 | ES 索引缺失后执行重建并再次检索 | 从 PostgreSQL 重建索引成功，检索结果与重建前一致 |
| 4 | 检索耗时超过硬超时阈值或单路召回失败 | 在阈值内返回另一路结果或纯 LLM 结果，响应标明降级原因，通话不中断 |
| 5 | 语音渠道与 IM 渠道提交等价检索请求 | 两渠道命中同一契约下的片段集合，内核不出现渠道特有类型 |
| 6 | 本地分机呼入 1000 或页面外呼 1001 | 沿用 MVP 音频契约与状态机跑通调用，SSE 事件有序，通话记录落库 |
| 7 | 通话中 ASR 文本触发知识问答与工具调用 | 检索增强后生成回复，工具执行结果回填上下文，循环受轮次上限与超时约束 |
| 8 | SPEAKING 期间用户起话打断 | killAudio、清队列、取消 TTS 流三步生效，turns 记 barge_in=1 |
| 9 | 通话挂机 | call_metrics 汇总时长与打断/兜底/工具/检索次数，异步生成摘要与线索分级 |
| 10 | 任一第三方模型或线路交互发生 | third_party_call_log 记录请求摘要、耗时、状态与 trace_id，不记录密钥与明文手机号 |
| 11 | 模型地址不可达 | 播报兜底文案并留档，不抛未捕获异常；指标与日志记录失败原因 |
| 12 | 替换真实线路 Provider 实现并启用新 CallPolicy | call、media、ai 三个核心包零代码改动，仅新增实现与配置 |
| 13 | 启动 PostgreSQL + ES + FreeSWITCH + app 四容器并执行 doctor | 健康检查全绿，440 Hz 环回检出通过，端到端外呼与知识检索可用 |

## Impact

- 代码：现有 `config` / `call` / `ai` / `media` / `fs` / `store` / `web` 分包重构；新增 `tenant`、`knowledge`、`metrics`、`integration`、`policy`、`trunk`、`ai.core`、`ai.voice`、`ai.channel`；现有单测与上下文冒烟需同步扩展。
- 数据：四张旧表 DDL 改写为 PostgreSQL 方言并全表加 tenant_id；新增知识文档、切片向量、通话指标、第三方调用日志、通话分析等表；ES 建立带 tenant_id 过滤的派生索引。
- 契约：音频 8 kHz s16le / 20 ms、ESL 事件、页面既有 REST/SSE 路径不变；新增 /api/v1 知识检索与管理接口，数据库由 MySQL 改为 PostgreSQL 并写入 AGENTS.md 契约边界表。
- 文档：AGENTS.md 环境指纹、契约边界与覆盖率排除项需同步修订；README 补充单机四容器启动与私有化初始化说明。
- 风险：双写短时不一致（以 PG 重建兜底）；ES 中文分词与 pgvector 维度绑定 Embedding 模型；双路租户过滤遗漏会造成越权；四容器单机资源占用上升。

## Open Questions

- Embedding 模型与向量维度 N 选定后，pgvector 列定义与重建策略随之锁定，需先定供应商。
- ES 中文分词插件方案与离线镜像打包方式需在方案阶段确定。
- RRF 融合参数、HNSW 索引参数与检索硬超时阈值需在方案阶段给出默认值。
- IM 渠道本版交付最小适配器还是仅交付跨渠道契约测试。
- DDL 迁移采用 Flyway 还是版本化 SQL 脚本。
- 单机 ES 堆上限与 PostgreSQL 缓冲配置是否影响 ≤10 并发目标。

## Approval

```text
gate    : G1
status  : submitted
by      : none
channel : 对话
at      : 2027-01-01
quote   : 开始开发，按 G1 出 proposal 和 specs
scope   : 提交 proposal.md 与 specs/ 下 8 个 delta spec；不含 design、tasks 与代码
```
