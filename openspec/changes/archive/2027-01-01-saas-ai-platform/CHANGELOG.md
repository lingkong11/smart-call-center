# Changelog — 2027-01-01-saas-ai-platform

本变更将 MVP 升级为单机可私有化部署的 AI 智能外呼平台，冻结本地分机呼叫链路与 PCM 契约，主线投入渠道无关 AI 内核、知识库混合检索与全链路可观测性。一卡一 commit，T1–T12 共 12 张任务卡。

## Added

- **多租户与持久化底座**：PostgreSQL 17 + pgvector + Flyway V1–V4；`TenantContext`、`TenantInterceptor`、`TenantLineInnerInterceptor` 全业务表行级 `tenant_id` 隔离；私有化固定单租户，SaaS 模式 `X-API-Key` 鉴权（T1、T2）。
- **全链路可观测**：`ThirdPartyInvoker` 统一装饰所有出进程调用，`Sanitizer` 脱敏密钥与手机号，`AsyncLogSink` 异步批量落库并在失败时降级本地文件；`usage_events` 按月分区、`call_metrics` 通话汇总、`call_insight` 挂机摘要/意图情绪/线索分级/质检建议（T3、T9）。
- **知识库与统一检索**：`KnowledgeRetriever` 渠道无关契约、`POST /api/v1/retrieval`、`POST /api/v1/im/chat`；文档切片、Embedding（`qwen3.7-text-embedding-flash` 1024 维）、PG 向量与 ES 8.19.27 + IK 双写；pgvector HNSW 与 ES BM25 并行召回、RRF `k=60`、250 ms 硬超时与降级矩阵（T5、T6、T7）。
- **AI 智能化**：`IntentParser`、`RetrievalAugmentor`、`AgentLoop` 工具循环（轮次/超时上限）、`ConversationEngine`、`InsightAnalyzer`；`AiClientFactory` 稳定 Bean 动态切换在线/离线模型，无凭证时确定性降级（T8、T9）。
- **控制台与私有化交付**：知识库上传/重建、遥测查询与脱敏 CSV 导出；四容器 Compose（postgres / elasticsearch / freeswitch / app）、构建期固化 IK 的 `elasticsearch-ik.dockerfile`、`scripts/private-init.sh` 离线镜像与单租户初始化；`scripts/doctor.sh` 覆盖 pgvector、ES/IK、ESL、mod_audio_fork、模型探测与 440 Hz 环回（T10、T11）。

## Changed

- **分包与插槽**：按 L1 表现 / L2 编排 / L3 服务 / L4 基础设施重排包边界；新增 `TrunkProvider` / `LocalExtensionProvider`、`CallPolicy` / `AllowAllPolicy`、`SessionStore`、`ToolExecutor`；核心零供应商实现依赖（T4）。
- **测试与门禁**：151 项测试全绿、JaCoCo 行覆盖率 92.20%（仅排除 6 类经批准的网络/容器 I/O 适配器）、`dev_loop_lint.py --dupes` 零 block（T12）。

## Non-goals / 保留边界

- 不接入运营商真实 SIP Trunk 与真实手机号（资质需客户 BYO）；默认 `LocalExtensionProvider` 本地分机闭环。
- 不做计费与出账，只记录通话时长与指标。
- 不引入 K8s、MQ、Redis、分析库；单 Java 进程保持会话权威。
- 不执行 push、不打 tag、不部署生产；卡状态 `done` 留给用户确认。
