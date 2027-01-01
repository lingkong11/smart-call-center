# AGENTS.md — Smart Call Center

> 本文件是该仓库唯一通用流程文档；通用判断见 `develop-loop-skill`，`openspec/` 只放规格与变更。

## 1. 项目画像

| 字段 | 值 |
|---|---|
| 项目名 | Smart Call Center（最小 MVP） |
| 主仓库根 | E:/workspace/smart-call-center |
| 关联仓库 | 无 |
| change 根 | openspec/changes |
| 看板 / 任务系统 | openspec/changes/mvp-landing/tasks.md + 各 cards/T*.md |
| 集成分支 | dev |
| 特性分支 | feat/mvp-landing |
| 交付物路径 | target/smart-call-center-0.1.0-SNAPSHOT.jar |
| 部署形态 | 单机四容器：postgres(pgvector) / elasticsearch(8.19.27+IK) / freeswitch / app；8C16G 基线 |
| 文档根 | README.md + openspec/changes |

## 2. 命令

| 用途 | 命令 | 备注 |
|---|---|---|
| 静态分析 | `mvn -q test-compile` | 编译与注解处理 |
| Lint | `python /e/workspace/oh-my-skills/develop-loop-skill/scripts/dev_loop_lint.py --root . --staged` | 零 block；收口加 `--dupes` |
| 证据复用 | `python /e/workspace/oh-my-skills/develop-loop-skill/scripts/evidence_reuse.py check --tested <tree> --env <env> --root .` | 只做决策；记录 tree/env/reused-from |
| 定向测试 | `mvn -q -Dtest=<TestClass> test` | 卡级只跑本卡与影响面测试类 |
| 全量测试 | `mvn test` | G4 收口执行 |
| 覆盖率 | `mvn -q verify` | JaCoCo 报告 target/site/jacoco/index.html |
| 构建 | `mvn package -DskipTests` | 唯一入口；jar 产物校验 |
| 冒烟 | `bash scripts/doctor.sh` | pgvector / ES+IK / ESL / mod_audio_fork / 分机注册 / 模型探测 / 440 Hz 环回 |
| 私有化初始化 | `bash scripts/private-init.sh [offline-images-dir]` | 离线镜像加载 + 固定单租户 + 初始知识文档 |

## 3. 覆盖率（每模块各自统计）

| 模块 | 阈值 | 统计范围 | 排除项 |
|---|---|---|---|
| App | ≥90% | com.smartcallcenter.call, .media, .ai, .knowledge, .integration, .metrics, .trunk, .policy, .tenant, .security, .store, .web | SmartCallCenterApplication、EslHealthIndicator、ai.voice.WsAsrClient、ai.voice.WsTtsClient、knowledge.EsIndexClient、knowledge.EmbeddingClient |
| Server | ≥90% | com.smartcallcenter.fs（纯函数与协议解析） | EslGateway 网络适配、AudioForkEndpoint 容器回调 |

- 口径：整体行覆盖率；diff 仅补充参考。
- 排除项写进 pom.xml JaCoCo 配置并评审：网络 I/O 适配器依赖真实 ESL / WebSocket / ES / 模型服务端，由容器级联调与契约测试覆盖；纯逻辑（RRF、租户过滤、降级、双写、Agent 循环）必须在统计范围内。
- 卡级：改动文件行覆盖软检查（≥90%），不跑全局。
- G4 / CI：全量 + 每模块硬门禁。

## 4. 门禁与审批

- G1 需求（proposal + specs）→ 用户确认。
- G2 方案（design）→ 用户确认。
- G3 计划（tasks + 卡）→ 用户确认。
- G4 完成：全量测试 + 每模块覆盖率 + analyze + 契约对齐 + 红账本清零 + 证据（含 tree/环境）。
- G4.5 落地：归档 → 提交 → 本地 `merge --no-ff` 到集成分支 → 树校验/复跑 → 唯一入口构建 → 交付记录。
- G5 发布：用户明确确认；AI 不执行生产发布。

审批按语义判断，记录 `gate / by / channel / at / quote / scope`：

- A 级（G1–G3、L0/L1）：看到产物明确接受即可。
- B 级（归档、合并、构建）：语义接受且指向动作。
- C 级（push、PR merge、tag、生产发布、破坏性数据）：必须明确具体确认。

## 5. 任务与提交

- 卡字段：Change / Spec / 目标 / 范围 / 不做 / 关键文件 / 验证命令（带范围限定）/ 全量理由 / DoD / 依赖 / 卡 id。
- 状态：`backlog` → `todo`（G3）→ `in_progress`（认领）→ `in_review` → `done`（仅用户）。
- 一卡一 commit：`<type>(<change-id>): T<n> <一句话>`；只 add 本卡文件。
- 卡级只跑定向 + 影响面；G4 跑全量。

