<div align="center">

# Smart Call Center

**基于 Java 17 + Spring Boot 4 + FreeSWITCH + PostgreSQL/pgvector + Elasticsearch 的单机可私有化部署 AI 智能外呼平台：ESL 控制面、WebSocket 双向 PCM 媒体面、单进程会话权威，渠道无关 AI 内核与知识库混合检索。**

![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6DB33F?logo=springboot&logoColor=white)
![MyBatis--Plus](https://img.shields.io/badge/MyBatis--Plus-3.5-5477A4)
![FreeSWITCH](https://img.shields.io/badge/FreeSWITCH-1.10%20%2B%20mod_audio_fork-2A7DB5)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-pgvector-336791?logo=postgresql&logoColor=white)
![Elasticsearch](https://img.shields.io/badge/Elasticsearch-8.19%20%2B%20IK-005571?logo=elasticsearch&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-yellow.svg)

[核心亮点](#项目定位与核心亮点) · [系统架构](#系统架构) · [快速开始](#快速开始) · [配置说明](#配置说明) · [流程验收](#端到端流程验收) · [排障 FAQ](#排障-faq) · [路线图](#路线图)

</div>

> **一句话价值**：4 个 Docker 容器承载真实 SIP 呼入与 API 外呼的 AI 语音对话——支持实时插话打断、RAG 混合检索增强、Agent 工具调用、转人工后带上下文回切、挂机摘要与质检建议、第三方调用脱敏日志与 CSV 导出，并提供同源操作与配置页面。

> **范围边界**：本版不接入运营商真实线路，呼叫在 FreeSWITCH 本地分机 `1001` / `1002` 之间闭环；呼入与外呼均为真实 SIP 信令与 RTP 媒体，只是不落地到手机号或 PSTN。架构通过 `TrunkProvider`、`CallPolicy`、`SessionStore` 预留真实线路插槽，接真线时 `call` / `media` / `ai` 核心零改动。不做计费，仅记录时长与指标。

> **实现进度**：P0–P4 与 SaaS/AI 平台阶段全部落地。PostgreSQL(pgvector) + Flyway、多租户行级隔离、ES 8.19.27 + IK 混合检索与 RRF 降级、统一检索契约与 IM 最小适配、渠道无关 AI 内核与 Agent 工具循环、挂机分析与指标流水、第三方调用脱敏日志、控制台查询与 CSV 导出、四容器 Compose 与私有化初始化脚本均已实现。

---

## 目录

- [项目定位与核心亮点](#项目定位与核心亮点)
- [系统架构](#系统架构)
  - [总体数据流](#总体数据流)
  - [呼入流程时序](#呼入流程时序)
  - [外呼流程时序](#外呼流程时序)
  - [会话状态机](#会话状态机)
  - [主流程到实现映射](#主流程到实现映射)
  - [关键设计取舍](#关键设计取舍)
- [技术选型](#技术选型)
- [数据模型](#数据模型)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
  - [环境变量](#环境变量)
  - [页面配置项](#页面配置项)
  - [音频契约](#音频契约)
- [端到端流程验收](#端到端流程验收)
- [API 概览](#api-概览)
- [项目结构](#项目结构)
- [可用性设计](#可用性设计)
- [排障 FAQ](#排障-faq)
- [路线图](#路线图)
- [参与贡献](#参与贡献)
- [许可](#许可)

---

## 项目定位与核心亮点

把大模型接入真实电话网，常见链路是「FreeSWITCH → RTP 转发 → 多个语音微服务 → Redis 共享会话 → 独立前端」，进程多、状态分散，打断延迟与上下文回切难以保证。

本项目收敛为**单机四容器 AI 平台**：**只保留真实呼入与外呼所必需组件**，在本地分机闭环中用 `mod_audio_fork` 打通双向音频，用一个 Spring Boot 应用收拢会话状态、AI 内核与业务闭环；PostgreSQL + pgvector 作唯一事实源，Elasticsearch 作可重建的关键词派生索引；不接运营商线路，也不引入 K8s、MQ、Redis、坐席工作台等外围系统。

- **单进程会话权威** — `CallSession` 状态机与 `messages` 上下文只存在于 Java 内存；控制面（ESL 8021）与媒体面（`mod_audio_fork` WebSocket）分离，转人工回切直接复用原会话，无需 Redis 或跨语言协议。
- **L16 PCM 双向直通** — 8 kHz / 16-bit / 20 ms（320 字节）音频帧以二进制 WS 收发，无转码损耗、无 RTP 转发层。
- **零残留实时打断** — RMS VAD 检测起话后，同时下发 `killAudio` / `stop_play`、清空 Java 播放队列并取消 TTS 流，阻断旧话术尾音。
- **渠道无关 AI 内核** — `ai.core` 串联意图/槽位解析、RAG 检索增强与 Agent 工具循环；语音与 IM 共用 `KnowledgeRetriever` 契约，250 ms 检索硬超时与降级矩阵保证在线智能异常时退回基础闭环。
- **PG + ES 混合检索** — `qwen3.7-text-embedding-flash` 1024 维向量经 pgvector HNSW 召回，ES 8.19.27 + IK 做 BM25 召回，RRF `k=60` 融合，双路强制 `tenant_id` 过滤。
- **工具调用直连 PostgreSQL** — OpenAI 兼容 `tools` schema + `ToolRegistry.query_order()` 查询业务订单表，回填 `messages` 后继续生成，无需额外订单服务。
- **全链路留档与智能分析** — `calls` / `turns` / `call_metrics` / `usage_events` / `third_party_call_log` / `call_insight` 记录角色、指标、脱敏第三方调用与挂机摘要、意图情绪标签、线索分级与质检建议；同源页面支持知识库管理、检索、日志查询与 CSV 导出。

---

## 系统架构

### 总体数据流

呼入（`1001` → `1000`）与外呼（`originate user/1001`）都在 FreeSWITCH 本地分机闭环，不经过运营商网关；其余控制面、媒体面、模型、混合检索与持久化链路均为真实实现。

```mermaid
flowchart LR
  Phone["本地软电话 1001 / 1002"]
  subgraph FS["freeswitch 容器"]
    FSW["FreeSWITCH 1.10"]
    MAF["mod_audio_fork"]
    FSW --- MAF
  end
  subgraph APP["app 容器 · Java 单应用"]
    ESL["EslGateway<br/>ESL Inbound"]
    WS["AudioForkEndpoint<br/>/audio/{callId}"]
    SM["CallSession 状态机<br/>SessionRegistry"]
    AI["ai.core 渠道无关内核<br/>RAG / Agent / Insight"]
    VOICE["ai.voice + media<br/>Asr / Tts / BargeInVad"]
    WEB["web / security<br/>REST + SSE + 静态页"]
    ESL --> SM
    WS --> SM
    SM --> VOICE
    SM --> AI
    SM --> WEB
  end
  PG[("postgres 容器<br/>pgvector · Flyway<br/>calls / turns / knowledge_chunk / metrics")]
  ES[("elasticsearch 容器<br/>8.19.27 + IK<br/>BM25 派生索引")]
  MODEL["模型服务<br/>Fun-ASR · qwen-plus · Seed-TTS<br/>qwen3.7-text-embedding-flash"]
  PANEL["操作与配置页面<br/>同源静态页"]

  Phone <-->|"SIP / RTP"| FSW
  FSW <-->|"控制面 ESL 8021"| ESL
  MAF <-->|"媒体面 WS 8kHz L16 PCM"| WS
  VOICE -->|"HTTPS"| MODEL
  AI <-->|"MyBatis-Plus / JDBC"| PG
  AI <-->|"HTTP 250ms deadline"| ES
  WEB <-->|"MyBatis-Plus"| PG
  PANEL <-->|"HTTP / SSE"| WEB
```

### 呼入流程时序

```mermaid
sequenceDiagram
  autonumber
  participant P as 主叫 1001
  participant F as FreeSWITCH
  participant J as Java 应用
  participant M as ASR / LLM / TTS
  participant D as PostgreSQL

  P->>F: 拨 1000（dialplan answer，设置 call_id=${uuid}）
  F-->>J: ESL CHANNEL_ANSWER
  J->>F: uuid_audio_fork <uuid> start ws://app:8080/audio/<callId> mono 8k ...
  F-->>J: WS 元数据 + 双向二进制音频帧
  J->>M: TTS 合成开场白
  J-->>F: 下行 PCM 播放，落库 assistant turn
  loop ASR → LLM → TTS 对话循环
    F-->>J: 上行 PCM 20ms 帧
    J->>J: RMS VAD 检测起话 / 尾点
    J-->>F: {"type":"killAudio"} 打断旧播放
    J->>M: 流式 ASR 识别
    J->>M: LLM SSE（含 tools）
    opt 命中 tool_calls
      J->>D: query_order 查询 orders
      J->>M: 回填 tool 结果并再次请求
    end
    J->>M: 流式 TTS 合成
    J-->>F: 下行 PCM 播放，落库 user/assistant turns
  end
  P->>F: 挂机
  F-->>J: ESL CHANNEL_HANGUP_COMPLETE
  J->>D: 更新 calls 状态与结束时间，释放 WS / 任务
```

### 外呼流程时序

```mermaid
sequenceDiagram
  autonumber
  participant C as 业务系统 / 页面
  participant J as Java 应用
  participant F as FreeSWITCH
  participant P as 被叫 1001
  participant D as PostgreSQL

  C->>J: POST /api/calls/outbound {callee, greeting, instructions, voice}
  J->>D: 创建 calls 记录（direction=outbound）
  J->>F: ESL originate user/1001 ...（Variable 传话术与音色）
  F->>P: 振铃
  P-->>F: 接听
  F-->>J: ESL CHANNEL_ANSWER（携带 outbound 变量）
  J->>F: uuid_audio_fork <uuid> start ws://app:8080/audio/<callId> ...
  J->>D: 更新 answered_at，进入与呼入相同的 ASR→LLM→TTS 循环
  P-->>F: 挂机
  F-->>J: ESL CHANNEL_HANGUP_COMPLETE
  J->>D: 更新 calls 结束状态与时长，释放资源
```

### 会话状态机

```mermaid
stateDiagram-v2
  [*] --> GREETING: CHANNEL_ANSWER / audio_fork 建立
  GREETING --> LISTENING: 开场白播放完毕
  LISTENING --> THINKING: VAD 尾点 / DTMF 提交
  THINKING --> SPEAKING: 首个 TTS 帧就绪
  SPEAKING --> LISTENING: 播放完成
  SPEAKING --> THINKING: VAD 起话 → killAudio + 清队列打断
  THINKING --> THINKING: VAD 起话 → 取消 LLM/TTS 流
  LISTENING --> TRANSFERRING: 说转人工 / DTMF 转接键
  SPEAKING --> TRANSFERRING: 用户说转人工并打断
  TRANSFERRING --> LISTENING: 坐席挂断 → A-leg 存活 → 重新 audio_fork
  GREETING --> ENDED: 挂机 / 异常
  LISTENING --> ENDED: 静默超时 / 挂机
  THINKING --> ENDED: 挂机
  SPEAKING --> ENDED: 挂机
  TRANSFERRING --> ENDED: A-leg 挂机 / 回切超时
  ENDED --> [*]: 释放资源 + 落库
```

### 主流程到实现映射

| 主流程          | 实现要点                                                                                                                                                                                                      |
| --------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 呼入 AI 客服    | dialplan `1000` 仅 `answer` + 设置 `call_id=${uuid}`；Java 在 `CHANNEL_ANSWER` 中用 ESL 下发 `uuid_audio_fork <uuid> start ws://app:8080/audio/<callId> mono 8k audio_fork '{"callId":"..."}' true true 8000` |
| 业务 API 外呼   | `POST /api/calls/outbound` → ESL `originate user/1001 ...`，在 `Variable` 中传 `greeting` / `instructions` / `voice`，接通后复用同一会话入口                                                                  |
| 实时打断 / 收号 | RMS VAD 检测起话 → 发 `{"type":"killAudio"}` 或 `stop_play`，同时清空 Java 播放队列并取消 TTS 流；DTMF 走 ESL `DTMF` 事件进入 `CallSession.onDigit()`；静默超时播引导语或挂机                                 |
| 工具调用        | OpenAI `tools` schema + `ToolRegistry.query_order()` 查 PostgreSQL `orders`，`AgentLoop` 受轮次上限与单轮超时约束，结果回填 `messages` 后再请求一次 LLM                                                        |
| 知识增强与挂机分析 | `VoiceChannelAdapter` → `ConversationEngine` → `HybridRetriever`（pgvector + ES/IK + RRF，250 ms 硬超时）注入命中片段；挂机异步产出 `call_insight` 与 `call_metrics`                                    |
| 转人工与回切    | A-leg 设 `hangup_after_bridge=false`，Java `originate` 坐席 B-leg `user/1002` 后 `uuid_bridge <A> <B>`；B-leg 挂断后重新 `audio_fork`，恢复原 `CallSession` 与上下文                                          |
| 留档与操作面板  | `calls` / `turns` / `call_metrics` / `usage_events` / `third_party_call_log` / `call_insight` 落 PostgreSQL；SSE 推送状态与逐轮字幕，页面支持知识库、检索、遥测查询、脱敏 CSV 导出与配置维护                     |

### 关键设计取舍

| 决策                                             | 理由                                                                                    | 不采用什么                      |
| ------------------------------------------------ | --------------------------------------------------------------------------------------- | ------------------------------- |
| 单一 Java 进程持有会话                           | 转人工回切直接复用内存中的 `messages`，无跨语言协议与缓存一致性问题                     | Redis、独立 ASR/LLM/TTS 微服务  |
| `mod_audio_fork` 双向 WS                         | L16 PCM 直通，播放缓冲可随时 `killAudio`，`mark` 可做同步                               | RTP 转发、LiveKit、录音文件转写 |
| Java 侧主动下发 `uuid_audio_fork`                | 避免 dialplan 中拼接长 JSON 的转义陷阱；命令参数随模块分支变化时只改一处                | 在 dialplan 中硬编码 fork 命令  |
| `originate` + `uuid_bridge` 而非 `uuid_transfer` | `uuid_transfer` 会让 A-leg 随坐席挂断一起释放，无法回切；bridge 保 A-leg 存活           | 直接 transfer 后重建会话        |
| MyBatis-Plus + HikariCP                          | `BaseMapper` 与 Lambda 条件构造器覆盖业务表 CRUD/分页，`TenantLineInnerInterceptor` 强制注入 `tenant_id`，保留 SQL 可控性 | JPA、手写大量 JDBC 模板         |
| PostgreSQL + pgvector + ES 混合检索               | PG 是唯一事实源，ES 是可重建派生索引；向量与关键词双路召回经 RRF 融合，250 ms 硬超时与降级矩阵 | 单靠关键词或单靠向量、Redis 向量库 |
| RMS 能量 VAD 起步                                | 优先保证打断灵敏与零额外依赖；后续可平滑换 `sherpa-onnx-jvm` + Silero VAD               | 首版即引入 ONNX 推理            |

---

## 技术选型

| 层        | 选型                                                                                                                  | 说明                                                                                                                                                                |
| --------- | --------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 运行时    | Java 17 + Spring Boot 4.x（Spring Framework 7 / Jakarta EE 11 / Servlet 6.1），单 Maven 模块                          | Spring Boot 4 最低要求 Java 17；模块化 starter、Jackson 3 与内置 `@Retryable` 等能力减少额外依赖                                                                    |
| 呼叫控制  | `link.thingscloud:freeswitch-esl:2.2.0` 核心客户端（Inbound 模式）+ 自写 Spring Bean 生命周期封装                     | 其 `freeswitch-esl-spring-boot-starter:2.2.0` 面向 Spring Boot 3，Boot 4 下直接用核心客户端规避自动配置兼容风险；备选 `org.freeswitch.esl.client:0.9.2`（已停维护） |
| 电话平台  | FreeSWITCH 1.10 + `hoyinli26/mod_audio_fork`（需 libwebsockets 编译），本地分机 `1001` / `1002`                        | `freeswitch/Dockerfile` 以 `rajunify123/freeswitch-mod-audio-fork:v1` 为底编译覆盖该模块；若直接使用原镜像需设 `AUDIO_FORK_PROTOCOL=json`；MVP 不配 SIP Trunk       |
| WebSocket | `spring-boot-starter-websocket`（Spring WebSocket，Servlet 6.1）；模型侧 `StandardWebSocketClient` + JDK `HttpClient` | 一个端点 `/audio/{callId}` 承载全部通话的双向 PCM，并协商 `audio.drachtio.org` 子协议；同时适配 `binary` / `json` 两种 `mod_audio_fork` 协议                      |
| 流式模型  | ASR：百炼 Fun-ASR 实时 WS；LLM：OpenAI 兼容 SSE（qwen-plus / DeepSeek）；TTS：豆包 seed-tts 或 CosyVoice 流式 WS      | 三个薄接口 `AsrClient` / `LlmClient` / `TtsClient` 隔离供应商；`AiClientFactory` 按配置选择在线适配器或离线降级实现                                             |
| VAD       | MVP：RMS 能量 + 静音时长；进阶：`sherpa-onnx-jvm` 2.0.1 + Silero VAD ONNX                                             | 8 kHz 20 ms 帧上十几行代码即可实现起话/尾点检测                                                                                                                     |
| 持久化    | PostgreSQL 17 + pgvector + `flyway-core` / `flyway-database-postgresql` + MyBatis-Plus 3.5.19 + `postgresql`    | Flyway 版本化 DDL（V1–V4），`vector(1024)` + HNSW（`m=16 / ef_construction=64 / ef_search=40`），全业务表 `tenant_id` 行级隔离                                     |
| 检索引擎  | Elasticsearch 8.19.27 + 同版本 IK，构建期固化自定义镜像                                                             | `ik_max_word` 入库 / `ik_smart` 查询，单节点、`Xms=Xmx=1g`，ES 为可重建派生索引                                                                                        |
| 前端      | 同源静态页（HTML + 原生 JS，无构建步骤），SSE 实时推送                                                                | 免 Node 工具链，随应用一起启动                                                                                                                                      |
| 部署      | Docker Compose 4 容器（postgres / elasticsearch / freeswitch / app）+ `.env` + `private-init.sh`                    | 8C16G 基线（PG 2g / ES 2g / app 3g / FS 1g）、健康检查、离线镜像加载与单租户初始化                                                                                      |

---

## 数据模型

表结构由 Flyway 版本化迁移脚本创建并幂等演进（`V1__core_tenant.sql` ~ `V4__insight.sql`），所有业务表带 `tenant_id` 与 `(tenant_id, created_at)` 索引；MyBatis-Plus 实体与 Mapper 对应各表，租户条件由拦截器统一注入：

| 迁移 | 表 | 关键字段 | 用途 |
| ---- | -- | -------- | ---- |
| V1 | `tenant` / `tenant_user` / `app_config` / `script_version` | `id`、`config_key` + `tenant_id` 复合主键、`config_value`、`is_secret` | 单租户/多租户身份、配置页持久化与热加载、话术版本 |
| V1 | `calls` / `turns` / `orders` | `calls.id`（UUID）、`direction`、`state`、`started_at` / `answered_at` / `ended_at`、`end_reason`、`transfer_count`；`turns` 含 `seq`、`role`、`text`、`asr_ms` / `llm_ms` / `tts_ms`、V4 扩展的 RAG 与意图字段 | 通话主记录、逐轮留档与 `query_order` 订单数据 |
| V2 | `usage_events` / `third_party_call_log` / `call_metrics` | 按月 Range 分区；`provider`、`api`、`status`、`latency_ms`、`metric_value`、`trace_id` | 只追加指标流水、脱敏第三方调用日志与通话级时长/打断/兜底汇总 |
| V3 | `knowledge_doc` / `knowledge_chunk` | `doc_key`、`title`、`version`、`content_hash`、`es_synced`；`embedding vector(1024)` + HNSW 索引 | 知识文档版本、切片事实源与 pgvector 向量召回 |
| V4 | `turns` 扩展 + `call_insight` | `retrieval_ms`、`first_token_ms`、`tokens_in/out`、`rag_hit`、`rag_chunk_ids`、`intent`、`slots_json`、`stage`、`degraded`、`trace_id`；`call_insight` 摘要/意图情绪/线索分级/质检建议 | 智能轮次追溯与挂机后分析 |

---

## 快速开始

**前置要求**：8C16G 主机（4C8G 可降档，见 `.env.example`）、Docker Engine 24+ 与 Docker Compose v2、JDK 17 与 Maven 3.9+（本地构建时）、任意支持 SIP 注册的软电话（如 Zoiper / MicroSIP）两个分机 `1001` 与 `1002`。

```bash
# 1. 获取代码并准备环境变量
git clone https://github.com/<owner>/smart-call-center.git
cd smart-call-center
cp .env.example .env          # 按需填入模型密钥、PG 密码、ESL 密码与本机 SIP/RTP IP；留空则离线确定性降级

# 2. 构建应用与四个容器镜像（elasticsearch 镜像构建期固化 IK 8.19.27）
mvn package -DskipTests
docker compose up -d --build

# 3. 验证服务就绪（含 pgvector、ES/IK、ESL、mod_audio_fork、模型探测与 440 Hz 环回）
bash scripts/doctor.sh
```

**私有化离线交付**：在联网环境 `docker compose build` 后执行 `docker save -o offline-images/<name>.tar <image>` 导出四个镜像；在隔离环境将 tar 放入 `offline-images/` 并运行 `bash scripts/private-init.sh`。脚本自动加载离线镜像、生成并固定 `TENANT_MODE=private` 单租户配置、启动四容器、校验 `tenant(id=1)` 并幂等写入初始知识文档，全程不依赖平台侧 SaaS 服务。

启动后打开 `http://localhost:8080`，两台软电话分别注册 `1001` 与 `1002`；呼叫链路见[端到端流程验收](#端到端流程验收)。本版不配置运营商 SIP 网关，无需外部号码或线路资质。

**Windows + Docker Desktop 注意**：不支持 `--network host`，Compose 使用 bridge 模式；需把 `EXT_SIP_IP` / `EXT_RTP_IP` 设为本机局域网 IP，并发布 `5060/udp`、`8021/tcp` 与 `10000-10064/udp`（RTP 端口段已收窄，避免 Windows 端口代理开销），宿主机软电话注册到该 IP:5060。

**音频链路自检与一键验收**：

- 无软电话时可用内置 SIP/RTP 环回脚本（纯 Python 标准库，无需安装软电话），直接注册 `1001`、拨打 `1000` 并校验 Java 合成的下行 PCM（440 Hz 提示音，离线模型模式）。Windows Docker Desktop 的 UDP 端口代理会改写源端口，推荐在 FreeSWITCH 容器的网络命名空间内运行以避免 NAT 影响；`MSYS_NO_PATHCONV=1` 与绝对路径避免 Git Bash 路径转换：
  ```bash
  MSYS_NO_PATHCONV=1 docker run --rm --network container:smart-call-center-freeswitch-1 \
    -v "E:/workspace/smart-call-center/scripts:/scripts:ro" python:3.11-alpine \
    python /scripts/p0_loopback_check.py --host 172.19.0.2 --listen-ip 172.19.0.2
  ```
  输出 `passed: true` 即表示 REGISTER → INVITE 200 OK → RTP 媒体 → `mod_audio_fork` WebSocket → Java TTS 下行 PCM → 上行 RTP 全链路打通；也可在宿主机运行 `python scripts/p0_loopback_check.py --host <本机局域网IP> --listen-ip <本机局域网IP>` 验证真实 SIP 信令与拨通。
- 一键验收：`bash scripts/mvp_acceptance.sh` 检查 Compose 状态、`/actuator/health`、`/api/health/doctor`、控制台页面、通话列表与配置接口，并打印环回命令。
- 有软电话时：`1001` 拨 `1000` 应听到开场白；说话时 RMS VAD 触发 `killAudio` + `stop_play` + 清空播放队列，立即停音并进入 ASR→LLM→TTS 循环；说「查一下订单 20260001」可验证 `query_order`；说「转人工」可验证 B-leg originate 与桥接；在页面 `http://localhost:8080` 发起外呼 `1001`，可验证 `originate` → `CHANNEL_ANSWER` → `uuid_audio_fork` 与呼入共用同一会话入口。

---

## 配置说明

### 环境变量

`.env` 提供默认值与密钥基线，不入库：

| 变量                                         | 必填          | 默认 / 示例               | 说明                             |
| -------------------------------------------- | ------------- | ------------------------- | -------------------------------- |
| `STACK_VERSION`                              | 否            | `8.19.27`                 | ES 与 IK 插件统一版本，构建期固化 |
| `PG_USER` / `PG_PASSWORD` / `PG_DATABASE`     | 是            | `callcenter` / `callcenter` / `call_center` | PostgreSQL + pgvector 凭证与库名 |
| `PG_MEM_LIMIT` / `ES_MEM_LIMIT` / `APP_MEM_LIMIT` / `FS_MEM_LIMIT` | 否 | `2g` / `2g` / `3g` / `1g` | 四容器内存限额（8C16G 基线） |
| `ES_JAVA_OPTS` / `JVM_XMX`                    | 否            | `-Xms1g -Xmx1g` / `2g`   | ES 堆固定 1g、应用最大堆 2g      |
| `ES_URL` / `ES_INDEX`                         | 否            | `http://elasticsearch:9200` / `knowledge_chunk_v1` | ES 地址与索引名 |
| `TENANT_MODE` / `DEFAULT_TENANT_ID` / `ALLOW_ANONYMOUS_DEFAULT` | 否 | `private` / `1` / `true` | 私有化固定单租户；SaaS 模式需 `X-API-Key` |
| `EMBEDDING_ENDPOINT` / `EMBEDDING_MODEL`      | 否            | 百炼兼容端点 / `qwen3.7-text-embedding-flash` | 支持指向客户自备 OpenAI 兼容地址，1024 维 |
| `ESL_PASSWORD`                               | 是            | `ClueCon`                 | FreeSWITCH ESL 8021 密码         |
| `EXT_SIP_IP` / `EXT_RTP_IP`                  | 是（Windows） | 本机局域网 IP             | SIP 信令与 RTP 媒体对外地址      |
| `ASR_WS_URL` / `ASR_TOKEN`                   | 否（离线可空）| 百炼 Fun-ASR 实时 WS      | 流式 ASR 端点与凭证              |
| `LLM_BASE_URL` / `LLM_API_KEY` / `LLM_MODEL` | 否（离线可空）| OpenAI 兼容 / `qwen-plus` | 流式 LLM 与 Function Calling     |
| `TTS_WS_URL` / `TTS_TOKEN` / `TTS_VOICE`     | 否（离线可空）| 豆包 seed-tts / CosyVoice | 流式 TTS 端点、凭证与音色        |
| `APP_AUDIO_BASE_URL`                         | 否            | `ws://app:8080/audio`     | FreeSWITCH 回连 Java 的 WS 地址  |
| `MAX_CONCURRENT_CALLS`                       | 否            | `10`                      | 全局并发上限，超限拒呼或放忙线音 |
| `DASHSCOPE_API_KEY` / `DASHSCOPE_WORKSPACE_ID` | 仅 Embedding / 百炼桥接 | — | `qwen3.7-text-embedding-flash` 与 `bailian` profile 下 `bailian-bridge` 的凭证，见 `docs/linphone-mobile-demo-guide.md` |

### 页面配置项

配置页写入 `app_config`，保存即热生效；密钥字段回显 `****`，留空表示不修改：

| 分组 | 配置项                                                                       |
| ---- | ---------------------------------------------------------------------------- |
| 模型 | ASR WS URL / 凭证、LLM base-url / api-key / model、TTS WS URL / 凭证 / voice |
| 话术 | 开场白 `greeting`、系统提示词 `instructions`、兜底话术、静默引导语与超时秒数 |
| 呼叫 | AI 分机 `1000`、坐席分机 `1002`、外呼主叫、最大并发、DTMF 转人工键           |
| VAD  | RMS 阈值、起话持续 ms、尾点静音 ms、打断开关                                 |
| 操作 | 保存 / 恢复默认 / 查看健康检查状态                                          |

### 音频契约

- 上行与下行统一为 **8 kHz、s16le（16-bit 有符号小端）、单声道、20 ms 一帧（320 字节）**。
- `mod_audio_fork` 启动参数（默认 `AUDIO_FORK_PROTOCOL=binary`）：`mono 8k`、`bidirectionalAudio_enabled=true`、`bidirectionalAudio_stream_enabled=true`、`bidirectionalAudio_stream_samplerate=8000`；若使用未覆盖模块的预编译镜像，设 `AUDIO_FORK_PROTOCOL=json`，Java 改用 base64 `streamAudio` 文本帧下发下行音频。
- Java 侧播放队列可随时 `clear()`，配合 `{"type":"killAudio"}` 及 `stop_play` 实现零残留打断；`mark` 标记用于播放同步。
- 音频缓冲设字节上限，超限时丢弃旧帧并记告警，防止单通异常扩散。

---

## 端到端流程验收

覆盖呼入、外呼、打断、转人工回切与持久化五条真实链路：

1. **呼入查订单与打断**：软电话 `1001` 拨 `1000` → 听到开场白 → 说「查一下订单 20260001 到哪了」→ LLM 调用 `query_order` 播报结果 → 播报过程中插话打断，确认旧音频立刻停止且新轮次上下文连贯。
2. **API / 面板外呼**：`POST /api/calls/outbound` 或在页面填入被叫 `1001`、开场白与提示词 → `1001` 振铃并接通 → 进入与呼入相同的 AI 对话循环。
3. **转人工与回切**：对话中说「转人工」（或按 DTMF 转接键）→ 桥接到分机 `1002` → 坐席挂断 → A-leg 保活、重新挂接音频并回到 AI 对话，确认能继续回答转人工之前的问题。
4. **实时观测**：页面实时字幕区查看每轮文本、打断标记与 ASR / LLM / TTS 延迟拆分；历史区按 callId 查询完整记录。
5. **知识库与重启持久化**：在控制台上传知识文档（`POST /api/v1/knowledge/docs`），经 `/api/v1/retrieval` 查询验证 PG + ES 混合命中；`docker compose restart app postgres elasticsearch` 后刷新页面，历史通话、轮次、指标与分析仍在；配置页自定义项仍生效。

**验收检查点**：`/actuator/health` 显示 ESL、PostgreSQL、模型配置就绪；`bash scripts/doctor.sh` 全项通过（含 pgvector、ES/IK 分词、440 Hz 环回）；对话中无模型超时静默（失败必播兜底话术并落库）；检索 250 ms 硬超时内返回或标注降级原因。

---

## API 概览

| 方法          | 路径                           | 说明                                                      |
| ------------- | ------------------------------ | --------------------------------------------------------- |
| `GET` / `PUT` | `/api/config`                  | 读取 / 保存配置页项（密钥脱敏回显）                       |
| `GET`         | `/api/calls`                   | 通话列表（支持状态筛选与分页）                            |
| `GET`         | `/api/calls/{callId}`          | 单通详情与状态                                            |
| `GET`         | `/api/calls/{callId}/turns`    | 逐轮文本、打断标记与延迟拆分                              |
| `POST`        | `/api/calls/outbound`          | 发起外呼（`callee`、`greeting`、`instructions`、`voice`） |
| `POST`        | `/api/calls/{callId}/transfer` | 转人工到指定分机（默认 `1002`）；未知通话 `404`，坐席不可达或状态不允许时 `409` 并即时回切 AI 会话 |
| `POST`        | `/api/calls/{callId}/hangup`   | 挂断指定通话                                              |
| `GET`         | `/api/calls/{callId}/stream`   | SSE 实时推送状态与逐轮字幕                                |
| `GET`         | `/api/health/doctor`           | ESL / FreeSWITCH 模块 / PostgreSQL / 模型连通性自检       |
| `POST`        | `/api/v1/knowledge/docs`       | 知识文档上传、切片、Embedding 与 PG/ES 双写               |
| `POST`        | `/api/v1/knowledge/docs/{docId}/reindex` / `/api/v1/knowledge/reindex` | 按文档或全量从 PG 重建 ES 索引     |
| `POST`        | `/api/v1/retrieval`            | 渠道无关统一检索（RRF 混合召回、降级与耗时）              |
| `POST`        | `/api/v1/im/chat`              | IM 最小文本对话适配器，复用同一 AI 内核                   |
| `GET`         | `/api/v1/telemetry/third-party` | 第三方调用日志按租户/供应商/状态/耗时筛选                 |
| `GET`         | `/api/v1/telemetry/calls/{callId}/metrics` / `/insight` | 通话指标汇总与挂机分析查询    |
| `GET`         | `/api/v1/telemetry/third-party/export.csv` / `/calls/export.csv` | 脱敏 CSV 导出（UTF-8 BOM）     |

---

## 项目结构

```text
smart-call-center/
├── docker-compose.yml              # postgres + elasticsearch + freeswitch + app
├── elasticsearch-ik.dockerfile     # ES 8.19.27 + 同版本 IK 构建期固化
├── Dockerfile                      # app 镜像（JAVA_TOOL_OPTIONS -Xmx2g）
├── .env.example                    # 密钥、版本与单机资源参数模板
├── AGENTS.md                       # 项目画像、命令表与流程门禁
├── openspec/changes/               # mvp-landing 与 2027-01-01-saas-ai-platform
├── freeswitch/
│   ├── Dockerfile                  # 编译 mod_audio_fork（libwebsockets）
│   └── conf/
│       ├── dialplan/default.xml    # 1000 AI 客服 / 1002 坐席
│       └── sip_profiles/internal.xml
├── src/main/
│   ├── java/.../
│   │   ├── call/ / media/ / fs/     # 会话权威、音频播放队列与 VAD、ESL 网关
│   │   ├── ai/core/ / ai/tool/      # 渠道无关对话内核、RAG、Agent 工具循环、挂机分析
│   │   ├── ai/voice/ / ai/channel/  # ASR/TTS 与语音/IM 渠道适配
│   │   ├── knowledge/ / knowledge/api/ # 切片、Embedding、PG/ES 双写、混合检索与统一契约
│   │   ├── trunk/ / policy/ / tenant/ / security/ # 线路与外呼策略插槽、多租户隔离
│   │   ├── integration/ / metrics/  # 第三方调用装饰器与脱敏日志、指标与分析持久化
│   │   ├── store/                   # entity / mapper / service（MyBatis-Plus）
│   │   └── web/                     # REST + SSE + 同源控制台
│   └── resources/
│       ├── db/migration/           # Flyway V1–V4 版本化 DDL
│       └── static/index.html       # 操作、知识库与遥测页面
├── scripts/
│   ├── doctor.sh                   # pgvector / ES-IK / ESL / 模型 / 440 Hz 环回自检
│   ├── private-init.sh             # 离线镜像加载 + 固定单租户初始化
│   ├── p0_loopback_check.py        # 纯标准库 SIP/RTP 环回自检
│   └── mvp_acceptance.sh           # 一键验收
├── pom.xml                         # JaCoCo 覆盖率门禁
└── README.md
```

---

## 可用性设计

| 风险                  | 措施                                                                                                                                                                                   |
| --------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| FreeSWITCH / ESL 断连 | 指数退避自动重连（1s → 30s），重连后重新同步活跃通话；通话中 `connect_failed` 立即播预合成兜底话术并落库                                                                               |
| 模型超时或限流        | ASR / LLM / TTS 各设 5–10 s 超时 + 1 次重试；失败播兜底音频，绝不静默；启动时探测凭证                                                                                                  |
| 单通异常扩散          | 每通独立任务 + `try/finally` 释放 WS 与 ESL 资源；全局并发上限（默认 10 路）；音频缓冲设字节上限                                                                                       |
| 能振铃没声音          | `sip_profiles/internal.xml` 配好 `ext-sip-ip` / `ext-rtp-ip` 与 NAT，放通 RTP 10000–10064/UDP；`doctor.sh` 自检 `fs_cli -x "status"`、`module_exists mod_audio_fork`、端口与模型连通性 |
| PostgreSQL / ES 重启丢连接 | HikariCP 连接池 + 启动等待 `postgres` / `elasticsearch` 健康检查；数据挂 volume；检索 250 ms 硬超时与降级矩阵保证 ES 或 Embedding 不可用时返回另一路或空命中；日志带 `trace_id` 与脱敏第三方调用记录 |
| 模型异常或坐席不可达  | ASR / LLM / TTS 任一异常由 `CallSession` 捕获并播放 `fallback_text` 且留档 `FALLBACK`；B-leg `originate` 失败即时回切 AI 会话并重新挂接 `audio_fork`，不把 A-leg 挂到静默超时    |
| ESL 事件订阅竞态      | ESL 重连后以 `setEventSubscriptions` 订阅并带退避重试，避免 `api("event")` 在 FreeSWITCH 中返回 `-ERR event Command not found!` 导致 `CHANNEL_ANSWER` 漏事件                        |

---

## 排障 FAQ

### 电话能振铃但接通后没声音？

先检查 NAT 与 RTP 端口：确认 `EXT_SIP_IP` / `EXT_RTP_IP` 是软电话可达的地址，且 `10000-10064/udp` 已发布；再执行 `docker compose exec freeswitch fs_cli -x "module_exists mod_audio_fork"`，确认返回 `true`。

### 用户插话时机器人还在念旧话术？

确认 VAD 阈值与起话时长配置；打断链路应同时触发 `{"type":"killAudio"}`（或 `stop_play`）、清空 Java 播放队列并取消 TTS 流，三者缺一都会留尾音。

### 转人工挂断后没有回到 AI 对话？

检查 A-leg 是否保留了 `hangup_after_bridge=false`；若使用了 `uuid_transfer`，A-leg 会随坐席挂断一起释放，无法回切，必须改用 `originate` + `uuid_bridge`。若坐席分机 `1002` 未注册，`originate` 会失败，此时 Java 会即时回切 AI 会话并在 `turns` 留档「坐席暂不可达，已返回 AI 会话」；先用 `docker compose exec freeswitch fs_cli -x "show registrations"` 确认坐席已注册。

### 模型密钥填在哪里？

`.env` 提供默认凭证；页面「系统配置」可覆盖非敏感与敏感项并写入 PostgreSQL `app_config`，密钥列表回显 `****`。私有化环境建议仅通过环境变量或客户自备密钥管理服务注入；无凭证时自动进入离线确定性降级，通话与打断仍可演示。

### PostgreSQL / Elasticsearch 和 app 同时启动会连不上吗？

不会。Compose 中 `app` 通过 `depends_on` 等待 `postgres: condition: service_healthy`（`pg_isready`）与 `elasticsearch: condition: service_healthy`（`/_cluster/health`）后再启动；仍保留 JDBC 连接重试与检索 250 ms 硬超时以应对宿主机慢启动。

### ES 中文分词与镜像版本怎么保证一致？

`elasticsearch-ik.dockerfile` 用同一个 `STACK_VERSION`（默认 `8.19.27`）拉取官方 ES 镜像与同版本 IK 插件，构建期 `elasticsearch-plugin install --batch` 固化，离线 `docker save` / `docker load` 后不丢失。`bash scripts/doctor.sh` 通过 `_cat/plugins` 与 `_analyze` 探测 `ik_smart` 生效。

### 这套平台能直接呼叫真实手机号吗？

本版不作为目标。当前链路只在 FreeSWITCH 本地分机 `1001`/`1002` 闭环；呼叫真实手机号需要客户自带合规 SIP 中继、备案主叫号码与相应电信业务资质。架构已通过 `TrunkProvider` 与 `CallPolicy` 插槽冻结控制面与 PCM 契约，接入真实线路时 `call` / `media` / `ai` 核心零改动。

---

## 路线图

| 阶段 | 内容                                                                               | 状态                                                              |
| ---- | ---------------------------------------------------------------------------------- | ----------------------------------------------------------------- |
| P0   | FreeSWITCH + `mod_audio_fork` 双向音频、MySQL 容器、`EslGateway`、`/audio` WS 跑通 | 已落地（容器级联调 REGISTER 200 / INVITE 200 / RTP / 440 Hz 检出） |
| P1   | `CallSession` 状态机、MyBatis-Plus 留档、静默超时清理、SSE 面板                    | 已落地（配置热加载 + 密钥脱敏 + 分卡单测）                         |
| P2   | ASR / LLM / TTS 三薄接口、在线适配器与离线降级、RMS VAD 打断、`query_order`        | 已落地（工具调用直查 MySQL `orders`，离线模式零凭证可运行）         |
| P3   | `originate` + `uuid_bridge` 转人工与挂断回切、坐席不可达即时回切                   | 已落地（DTMF/语音转人工、B-leg 应答/挂断路由）                     |
| P4   | 配置页、兜底降级、doctor 自检、JaCoCo 覆盖率、Compose 一键启动与验收脚本           | 已落地（`mvn verify` 全绿，行覆盖 93.7%，`stage=MVP-ready`）       |
| P5   | PostgreSQL/pgvector + Flyway、多租户隔离、ES/IK 混合检索与 RRF、渠道无关 AI 内核、Agent 工具循环、挂机分析、脱敏遥测与四容器私有化交付 | 已落地（变更 `2027-01-01-saas-ai-platform`，G4 门禁与交付见 `evidence.md`） |

**实测证据**：MVP 阶段见 [`openspec/changes/mvp-landing/evidence.md`](openspec/changes/mvp-landing/evidence.md)（连续两次环回 `passed: true`、doctor、配置热更新、覆盖率与逐卡 commit 记录）；平台阶段见 `openspec/changes/2027-01-01-saas-ai-platform/evidence.md`。

**当前非目标**：运营商 SIP Trunk / 真实手机号落地、计费与出账、ACD 队列与坐席工作台、通话录音合规、多实例高可用；架构通过 `TrunkProvider`、`CallPolicy`、`SessionStore`、AI 客户端薄接口保留演进缝。

---

## 参与贡献

欢迎 Issue 与 PR。提交前请：保持单 Maven 模块与四容器形态、不引入外部中间件依赖、为新增接口补充可复现的验证命令，并同步更新本 README 中对应的配置表与验收点。

## 许可

本项目基于 [MIT License](LICENSE) 开源，Copyright (c) 2026 Lion。
