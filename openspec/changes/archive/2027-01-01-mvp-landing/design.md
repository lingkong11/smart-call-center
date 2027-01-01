# Design: mvp-landing

## 模块边界

- `config.ConfigService`：读取/保存 `app_config`，启动与保存时刷新 `CallcenterProperties` 中的可变字段；密钥保存保持 `****` 与空值不覆盖语义。
- `ai`：`AsrClient`、`LlmClient`、`TtsClient` 三个薄接口 + `ToolRegistry` + `AiPipeline`。供应商实现与离线降级实现分离，业务层只依赖接口。
- `call.CallSession`：唯一会话权威，串行化单通通话的 ASR/VAD/LLM/TTS/打断/转人工；所有外部模型调用绑定 `Cancellation`，打断时取消。
- `fs`：`EslCommand` 保持纯函数；`BridgeTransferStrategy` 实现转人工，通过 ESL 事件回调驱动 B-leg 应答与挂断。
- `web`：REST + SSE + 同源静态页；所有写操作返回明确状态与错误信息。

## 关键契约

- `AsrClient.open(onPartial, onFinal, onError)` 返回 `AsrSession`，`accept(byte[] pcm)` 消费 20 ms s16le 帧；离线实现在尾点回调空字符串。
- `LlmClient.complete(messages, tools, cancellation)` 返回 `LlmReply(text, toolName, toolArgs)`；`ToolRegistry` 仅暴露 `query_order`，参数 JSON 含 `phone` 或 `order_no`。
- `TtsClient.synthesize(text, voice, onFrame, cancellation)` 逐帧回调 320 B PCM；离线实现生成 440 Hz 提示音，保证不依赖外部凭证也可听。
- `CallSession.onAgentAnswered(String bLegUuid)` 与 `onAgentHangup(String bLegUuid)` 由 `CallEventListener` 依据 `bridge_to` / `Unique-ID` 路由；`hangup_after_bridge=false` 保持 A-leg 存活。
- `POST /api/calls/{callId}/transfer` 返回 `{callId, jobUuid, bLegUuid, state}`，`state=TRANSFERRING`。

## 状态与错误

- 状态迁移遵循 README 状态机图；`CREATED → GREETING → LISTENING → THINKING → SPEAKING → LISTENING`，转人工为 `TRANSFERRING`，终态 `ENDED`。
- 模型异常不中断通话：记录 `system` turn 并把 `fallback_text` 合成提示音；ESL 命令异常记录 `FAILED` 事件但不让事件线程崩溃。
- 转人工上限 3 次，超限记录 `system` turn 并留在 AI 会话。

## 测试策略

- 每卡先写失败验收测试或扩展现有测试类，再实现；卡级执行 `mvn -q -Dtest=<TestClass> test`。
- 覆盖纯函数（ESL 命令、配置热加载、工具查询、VAD、状态机、转人工决策）与 Spring 上下文冒烟（含真实控制器与 MyBatis-Plus）。
- G4 执行 `mvn test` + `mvn verify`（JaCoCo）+ dev-loop lint `--dupes` + 容器级联调实测。

## 风险与回滚

- 风险：FreeSWITCH `uuid_bridge` 期间 `mod_audio_fork` 需暂停以释放媒体，回切时重新拉起；若 `CHANNEL_HANGUP_COMPLETE` 漏事件则由 `SessionRegistry` 定时清理兜底。
- 回滚：每卡独立 commit，保留 `feat/mvp-landing` 分支；异常用 `git revert` 逐卡回退，容器配置改动可 `docker compose down` 后重建。
