# Spec: delivery-ops

## SHALL 行为

1. 单机交付 SHALL 提供 docker compose 启动、就绪健康检查、离线镜像导出与 .env 模板。
2. doctor 自检 SHALL 覆盖 PostgreSQL 与 pgvector 扩展、Elasticsearch 连通性、FreeSWITCH ESL、mod_audio_fork、分机注册、模型供应商探测与 440 Hz 音频环回检出。
3. 私有化初始化 SHALL 提供固定单租户配置与知识库、分机初始数据脚本，运行不依赖平台侧 SaaS 服务。
4. 模型端点 SHALL 支持指向客户自备地址；无凭证时降级为离线确定性行为，保持呼入、外呼、打断、工具调用与转人工可演示。
5. G4 门禁 SHALL 维持 App 模块行覆盖率 ≥90%；RRF 融合、双路租户过滤、超时降级、双写与索引重建、Agent 工具循环属于纯逻辑必测范围，网络与容器适配类排除项经评审后写入 pom.xml。

## WHEN-THEN 验收

| # | WHEN | THEN |
|---|---|---|
| 1 | 在单机执行 compose 启动并运行 doctor 自检 | 全部探测项通过，440 Hz 环回脚本检出音频 |
| 2 | 在无外部模型凭证时执行外呼与打断 | 播报离线提示音，打断与转人工可运行，留档完整 |
| 3 | 导出离线镜像并在隔离环境加载启动 | 四容器启动成功，私有化初始化脚本生成单租户初始数据 |
| 4 | 执行 mvn verify 与覆盖率统计 | App 行覆盖率 ≥90%，纯逻辑类在统计范围内，排除项与评审记录一致 |
