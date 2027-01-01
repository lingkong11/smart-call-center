# Spec: metrics-integration

## SHALL 行为

1. 通话级指标 SHALL 汇总振铃时长、接通时长、通话时长、总时长、方向、结束原因、转人工次数、打断次数、兜底次数、工具调用次数、检索命中次数与首次响应耗时，在挂机时一次写入。
2. 轮次级 SHALL 记录 asr_ms、llm_ms、tts_ms、retrieval_ms、first_token_ms、tokens_in、tokens_out、rag_hit 与 rag_chunk_ids。
3. 链路质量 SHALL 以只追加的事件流水记录首帧延迟、模型超时、重试与降级，并与通话级指标共用 trace_id。
4. 所有出进程的第三方调用 SHALL 经统一调用装饰器，覆盖 ASR、LLM、TTS、Embedding、呼前策略启用的线路交互与工具外部系统；日志含租户、通话标识、trace_id、供应商、接口、脱敏端点、请求响应摘要、状态、错误码、延迟、首字节耗时、token 与字节用量、重试次数和发生时间。
5. 日志 SHALL 排除 Authorization 与 API Key，手机号掩码，请求体仅记摘要与长度，PII 不落日志。
6. 指标与日志 SHALL 经异步内存队列批量落库，落库失败降级为本地文件追加，不阻塞 8 kHz 音频链路。
7. 控制台 SHALL 提供按租户、供应商、状态与耗时筛选的日志查询页、通话指标查询页与 CSV 导出。

## WHEN-THEN 验收

| # | WHEN | THEN |
|---|---|---|
| 1 | 一通含打断、工具调用与检索命中的通话挂机 | call_metrics 各计数字段与 turns 汇总一致，事件流水按 trace_id 可关联 |
| 2 | 任一模型或 Embedding 调用发生 | third_party_call_log 新增一行，含 latency_ms、first_byte_ms、status 与 trace_id |
| 3 | 请求头含 Authorization 或参数含 11 位手机号 | 日志中密钥不出现，手机号仅保留前 3 位与后 4 位，其余字段不记录明文 |
| 4 | 日志数据库写入失败 | 降级为本地文件追加并产生告警记录，实时通话无延迟劣化 |
| 5 | 管理员按供应商与状态筛选日志并导出 CSV | 结果与数据库记录一致，导出文件不含密钥与明文手机号 |
