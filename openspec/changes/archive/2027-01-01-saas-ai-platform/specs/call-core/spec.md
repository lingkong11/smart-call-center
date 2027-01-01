# Spec: call-core

## 基线

MVP 已验证行为见 `openspec/changes/archive/2027-01-01-mvp-landing/proposal.md`：8 kHz s16le / 20 ms / 320 B PCM、状态机、VAD 打断、转人工与回切、兜底与静默超时。本能力保持上述行为不变，仅增加统一内核接入与指标埋点。

## SHALL 行为

1. 系统 SHALL 保留 8 kHz s16le、每帧 20 ms / 320 B 的 `/audio` WebSocket 契约，采样率与帧大小不随本 change 改变。
2. 会话状态机 SHALL 维持 CREATED → GREETING → LISTENING → THINKING → SPEAKING → LISTENING，转人工为 TRANSFERRING，终态为 ENDED。
3. 会话权威 SHALL 保持在单进程内存；挂机后通话记录、轮次与指标 SHALL 已落库，单进程宕机允许中断进行中通话但记录不丢。
4. VAD 打断 SHALL 执行 killAudio、清空播放队列、取消 TTS 流三步，并在轮次记录 barge_in=1。
5. 模型不可达或抛出异常 SHALL 播报兜底文案并记录 system 轮次，不向事件线程抛出未捕获异常。
6. DTMF 9 或 AI 转人工意图 SHALL 通过 originate 建立坐席 B-leg 并 uuid_bridge，坐席挂断后 SHALL 保留 A-leg、状态回 LISTENING 并重新 audio_fork，转人工上限 3 次。
7. 静默超过 silenceTimeoutSeconds SHALL 释放会话资源并按兜底文案提示或挂机，不留孤儿会话。
8. 实时链路 SHALL 经渠道适配层进入渠道无关 AI 内核，PCM 帧与 VAD 类型不得传入内核包。

## WHEN-THEN 验收

| # | WHEN | THEN |
|---|---|---|
| 1 | 本地分机 1000 呼入或页面外呼 1001 接听 | REGISTER 200、INVITE 200，SSE 事件有序，挂机后 calls 与 turns 落库 COMPLETED |
| 2 | SPEAKING 期间用户起话 | killAudio 与 stop_play 生效，播放队列长度为 0，turns 记 barge_in=1 |
| 3 | 模型地址不可达 | 播报 fallback_text，记录 system 轮次与失败日志，无未捕获异常 |
| 4 | 用户按 DTMF 9 | 建立 B-leg 并 bridge；坐席挂断后 A-leg 存活、state=LISTENING、transfer_count=1 |
| 5 | 静默持续超过配置阈值 | 会话被释放，无孤儿内存会话，calls 记结束原因 |
| 6 | 语音渠道触发 AI 对话 | 适配层仅传递文本与上下文对象，ai.core 与 knowledge 无音频类型依赖 |
