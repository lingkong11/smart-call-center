# Tasks: mvp-landing

| 卡 | 内容 | 状态 | 依赖 |
|---|---|---|---|
| T1 | 配置热加载与静默超时清理 | in_review | 无 |
| T2 | AI 三薄接口与 query_order 工具调用 | in_review | 无 |
| T2b | 在线模型适配器与客户端工厂 | in_review | T2 |
| T3 | CallSession 接入 AI 管线与完整状态机留档 | in_review | T1, T2b |
| T4 | originate + uuid_bridge 转人工与挂断回切 | in_review | T3 |
| T5 | 操作/配置前端与 SSE 面板 | in_review | T3, T4 |
| T6 | 兜底降级、覆盖率、验收脚本与文档收口 | in_review | T5 |

每卡单会话可完成，改动控制在 400 行以内，完成后转 `in_review` 并提交独立 commit。

> 归档记录：2027-01-01 通过 `openspec archive mvp-landing --yes` 归档为 `2027-01-01-mvp-landing`。G4 全量复核与落地证据见 `evidence.md` 第 8、9 节；按安全边界，卡状态保留 `in_review`，不自动置为 `done`。
