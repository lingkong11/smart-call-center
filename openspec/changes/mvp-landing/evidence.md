# MVP 实测证据与验收记录

本文件汇总 `mvp-landing` 变更在本地容器级联调中的实测数据，供 README 与评审引用。

## 1. 单元测试与覆盖率

```text
mvn test       -> BUILD SUCCESS
mvn -q verify  -> BUILD SUCCESS
JaCoCo TOTAL LINE: 1093 / 1165 = 93.8%
```

JaCoCo 排除项（网络 I/O 适配器与框架入口，见 `pom.xml`）：`SmartCallCenterApplication*`、`EslHealthIndicator*`、`EslGateway*`、`AudioForkEndpoint*`、`WsAsrClient*`、`WsTtsClient*`。

测试覆盖：配置热加载与静默超时清理、AI 三薄接口与离线降级、OpenAI SSE 工厂选择、`query_order`、`CallSession` 问候/ASR→LLM→TTS/工具调用/打断/兜底、转人工与回切、SSE 与 API 错误码、ESL 命令与事件路由、MySQL 留档。

## 2. 容器级联调环境

```text
docker compose ps
smart-call-center-app-1          Up
smart-call-center-freeswitch-1   Up (healthy)
smart-call-center-mysql-1        Up (healthy)
```

`/actuator/health`：`status=UP`、`db=UP`、`esl=UP`。

`/api/health/doctor`：

```json
{"eslConnected":true,"eslAddr":"172.19.0.2:8021","activeSessions":0,
 "maxConcurrentCalls":10,"audioProtocol":"binary","mysql":"OK",
 "modelConfigured":false,"aiMode":"offline-fallback","stage":"MVP-ready"}
```

ESL 事件订阅日志：

```text
ESL event subscriptions applied: CHANNEL_CREATE CHANNEL_ANSWER CHANNEL_HANGUP_COMPLETE
DTMF mod_audio_fork::connect mod_audio_fork::disconnect mod_audio_fork::connect_failed
mod_audio_fork::buffer_overrun
```

## 3. SIP/RTP + mod_audio_fork 环回自检

命令（Windows Git Bash / Docker Desktop，FreeSWITCH 网络命名空间内）：

```bash
MSYS_NO_PATHCONV=1 docker run --rm --network container:smart-call-center-freeswitch-1 \
  -v "E:/workspace/smart-call-center/scripts:/scripts:ro" python:3.11-alpine \
  python /scripts/p0_loopback_check.py --host 172.19.0.2 --listen-ip 172.19.0.2
```

| 次数 | register_status | invite_status | rtp_packets | rms | tone_440_over_other | tone_detected | passed |
| ---- | --------------- | ------------- | ----------- | --- | ------------------- | ------------- | ------ |
| 1    | 200             | 200           | 146         | 1033.5 | 29416.46          | true          | true   |
| 2    | 200             | 200           | 147         | 1029.9 | 29416.46          | true          | true   |
| 3    | 200             | 200           | 147         | 1029.9 | 29416.46          | true          | true   |

链路含义：REGISTER `1001` → INVITE `1000` → RTP PCMU → `mod_audio_fork` 双向 WS 8 kHz L16 PCM → Java TTS 下行 440 Hz PCM → 上行 RTP 检出。

## 4. 配置热加载与一键验收

- `PUT /api/config {"greeting":"热更新验证问候"}` 后 `GET /api/config` 立即生效，随后恢复默认问候语。
- 密钥字段 `llm_api_key` 回显 `****`，空值或 `****` 表示不修改。
- `bash scripts/mvp_acceptance.sh` 检查 Compose 状态、health、doctor、控制台页面、通话列表、配置接口与环回命令提示，全部通过。

## 5. 转人工与坐席不可达即时回切

- 坐席已注册时 `POST /api/calls/{callId}/transfer` 返回 `{"callId","jobUuid","bLegUuid","state":"TRANSFERRING"}`，FreeSWITCH 日志出现 `bgapi originate ... {origination_uuid=...,bridge_to=...}user/1002 1000 XML default`。
- 坐席 `1002` 未注册时即时回切实测（callId `ace17612-9cb2-4beb-832e-5eb9b5bc8841`）：
  - `POST /api/calls/{callId}/transfer` → `409 Conflict`（转人工不可执行，已回切）
  - 回切后 `state=LISTENING`、`status=ACTIVE`、`endedAt=null`，A-leg 存活且 `audio_fork` 未中断
  - `turns` 新增 `role=system`、`playback_status=FAILED`、`text="坐席暂不可达，已返回 AI 会话"`
- 根因与修复：`bgapi originate` 的 `USER_NOT_REGISTERED` 是异步失败，且提前 `killAudio` / `audioForkStop` 会移除 FreeSWITCH 媒体 bug 导致 `silence_stream` 播放结束、A-leg 挂断。现改为 originate 前通过 `EslGateway.isExtensionRegistered()` 同步查 `show registrations`，并仅在 B-leg 应答后停 `audio_fork` 再 `uuid_bridge`；单测覆盖两条失败路径。

## 6. 逐卡提交记录

| 卡 | commit | 内容 |
| -- | ------ | ---- |
| P0 | `0a174b1` | P0 音频环路基线落地与实测通过 |
| docs | `20b6ffa` | 项目画像与变更任务卡 |
| T1 | `cbbe6e1` | 配置热加载与静默超时清理 |
| T2 | `aad24e6` | AI 三薄接口与 `query_order` 工具调用 |
| T2b docs | `24960ff` | 补充在线模型适配器卡 |
| T2b | `8c01777` | 在线模型适配器与客户端工厂 |
| T3 | `14c406a` | `CallSession` 接入 AI 管线与状态机留档 |
| T4 | `30671c7` | `originate + uuid_bridge` 转人工与挂断回切 |
| T5 | `60a62ae` | 操作配置前端与转人工控制接口 |
| T6 | 本卡提交 | 兜底降级、覆盖率、验收脚本与文档收口 |

## 7. 外部依赖边界

- 未接入运营商 SIP Trunk 与真实手机号。
- 在线模型（百炼 Fun-ASR / qwen-plus / 豆包 seed-tts）需真实密钥与网络，本环境以 `offline-fallback` 验证全链路；单测通过本地 `HttpServer` 验证 OpenAI SSE 解析。
- 坐席 `1002` 真实注册后的桥接与挂断回切需软电话或双 UA 复测；单测已覆盖 `onAgentAnswered` / `onAgentHangup` 状态迁移与 `audio_fork` 重挂。
