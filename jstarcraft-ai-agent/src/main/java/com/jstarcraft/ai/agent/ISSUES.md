# com.jstarcraft.ai.agent 问题与待办（ISSUES.md）

> 动这个模块之前阅读。只放尚未处置的问题和待办，处置完成就删除那一条，不留完成记录；变更历史交给版本控制。长期稳定的契约放同目录的 MODULE.md。

## 1. 未处置问题

## 2. 待实施与待决

- **用真实的 `DashScopeChatService` 实测 `Ai4jAgentBrain`**（P3）。前置条件：给它加上 dashscope-sdk-java 依赖，它是 ai4j 的可选依赖，jstarcraft-ai-agent 的类路径里没有。已知情况：它经 SDK 的 Gson 序列化，工具只拿到类型化视图，数组型 Schema 只剩 `type`（见同目录 `MODULE.md` 第 4 节第 14 条）。目前只用一次性探针看过 Gson 的输出，没有驱动过真实的服务。

## 3. 处置纪律

- P1 先于任何行为修改；P2 随相关的重构一并处理；P3 顺带清理。
- 标【需确认意图】的条目，动手前先确认，不要当成默认事实。
