# [mvp-landing] T2b 在线模型适配器与客户端工厂

Change : mvp-landing
Spec   : proposal.md SHALL 3
目标   : 提供 OpenAI 兼容 SSE/Function Calling 与 ASR/TTS WebSocket 适配器，由工厂按配置选择在线或离线实现。
范围   : src/main/java/com/smartcallcenter/ai/OpenAiLlmClient.java, src/main/java/com/smartcallcenter/ai/WsAsrClient.java, src/main/java/com/smartcallcenter/ai/WsTtsClient.java, src/main/java/com/smartcallcenter/ai/AiClientFactory.java, src/test/java/com/smartcallcenter/ai/AiClientFactoryTest.java
不做   : 引入第三方云厂商 SDK；新增第三方 Maven 依赖；改动 schema.sql。
关键文件:
  - src/main/java/com/smartcallcenter/ai/AiClientFactory.java
  - src/main/java/com/smartcallcenter/ai/OpenAiLlmClient.java
  - src/test/java/com/smartcallcenter/ai/AiClientFactoryTest.java
验证命令:
  - mvn -q -Dtest=AiClientFactoryTest,OfflineAiClientsTest test
  - python /e/workspace/oh-my-skills/develop-loop-skill/scripts/dev_loop_lint.py --root . --staged
DoD:
  - [ ] 无凭证时工厂返回离线实现；配置 LLM 地址与密钥时返回 OpenAI 兼容客户端
  - [ ] 本地 HttpServer 模拟 OpenAI SSE 验证文本与 tool_calls 解析
  - [ ] 定向测试退出码 0，lint 零 block，提交独立 commit
依赖   : T2
风险   : 供应商 WS 帧格式差异通过可配置 JSON 字段兼容；网络异常统一降级到离线实现。
卡 id  : T2b
