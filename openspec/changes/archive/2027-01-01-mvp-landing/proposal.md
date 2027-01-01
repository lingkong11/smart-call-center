# Proposal: mvp-landing

## 范围

在已实测通过的 P0 音频环路基线上，补齐最小 MVP 的全部业务闭环：配置热加载与超时清理、ASR/LLM/TTS 三薄接口与 `query_order` 工具、会话状态机接入 AI 管线、基于 `originate` + `uuid_bridge` 的转人工与挂断回切、完整操作/配置前端、兜底降级与验收收口。

## 非目标

- 不接运营商 SIP Trunk，不拨打真实手机号；仅在本地分机 1001 / 1002 / 1000 闭环。
- 不引入 Redis、LiveKit、ACD 队列、坐席工作台或录音合规设施。
- 不新增第三方 Java 依赖；模型客户端基于 JDK HttpClient 与 Spring WebSocket Client。

## SHALL 行为

1. 系统 SHALL 在启动与保存配置时从 `app_config` 热加载提示词、VAD、路由与模型配置，密钥回显 `****`。
2. 会话 SHALL 在静默超过 `silenceTimeoutSeconds` 时释放资源并按兜底文案提示或挂机，不留孤儿会话。
3. 系统 SHALL 提供 `AsrClient` / `LlmClient` / `TtsClient` 三个可替换接口；未配置模型凭证时 SHALL 走确定性离线降级，保持呼入、外呼、打断、工具调用与转人工可运行。
4. `query_order` SHALL 通过 MyBatis-Plus 查询 MySQL `orders` 表，并将结果回填 LLM 上下文与 `turns` 留档。
5. AI 回复含转人工意图或用户按 DTMF `9` 时，SHALL 通过 `originate` 建立坐席 B-leg 并 `uuid_bridge` 到 A-leg；坐席挂断后 SHALL 保留 A-leg 与会话上下文并重新 `audio_fork` 回切。
6. 页面 SHALL 支持外呼、转人工、挂断、SSE 实时事件与逐轮字幕、通话历史查询、分组配置维护与自检展示。

## WHEN-THEN 验收

| 场景 | 验收条件 |
|---|---|
| 无模型凭证呼入 1000 | REGISTER 200、INVITE 200、听到提示音、SSE 事件有序、MySQL 留档 COMPLETED |
| 页面外呼 1001 | 返回 callId 与 jobUuid；接听后复用同一会话入口；挂断后留档 |
| 打断 | SPEAKING 期间 VAD 起话触发 killAudio + stop_play，队列清空，turns 记 barge_in=1 |
| 工具调用 | 询问订单触发 `query_order`，返回 `orders` 表真实记录 |
| 转人工与回切 | DTMF 9 触发 B-leg originate + uuid_bridge；坐席挂断后 A-leg 存活、state 回 LISTENING、transfer_count=1 |
| 配置热更新 | PUT /api/config 后立即影响新会话；GET 回显密钥为 `****` |
| 兜底 | 模型地址不可达时播报 fallback_text 并留档，不抛未捕获异常 |

## 审批记录

gate=G1+G2+G3 | by=用户 | channel=对话 | at=2026-12-31 | quote=按照规范循环跑剩下的任务，直到MVP全部落地完成；一卡一个commit | scope=P1–P4 全部 MVP 能力
