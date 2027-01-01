# G4 证据 — 2027-01-01-saas-ai-platform

## 1. 环境与证据基线

| 字段 | 值 |
|---|---|
| 分支 | `feat/2027-01-01-saas-ai-platform` |
| 基线提交 | `3532f5e`（T11 完成），T12 修改：pom.xml 排除路径修正、`HybridRetriever` 阶段一并行召回修复、6 个新增纯逻辑测试类、`ThirdPartyInvokerTest` 扩展 |
| 环境指纹 | JDK 17.0.10 / Maven 3.9.6 / Docker CLI 29.9.3（Docker 守护进程未连接）/ H2 2.x PostgreSQL 兼容模式测试库 |
| 测试输入排除路径 | README.md、AGENTS.md、openspec/**、scripts/**、freeswitch/**；未声明按空集 |
| 证据复用 | 无跨 tree 复用；本轮 G4 全量命令实跑 |
| 最终交付 tree / SHA256 | 见 G4.5 交付记录（干净树复跑后填写） |

## 2. 门禁命令与关键输出

| 命令 | 退出码 | 关键输出 |
|---|---|---|
| `mvn -q verify` | 0 | `Tests run: 151, Failures: 0, Errors: 0, Skipped: 0`（41 个测试套件） |
| JaCoCo `target/site/jacoco/jacoco.csv` | 0 | 整体行覆盖率 **92.20%**（2341/2539），排除了 6 个经批准的网络 I/O 适配器 |
| `python dev_loop_lint.py --root . --dupes` | 0 | `lint: clean`（零 block、零重复段落） |
| `bash -n scripts/doctor.sh scripts/private-init.sh` | 0 | 两个交付脚本语法通过 |
| `docker compose config --quiet` | 0 | 四容器编排配置语法通过（无需守护进程） |
| `mvn -q -Dtest=ContextSmokeTest test` | 0 | Spring 上下文与 H2/MyBatis-Plus 冒烟通过 |

## 3. 覆盖率明细（JaCoCo 行覆盖）

排除项经评审写入 `pom.xml`：仅 `SmartCallCenterApplication`、`EslHealthIndicator`、`EslGateway`、`media.AudioForkEndpoint`、`ai.voice.WsAsrClient`、`ai.voice.WsTtsClient` 六类网络/容器 I/O 适配器（T4 分包迁移后已同步路径）；RRF 融合、双路租户过滤、250 ms 降级、PG/ES 双写与索引重建、Agent 工具循环、异步脱敏日志均**在统计范围内**。

| 包 | 行覆盖率 | 覆盖/总行 |
|---|---:|---:|
| `com.smartcallcenter.ai` | 100.0% | 39/39 |
| `com.smartcallcenter.ai.channel` | 100.0% | 16/16 |
| `com.smartcallcenter.ai.core` | 90.8% | 286/315 |
| `com.smartcallcenter.ai.tool` | 94.6% | 35/37 |
| `com.smartcallcenter.ai.voice` | 88.2% | 45/51 |
| `com.smartcallcenter.call` | 89.8% | 450/501 |
| `com.smartcallcenter.common` | 100.0% | 8/8 |
| `com.smartcallcenter.config` | 94.7% | 125/132 |
| `com.smartcallcenter.fs` | 95.9% | 139/145 |
| `com.smartcallcenter.integration` | 90.1% | 164/182 |
| `com.smartcallcenter.knowledge` | 89.1% | 386/433 |
| `com.smartcallcenter.knowledge.api` | 93.8% | 30/32 |
| `com.smartcallcenter.media` | 91.9% | 57/62 |
| `com.smartcallcenter.metrics` | 93.8% | 136/145 |
| `com.smartcallcenter.policy` | 100.0% | 5/5 |
| `com.smartcallcenter.security` | 93.2% | 68/73 |
| `com.smartcallcenter.store.config` | 100.0% | 10/10 |
| `com.smartcallcenter.store.entity` | 97.1% | 101/104 |
| `com.smartcallcenter.store.service` | 100.0% | 49/49 |
| `com.smartcallcenter.tenant` | 86.7% | 13/15 |
| `com.smartcallcenter.trunk` | 100.0% | 11/11 |
| `com.smartcallcenter.web` | 96.6% | 168/174 |

说明：项目为单 Maven 模块（无独立 server 子模块）；`fs` 包（95.9%）对应原 Server 纯函数与协议解析统计范围，App 全包合并口径 92.20% ≥ 90%。

## 4. 契约逐字段对齐

### 4.1 统一检索契约（`KnowledgeRetriever` / `/api/v1/retrieval`）

| 字段 | 请求 `RetrievalRequest` | 响应 `RetrievalResponse` | 对齐证据 |
|---|---|---|---|
| `tenantId` | `Long`；`RetrievalRequestNormalizer` 以 `TenantContext.get()` 强制覆盖，不一致抛 `TenantMismatchException` → 403 `TENANT_MISMATCH` | — | `RetrievalContractTest.tenantMismatchIsRejectedBeforeRetrieval` |
| `channel` | `VOICE` / `IM` / `API`，仅统计/日志用途，不参与检索分支 | — | `RetrievalContractTest.voiceAndImProduceIdenticalHitsUnderOneContract` |
| `query` / `sessionId` / `filters` / `topK` / `timeoutMs` / `traceId` | `topK` 1–8、`timeoutMs` 50–250 归一化 | — | `RetrievalRequestNormalizer` + `RetrievalContractTest` |
| `hits` | — | `List<Hit(chunkId, docId, content, score, source, metadata)>`；`chunk_id` 与 ES/PG 主键一致 | `RrfFuserTest`、`EsBm25Search` |
| `degraded` / `degradeReason` | — | 降级矩阵 `ES_TIMEOUT`/`EMBEDDING_UNAVAILABLE`/`PG_ERROR`/`ALL_ARMS_FAILED`/`DEADLINE_EXCEEDED` | `HybridRetrieverTest`（5/5） |
| `latencyMs` / `traceId` / `indexVersion` | — | 总硬超时 ≤250 ms；`traceId` 贯穿 turns/metrics/第三方日志 | `HybridRetrieverTest`、`ThirdPartyInvokerTest` |

### 4.2 语音与 IM 渠道等价性

`VoiceChannelAdapter.fromUtterance` 与 `ImChannelAdapter` 构造等价 `RetrievalRequest`，`RetrievalContractTest.voiceAndImProduceIdenticalHitsUnderOneContract` 断言两侧 `hits()` 集合一致且 `channel` 分别为 `VOICE` / `IM`；`ai.core` 静态边界扫描（`ArchitectureBoundaryTest`）确认无 `call` / `media` / `ai.voice` / `ai.channel` / `store.entity` / `web` 反向依赖。

### 4.3 媒体与持久化契约

- `/audio/{callId}`：8 kHz s16le mono、20 ms（320 B）PCM、`audio.drachtio.org` 子协议；`p0_loopback_check.py` 440 Hz 检出为容器级联调项（本环境未覆盖，见 §6）。
- Flyway V1–V4：全业务表 `tenant_id` 隔离；`knowledge_chunk.embedding vector(1024)` + HNSW `m=16 / ef_construction=64 / ef_search=40`；`SET LOCAL hnsw.ef_search = 40`；ES `ik_max_word` 入库 / `ik_smart` 查询。

## 5. 一卡一 commit 链

| 卡 | commit | 一句话 |
|---|---|---|
| G1–G3 | `f53d513` | 规格方案与 12 张任务卡 |
| T1 | `01ecc06` | 切换 PostgreSQL 与 Flyway 底座 |
| T2 | `05c141f` | 多租户上下文与持久化隔离 |
| T3 | `4dd5044` | 第三方调用日志与指标采集底座 |
| T4 | `0dcf06a` | 四层分包边界与线路策略插槽收敛 |
| T5 | `07b0a79` | 统一检索契约与 IM 最小适配器 |
| T6 | `aaf4882` | 知识文档切片入库与 PG/ES 双写 |
| T7 | `4f14516` | pgvector 与 ES 混合检索及 RRF 降级 |
| T8 | `a93edce` | 渠道无关 AI 内核与 Agent 工具循环 |
| T9 | `16f2d48` | 语音渠道接入内核与挂机分析 |
| T10 | `0beef52` | 控制台查询页与脱敏 CSV 导出 |
| T11 | `3532f5e` | 四容器部署、IK 镜像与私有化交付 |
| T12 | `ffbafe5` | G4 全量门禁与证据收口 |

## 6. 未覆盖项与后续动作

1. **容器级联调未执行**：本机 Docker 守护进程不可用（`npipe:////./pipe/dockerDesktopLinuxEngine`）。真实 PostgreSQL + pgvector 扩展、Flyway V1–V4 实库迁移、ES 8.19.27 + IK `_analyze`、四容器 `doctor.sh` 全项与 440 Hz 环回需在具备 Docker 的环境复跑；当前由 H2 PostgreSQL 模式、`schema-test.sql` 与 Mockito/契约测试替代。
2. **真实线路与计费不在本版范围**：仅保留 `TrunkProvider`、`CallPolicy`、`SessionStore` 插槽；不做计费，仅记录时长与指标。
3. **状态收口**：12 张卡在 `tasks.md` 中同步为 `in_review`（`done` 仅用户可置）；不 push、不打 tag、不部署生产。

## 7. G4.5 交付记录

```text
产物     : target/smart-call-center-0.1.0-SNAPSHOT.jar
版本/分支: dev @ dd6ebb6 merge(2027-01-01-saas-ai-platform): 合并已归档的 AI 平台化改动到 dev
API      : http://localhost:8080（docker compose up -d --build 后）
           /api/v1/knowledge/docs、/api/v1/retrieval、/api/v1/im/chat、
           /api/v1/telemetry/**、/api/calls/**、/api/config、/api/health/doctor
HEALTH   : /actuator/health + /api/health/doctor（postgres、eslConnected、modelConfigured、aiMode）；
           bash scripts/doctor.sh 覆盖 pgvector、ES/IK、ESL、mod_audio_fork、模型探测与 440 Hz 环回
SIZE     : 35273979 bytes
SHA256   : d3c3420d82c0f1c7df5f79079df203bb9a6d33914ea66351f6155b31a69be9d6
签名     : 不适用（Spring Boot 可执行 jar，无代码签名）
构建时间 : 2027-01-01T13:29:36+08:00
构建命令 : mvn package -DskipTests
TREE     : 2111ad2ae984469ac20f3d14362a2a2855b3b780 (merge commit HEAD^{tree})
复用     : 复用 G4 tree d0155c4db998a6571c3975643f83bbf53c985a93 的全量 mvn -q verify
           （2027-01-01 13:06，151 测试、92.20% 行覆盖、lint clean），env e6b82aa044d13d95；
           evidence_reuse.py merge-check 判定 reusable（差异只在归档文档路径）；
           合并后 mvn -q test-compile、ContextSmokeTest 与 dev_loop_lint.py --dupes 均通过
未覆盖   : 本机 Docker 守护进程未运行，四容器级联调（真实 PostgreSQL/pgvector + Flyway、
           ES 8.19.27/IK 分词、doctor.sh 全项、440 Hz 环回）未实测；
           在具备 Docker 的环境执行：bash scripts/doctor.sh && bash scripts/private-init.sh
归档说明 : openspec archive 在 Windows 上整目录 rename 遇 EBUSY，改用逐文件 git mv
           归档至 openspec/changes/archive/2027-01-01-saas-ai-platform（--skip-specs，
           8 份 delta spec 采用 SHALL/WHEN-THEN 格式，未生成 openspec/specs 主规格）
```

## 8. 四容器联调实测与缺陷修复（2027-01-01 14:43）

本机 Docker 29.9.3 守护进程就绪后，按 `bash scripts/private-init.sh` → `bash scripts/doctor.sh` 从零实测 postgres(pgvector:pg17) / elasticsearch(8.19.27 + 同版本 IK) / freeswitch(1.10.12 + mod_audio_fork) / app 四容器，发现并修复下列真实环境缺陷；G4.5 原「未覆盖」容器联调项至此补齐：

| # | 现象 | 根因 | 修复 |
|---|---|---|---|
| 1 | app 复用旧 MySQL 镜像，报 `UnknownHostException: mysql` | `private-init.sh` 无离线 tar 时未传 `--build` | 非离线模式默认 `--build`，离线模式保持 `--no-build` |
| 2 | ES 绑定 `127.0.0.1:9200` 失败 | Windows/WSL 保留端口段 9190–9289 | ES 不暴露宿主机端口，`doctor.sh` 经 `docker compose exec -T elasticsearch` 自检 |
| 3 | Flyway 未执行，报 `relation "app_config" does not exist` | Boot 4.2 将 Flyway 自动配置拆至 `spring-boot-starter-flyway`；且 `AiClientFactory` 构造器抢在迁移前读库 | `pom.xml` 新增 `spring-boot-starter-flyway`；移除 `AiClientFactory` 构造器中的 `refresh()`（访问器已按需刷新） |
| 4 | V1 `ON CONFLICT (config_key)` 报错 | T2 将 `app_config` 主键改为 `(tenant_id, config_key)` 后冲突目标未同步 | 改为 `ON CONFLICT (tenant_id, config_key)` |
| 5 | PG 驱动拒绝 `TIMESTAMPTZ → LocalDateTime` | 实体统一使用 `LocalDateTime`，DDL 用带时区类型 | V1–V4 全部改为 `TIMESTAMP` |
| 6 | 切片写入报 `column "embedding" is of type vector but expression is of type character varying` | pgvector 字面量以 VARCHAR 参数提交 | JDBC URL 加 `?stringtype=unspecified` |
| 7 | ES 首次建索引 132 ms、检索 131–176 ms 超时 | 管理/写入操作复用检索 120 ms 预算，单节点冷启动偏紧 | `EsIndexClient` 管理操作独立 5 s 超时；ES 查询超时与阶段预算调整为 200/150/100 ms（总硬 deadline 仍 250 ms）；`private-init.sh` 增加 3 次检索预热 |
| 8 | 首次 doctor 440 Hz 环回偶发静音 | ESL 订阅/首次 audio_fork 尚未就绪 | `doctor.sh` 环回最多重试 2 次 |

实测结果：

- `bash scripts/private-init.sh` → exit 0：`1|默认租户`；初始知识文档 `docId=1 version=1 chunkCount=1 duplicate=false esSynced=true`；`retrieval warmup: OK`；`private init complete: tenant=1 mode=private`；重复执行幂等。
- `bash scripts/doctor.sh` → exit 0：`/actuator/health` UP；`/api/health/doctor` `postgres=OK`、`eslConnected=true`、`audioProtocol=binary`；pgvector 扩展 OK、Flyway 4 条迁移成功；ES `status=green`、`analysis-ik`、`ik_smart` 分词 OK；`mod_audio_fork: OK`；440 Hz 环回 `register_status=200 / invite_status=200 / rtp_packets=147 / rms=2520.0 / tone_detected=true / passed=true`。
- 统一检索与 IM：`/api/v1/retrieval` 命中知识片段 `chunkId=1 source=ES latencyMs=82`，无可用 Embedding 凭证时按设计降级 `EMBEDDING_TIMEOUT`；`/api/v1/im/chat` 返回相同知识片段，验证多渠道共用检索契约。
- 门禁复跑：`mvn -q verify` 151 测试 0 失败 / 0 错误 / 0 跳过，行覆盖 92.20%（2340/2538）；`dev_loop_lint.py --root . --dupes` clean；`bash -n` 通过。
- 最新产物：`target/smart-call-center-0.1.0-SNAPSHOT.jar`，35351204 bytes，SHA256 `10ed3013007f69fa158c081ec214efe9b6195473c9103a35aac4cbd1c8e726d6`。
