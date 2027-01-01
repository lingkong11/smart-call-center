<div align="center">

# Smart Call Center

**基于 Java 17 + Spring Boot 4 + FreeSWITCH + MySQL 的最小 MVP 实时智能语音客服系统：ESL 控制面、WebSocket 双向 PCM 媒体面、单进程会话权威，覆盖完整真实呼入与外呼流程。**

![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6DB33F?logo=springboot&logoColor=white)
![MyBatis--Plus](https://img.shields.io/badge/MyBatis--Plus-3.5-5477A4)
![FreeSWITCH](https://img.shields.io/badge/FreeSWITCH-1.10%20%2B%20mod_audio_fork-2A7DB5)
![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)
![License](https://img.shields.io/badge/License-MIT-yellow.svg)

[核心亮点](#项目定位与核心亮点) · [系统架构](#系统架构) · [快速开始](#快速开始) · [配置说明](#配置说明) · [流程验收](#端到端流程验收) · [排障 FAQ](#排障-faq) · [路线图](#路线图)

</div>

> **一句话价值**：3 个 Docker 容器承载真实 SIP 呼入与 API 外呼的 AI 语音对话——支持实时插话打断、Function Calling 查订单、转人工后带上下文回切、逐轮文本与 ASR/LLM/TTS 延迟落库，并提供同源操作与配置页面。

> **范围边界**：MVP 不接入运营商真实线路，呼叫在 FreeSWITCH 本地分机 `1001` / `1002` 之间闭环；呼入与外呼均为真实 SIP 信令与 RTP 媒体，只是不落地到手机号或 PSTN。SIP Trunk、ACD 队列、录音合规等属于后续演进。

> **实现进度**：P0–P4 全部落地。Maven 工程、Spring Boot 4 应用、ESL 网关、`/audio/{callId}` 双向 PCM、MySQL 建表、三容器 Compose、AI 三薄接口与在线/离线适配器、RMS VAD 打断、`query_order` 工具调用、转人工与回切、兜底降级、同源操作配置页与 SSE 面板均已实现；全量测试与 JaCoCo 覆盖率通过（93.7% 行覆盖），容器级联调实测 REGISTER 200 / INVITE 200 / 147 RTP 包 / 440 Hz 测试音检出 / 双向 WS 音频帧连续通过。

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

本项目收敛为**最小 MVP**：**只保留真实呼入与外呼所必需组件**，在本地分机闭环中用 `mod_audio_fork` 打通双向音频，用一个 Spring Boot 应用收拢会话状态与业务闭环，用 MySQL 持久化全部记录；不接运营商线路，也不引入排队、坐席工作台等外围系统。

- **单进程会话权威** — `CallSession` 状态机与 `messages` 上下文只存在于 Java 内存；控制面（ESL 8021）与媒体面（`mod_audio_fork` WebSocket）分离，转人工回切直接复用原会话，无需 Redis 或跨语言协议。
- **L16 PCM 双向直通** — 8 kHz / 16-bit / 20 ms（320 字节）音频帧以二进制 WS 收发，无转码损耗、无 RTP 转发层。
- **零残留实时打断** — RMS VAD 检测起话后，同时下发 `killAudio` / `stop_play`、清空 Java 播放队列并取消 TTS 流，阻断旧话术尾音。
- **转人工与上下文回切** — A-leg 设 `hangup_after_bridge=false` 后 bridge 到坐席分机；坐席挂断时 A-leg 存活，重新挂接 `audio_fork` 并恢复原 `CallSession`，上下文不丢。
- **工具调用直连 MySQL** — OpenAI 兼容 `tools` schema + `ToolRegistry.query_order()` 查询业务订单表，回填 `messages` 后继续生成，无需额外订单服务。
- **全链路留档与实时面板** — `calls` + `turns` 记录角色、文本、播放状态、打断标记与 ASR/LLM/TTS 延迟；同源页面支持外呼、转人工、挂机、历史查询与模型/话术/VAD 配置热更新。

---

## 系统架构

### 总体数据流

MVP 的呼入（`1001` → `1000`）与外呼（`originate user/1001`）都在 FreeSWITCH 本地分机闭环，不经过运营商网关；其余控制面、媒体面、模型与持久化链路均为真实实现。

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
    AI["Asr / Llm / Tts<br/>BargeInVad / ToolRegistry"]
    WEB["CallController<br/>REST + SSE + 静态页"]
    ESL --> SM
    WS --> SM
    SM --> AI
    SM --> WEB
  end
  DB[("mysql 8.0<br/>calls / turns / app_config / orders")]
  MODEL["模型服务<br/>Fun-ASR · qwen-plus · Seed-TTS"]
  PANEL["操作与配置页面<br/>同源静态页"]

  Phone <-->|"SIP / RTP"| FSW
  FSW <-->|"控制面 ESL 8021"| ESL
  MAF <-->|"媒体面 WS 8kHz L16 PCM"| WS
  AI -->|"HTTPS"| MODEL
  SM <-->|"MyBatis-Plus"| DB
  WEB <-->|"MyBatis-Plus"| DB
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
  participant D as MySQL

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
  participant D as MySQL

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
| 工具调用        | OpenAI `tools` schema + `ToolRegistry.query_order()` 查 MySQL `orders`，结果回填 `messages` 后再请求一次 LLM                                                                                                  |
| 转人工与回切    | A-leg 设 `hangup_after_bridge=false`，Java `originate` 坐席 B-leg `user/1002` 后 `uuid_bridge <A> <B>`；B-leg 挂断后重新 `audio_fork`，恢复原 `CallSession` 与上下文                                          |
| 留档与操作面板  | `calls` + `turns` 落 MySQL；SSE 推送状态与逐轮字幕，页面支持外呼、转人工、挂机、历史查询与配置维护                                                                                                            |

### 关键设计取舍

| 决策                                             | 理由                                                                                    | 不采用什么                      |
| ------------------------------------------------ | --------------------------------------------------------------------------------------- | ------------------------------- |
| 单一 Java 进程持有会话                           | 转人工回切直接复用内存中的 `messages`，无跨语言协议与缓存一致性问题                     | Redis、独立 ASR/LLM/TTS 微服务  |
| `mod_audio_fork` 双向 WS                         | L16 PCM 直通，播放缓冲可随时 `killAudio`，`mark` 可做同步                               | RTP 转发、LiveKit、录音文件转写 |
| Java 侧主动下发 `uuid_audio_fork`                | 避免 dialplan 中拼接长 JSON 的转义陷阱；命令参数随模块分支变化时只改一处                | 在 dialplan 中硬编码 fork 命令  |
| `originate` + `uuid_bridge` 而非 `uuid_transfer` | `uuid_transfer` 会让 A-leg 随坐席挂断一起释放，无法回切；bridge 保 A-leg 存活           | 直接 transfer 后重建会话        |
| MyBatis-Plus + HikariCP                          | `BaseMapper` 与 Lambda 条件构造器覆盖 4 张表的 CRUD/分页，保留 SQL 可控性，减少样板代码 | JPA、手写大量 JDBC 模板         |
| RMS 能量 VAD 起步                                | MVP 阶段优先保证打断灵敏与零额外依赖；后续可平滑换 `sherpa-onnx-jvm` + Silero VAD       | 首版即引入 ONNX 推理            |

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
| 持久化    | MySQL 8.0 + `com.baomidou:mybatis-plus-spring-boot4-starter:3.5.19` + `mybatis-plus-jsqlparser` + `mysql-connector-j` | 官方 Boot 4 starter（3.5.13+ 起提供）；`BaseMapper` / 条件构造器 / 分页插件，HikariCP 连接池，`utf8mb4` + InnoDB + 独立 volume                                      |
| 前端      | 同源静态页（HTML + 原生 JS，无构建步骤），SSE 实时推送                                                                | 免 Node 工具链，随应用一起启动                                                                                                                                      |
| 部署      | Docker Compose 3 容器 + `.env`                                                                                        | 健康检查 + `restart: unless-stopped`                                                                                                                                |

---

## 数据模型

四张表由 `schema.sql` 幂等初始化（`CREATE TABLE IF NOT EXISTS`），`utf8mb4` / InnoDB；MyBatis-Plus 实体与 Mapper 对应各表，基础 CRUD 由 `BaseMapper` 提供：

| 表           | 关键字段                                                                                                                                                                                                                   | 用途                                                            |
| ------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| `calls`      | `id`（FreeSWITCH UUID，PK）、`direction`、`caller_number`、`callee_number`、`state`、`status`、`greeting`、`instructions`、`voice`、`started_at` / `answered_at` / `ended_at`、`end_reason`、`transfer_count`              | 呼入/外呼通话主记录、状态与回切次数                             |
| `turns`      | `id`（自增 PK）、`call_id`（FK）、`seq`、`role`（user/assistant/tool/system）、`text`、`tool_name`、`tool_result_json`、`playback_status`、`barge_in`、`asr_ms` / `llm_ms` / `tts_ms`、`created_at`；索引 `(call_id, seq)` | 每轮文本、播放状态、打断标记与延迟拆分                          |
| `app_config` | `config_key`（PK）、`config_value`、`is_secret`、`category`、`updated_at`                                                                                                                                                  | 配置页持久化与热加载                                            |
| `orders`     | `order_no`（PK）、`customer_phone`、`status`、`amount`、`product`、`eta`                                                                                                                                                   | `query_order` 查询的业务订单表（`data.sql` 幂等写入初始化数据） |

---

## 快速开始

**前置要求**：Docker Engine 24+ 与 Docker Compose v2、JDK 17 与 Maven 3.9+（本地构建时）、任意支持 SIP 注册的软电话（如 Zoiper / MicroSIP）两个分机 `1001` 与 `1002`。

```bash
# 1. 获取代码并准备环境变量
git clone https://github.com/<owner>/smart-call-center.git
cd smart-call-center
cp .env.example .env          # 填入模型密钥、MySQL 密码、ESL 密码与本机 SIP/RTP IP

# 2. 构建应用与三个容器镜像
mvn package -DskipTests
docker compose up -d --build

# 3. 验证服务就绪
curl http://localhost:8080/actuator/health
curl http://localhost:8080/api/health/doctor
bash scripts/doctor.sh        # 另含 fs_cli / mod_audio_fork / 分机注册检查
```

启动后打开 `http://localhost:8080`，两台软电话分别注册 `1001` 与 `1002`；呼叫链路见[端到端流程验收](#端到端流程验收)。MVP 不配置运营商 SIP 网关，无需外部号码或线路资质。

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
| `MYSQL_ROOT_PASSWORD`                        | 是            | —                         | MySQL root 密码                  |
| `MYSQL_DATABASE`                             | 否            | `call_center`             | 业务库名                         |
| `ESL_PASSWORD`                               | 是            | `ClueCon`                 | FreeSWITCH ESL 8021 密码         |
| `EXT_SIP_IP` / `EXT_RTP_IP`                  | 是（Windows） | 本机局域网 IP             | SIP 信令与 RTP 媒体对外地址      |
| `ASR_WS_URL` / `ASR_TOKEN`                   | 是            | 百炼 Fun-ASR 实时 WS      | 流式 ASR 端点与凭证              |
| `LLM_BASE_URL` / `LLM_API_KEY` / `LLM_MODEL` | 是            | OpenAI 兼容 / `qwen-plus` | 流式 LLM 与 Function Calling     |
| `TTS_WS_URL` / `TTS_TOKEN` / `TTS_VOICE`     | 是            | 豆包 seed-tts / CosyVoice | 流式 TTS 端点、凭证与音色        |
| `APP_AUDIO_BASE_URL`                         | 否            | `ws://app:8080/audio`     | FreeSWITCH 回连 Java 的 WS 地址  |
| `MAX_CONCURRENT_CALLS`                       | 否            | `10`                      | 全局并发上限，超限拒呼或放忙线音 |
| `DASHSCOPE_API_KEY` / `DASHSCOPE_WORKSPACE_ID` | 仅百炼桥接    | —                         | `bailian` profile 下 `bailian-bridge` 的百炼凭证，见 `docs/linphone-mobile-demo-guide.md` |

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
5. **重启持久化**：`docker compose restart app mysql` 后刷新页面，历史通话与轮次仍在；配置页自定义项仍生效。

**验收检查点**：`/actuator/health` 显示 ESL、MySQL、模型配置就绪；`/api/health/doctor` 自检通过；对话中无模型超时静默（失败必播兜底话术并落库）。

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
| `GET`         | `/api/health/doctor`           | ESL / FreeSWITCH 模块 / MySQL / 模型连通性自检            |

---

## 项目结构

```text
smart-call-center/
├── docker-compose.yml              # mysql + freeswitch + app
├── .env.example                    # 密钥与网络参数模板
├── AGENTS.md                       # 项目画像、命令表与流程门禁
├── openspec/changes/mvp-landing/   # proposal / design / tasks / cards / evidence
├── freeswitch/
│   ├── Dockerfile                  # 编译 mod_audio_fork（libwebsockets）
│   └── conf/
│       ├── dialplan/default.xml    # 1000 AI 客服 / 1002 坐席
│       └── sip_profiles/internal.xml
├── src/main/
│   ├── java/.../
│   │   ├── config/                 # CallcenterProperties、ConfigService 热加载
│   │   ├── fs/                     # EslGateway、EslCommand、AudioForkEndpoint、CallEventListener
│   │   ├── call/                   # CallSession、SessionRegistry、TransferStrategy、BridgeTransferStrategy
│   │   ├── ai/                     # Asr/Llm/Tts 薄接口、在线适配器、离线降级、AiClientFactory、BargeInVad、ToolRegistry
│   │   ├── store/                  # entity / mapper / service（MyBatis-Plus）
│   │   └── web/                    # CallController（REST + SSE）、EslHealthIndicator
│   └── resources/
│       ├── schema.sql / data.sql   # 幂等建表与订单初始化数据
│       └── static/index.html       # 操作与配置页面
├── scripts/
│   ├── doctor.sh                   # fs_cli + 端口 + 模型连通性自检
│   ├── p0_loopback_check.py        # 纯标准库 SIP/RTP 环回自检
│   └── mvp_acceptance.sh           # MVP 一键验收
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
| MySQL 重启丢连接      | HikariCP 连接池 + 启动等待 `mysql` 健康检查；数据挂 volume；日志 MDC 带 `callId`；`/actuator/health` 自定义 Indicator 检查 ESL 与模型配置                                              |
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

`.env` 提供默认凭证；页面「系统配置」可覆盖非敏感与敏感项并写入 MySQL `app_config`，密钥列表回显 `****`。生产环境建议仅通过环境变量或密钥管理服务注入。

### MySQL 和 app 同时启动会连不上库吗？

不会。Compose 中 `app` 通过 `depends_on: mysql: condition: service_healthy` 等待 `mysqladmin ping` 通过后再启动；仍建议保留 JDBC 连接重试以应对宿主机慢启动。

### 这套 MVP 能直接呼叫真实手机号吗？

不能，也不作为 MVP 目标。当前链路只在 FreeSWITCH 本地分机 `1001`/`1002` 闭环；呼叫真实手机号需要合规 SIP 中继、备案主叫号码与相应电信业务资质，属于后续演进范围。

---

## 路线图

| 阶段 | 内容                                                                               | 状态                                                              |
| ---- | ---------------------------------------------------------------------------------- | ----------------------------------------------------------------- |
| P0   | FreeSWITCH + `mod_audio_fork` 双向音频、MySQL 容器、`EslGateway`、`/audio` WS 跑通 | 已落地（容器级联调 REGISTER 200 / INVITE 200 / RTP / 440 Hz 检出） |
| P1   | `CallSession` 状态机、MyBatis-Plus 留档、静默超时清理、SSE 面板                    | 已落地（配置热加载 + 密钥脱敏 + 分卡单测）                         |
| P2   | ASR / LLM / TTS 三薄接口、在线适配器与离线降级、RMS VAD 打断、`query_order`        | 已落地（工具调用直查 MySQL `orders`，离线模式零凭证可运行）         |
| P3   | `originate` + `uuid_bridge` 转人工与挂断回切、坐席不可达即时回切                   | 已落地（DTMF/语音转人工、B-leg 应答/挂断路由）                     |
| P4   | 配置页、兜底降级、doctor 自检、JaCoCo 覆盖率、Compose 一键启动与验收脚本           | 已落地（`mvn verify` 全绿，行覆盖 93.7%，`stage=MVP-ready`）       |

**实测证据**：详见 [`openspec/changes/mvp-landing/evidence.md`](openspec/changes/mvp-landing/evidence.md)（连续两次环回 `passed: true`、doctor、配置热更新、覆盖率与逐卡 commit 记录）。

**MVP 非目标**：运营商 SIP Trunk / 真实手机号落地、ACD 队列与坐席工作台、通话录音合规、多实例高可用；架构通过 `SessionStore`、`TransferStrategy`、AI 客户端薄接口保留演进缝。

---

## 参与贡献

欢迎 Issue 与 PR。提交前请：保持单 Maven 模块与三容器形态、不引入外部中间件依赖、为新增接口补充可复现的验证命令，并同步更新本 README 中对应的配置表与验收点。

## 许可

本项目基于 [MIT License](LICENSE) 开源，Copyright (c) 2026 Lion。