## 6. 测试策略

- 卡级：新增或修改行为的单测必须更新；跑定向 + 影响面。
- 影响面：隔离模块→本模块；共享模块→本模块+调用方；契约→两端 smoke+消费方；迁移/配置→全量。
- G4：全量测试 + 每模块覆盖率 + 全量 analyze。
- 测试输入排除路径：README.md、AGENTS.md、openspec/**、scripts/**、freeswitch/**；未声明按空集。
- 环境指纹：JDK 17.0.10、Maven 3.9.6、Docker 29.9.3、PostgreSQL 17 + pgvector、Elasticsearch 8.19.27 + 同版本 IK、FreeSWITCH 1.10 + hoyinli26/mod_audio_fork。
- 证据复用：同 tree + 同命令 + 同环境才可复用；卡级定向证据不能顶 G4 全量。
- 禁止：删/跳过测试、无断言测试、把逻辑挪进排除文件。

## 7. 契约边界

| 边界 | 内容 | 验证方式 |
|---|---|---|
| FreeSWITCH → Java | ESL 事件 CHANNEL_CREATE / CHANNEL_ANSWER / CHANNEL_HANGUP_COMPLETE / DTMF / mod_audio_fork::* | EslCommandTest + 容器级联调 |
| FreeSWITCH ⇄ Java | /audio/{callId} WS，8 kHz s16le mono 20 ms PCM，audio.drachtio.org 子协议 | p0_loopback_check.py 440 Hz 检出 |
| 页面 → Java | /api/calls/outbound、/api/calls/{id}/transfer、/api/calls/{id}/stream(SSE)、/api/config、/api/v1/knowledge/docs、/api/v1/retrieval、/api/v1/im/chat、/api/v1/telemetry/** | ContextSmokeTest + MockMvc |
| Java → PostgreSQL/pgvector | Flyway V1–V4；tenant / calls / turns / app_config / orders / knowledge_doc / knowledge_chunk / usage_events / third_party_call_log / call_metrics / call_insight，全业务表 tenant_id 行级隔离 | ContextSmokeTest + schema-test.sql + 单测断言 SQL |
| Java → Elasticsearch | 8.19.27 + IK（ik_max_word 入库 / ik_smart 查询），knowledge_chunk_v1 派生索引，250 ms 检索硬超时 | HybridRetrieverTest + doctor.sh _analyze |
| Java → 模型/Embedding | OpenAI 兼容 LLM、百炼 qwen3.7-text-embedding-flash（1024 维）与 ASR/TTS，统一经 ThirdPartyInvoker 脱敏留痕 | 单测 + doctor.sh 模型探测 |

## 8. 环境坑

| 现象 | 规避动作 |
|---|---|
| Windows Docker Desktop 大端口段拖死容器运行时 | RTP 端口收敛 10000-10064/udp |
| Debian 11 apt 源 404 | freeswitch/Dockerfile 启用 snapshot.debian.org |
| libwebsockets 3.2.3 与 4.0.20 ABI 混用 | 构建阶段清除旧头/库，统一 4.0.20，关闭 keepalive |
| ESL 认证按 IP:port 匹配 | EslGateway 先解析 freeswitch 主机名为 IP |
| Docker UDP NAT 改写源端口 | 在 FS 容器网络命名空间内执行环回脚本 |
| Boot 4 / Jackson 3 包迁移 | HealthIndicator 用 org.springframework.boot.health.contributor |
| ES 与 IK 版本漂移或离线重建丢插件 | elasticsearch-ik.dockerfile 用同一 STACK_VERSION 构建期 `--batch` 固化，随 `docker save` 交付；doctor 探测 `_cat/plugins` 与 `_analyze` |
| 单机内存竞争导致 ES 或 PG OOM | 四容器 mem_limit + ES `Xms=Xmx=1g` + PG `shared_buffers=512MB` + 检索 250 ms 硬超时；4C8G 按 `.env.example` 降档 |
| H2 测试模式 `value` 为保留字 | V2 遥测表指标列命名 `metric_value`，schema-test.sql 保持同名 |

## 9. 安全边界

- 不 push、不 merge PR、不打 tag、不部署生产、不把任务移到 `done`。
- 不读写密钥、`.env*`、keystore；不把 Secret 放进 prompt/卡/日志。
- 失败两次就停：`blocked` + 证据 + 需要谁做什么。

## 10. 工具指针

| 工具 | 入口 |
|---|---|
| develop-loop-skill | 读取本文件作为项目画像 |
| WorkBuddy / CodeBuddy | 本文件自动加载；不要创建 CODEBUDDY.md |
| Claude | CLAUDE.md → 指向本文件 |
| 其他 | 读本文件 + openspec/config.yaml |

## 11. 变更记录

- 本文件改动单独 commit，不混进功能 change。
