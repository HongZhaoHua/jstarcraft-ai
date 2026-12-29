# jstarcraft-ai-agent（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

智能体层：在具体的大模型框架之上提供一套与框架无关的契约——思考循环 `AgentBrain`、认知上下文 `AgentContext`、技能 `AgentSkill`、长期记忆 `AgentMemory`、工具调用 `ToolInvoker`——以及两个实现：基于 solon-ai 的 `SolonAgentBrain` 和基于 ai4j 的 `Ai4jAgentBrain`。

它是类库，没有运行入口；大模型客户端由使用方装配后经构造器传入：`SolonAgentBrain` 接收 solon-ai 的 `ChatModel`，`Ai4jAgentBrain` 接收 ai4j 的 `IChatService` 和模型名。它不依赖 jstarcraft-ai 的另外五个子项目，也不被它们依赖。核心类的职责与关系见 [MODULE.md](src/main/java/com/jstarcraft/ai/agent/MODULE.md)。

## 2. 结构

主代码在 `src/main/java/com/jstarcraft/ai/agent/` 下，共五个包。

| 包 | 放什么 |
|---|---|
| `api` | 契约与思考循环：`AgentBrain`、`AbstractAgentBrain`、`AgentContext`、`AgentMemory`、`AgentSkill`、`AgentBrainListener`、`LoggingAgentBrainListener`、`AgentBrainException` |
| `api.message` | 与大模型通信的消息模型，以及单次调用的用量 `LlmUsage`：`LlmMessage`、`LlmRole`、`LlmContentBlock`、`LlmContentType`、`LlmToolCall` |
| `api.tool`（含子包 `api.tool.annotation`） | 工具调用：`ToolInvoker`、`ToolParameter`，注解 `ToolModule`、`ToolCommand`、`ToolVariable` |
| `solon` | solon-ai 适配：`SolonAgentBrain`，把推理阶段接到 solon 的 `ChatModel` |
| `ai4j` | ai4j 适配：`Ai4jAgentBrain`，把推理阶段接到 ai4j 的 `IChatService` |

测试在 `src/test/java`，用例和被测类同包：

- `api.AgentBrainListenerTestCase`：思考循环、监听器、用量审计与轮次上限。
- `api.tool.ToolInvokerTestCase`：`ToolInvoker` 的 Schema 推导、参数绑定、构建期校验，以及 `scan` 与 CGLIB 代理的兼容。
- `solon.SolonAgentBrainTestCase`：推理阶段的消息与工具双向翻译、用量翻译、异常包装。
- `ai4j.Ai4jAgentBrainTestCase`：推理阶段的消息与工具双向翻译、用量翻译、入参 Schema 的携带、异常包装、完整思考循环。

可复用的替身只有三个：`api.tool.MockToolModule`（各个模式的工具）、`solon.MockChatModel`（按脚本回复的对话模型）和 `ai4j.MockChatService`（按脚本回复的对话服务）。

## 3. 依赖

项目内：不依赖其他 jstarcraft-ai 子项目，也没有子项目依赖它。

外部库（编译范围）：

- `jstarcraft-core-common` 1.0：提供 `StringUtility`、`ClassUtility`、`TypeUtility`、`ConversionUtility`、`JsonUtility`。Jackson 2.13.3 也由它带入，本项目的 pom 没有直接声明 Jackson。
- `solon-ai` 4.1.1：只有 `solon` 包使用。
- `ai4j` 2.8.1：只有 `ai4j` 包使用。它的 pom 声明 Jackson 2.16.0，在本项目里实际解析为 `jstarcraft-core-common` 带入的 2.13.3。`Ai4jAgentBrainTestCase` 还直接用了它带入的 fastjson2，pom 同样没有声明。
- `spring-core`：`ToolInvoker` 和 `ToolParameter` 用到 `ClassUtils`、`AnnotationUtils`，测试用到其中的 ASM 与 CGLIB。pom 没有直接声明它，它进入编译类路径的途径是 test 范围的 `spring-test` 5.1.6。所以它的版本解析为 5.1.6，而 `jstarcraft-core-common` 带入的其余 Spring 包是 5.3.13。
- Lombok 1.18.22（provided）：`api.message` 的四个类使用。
- slf4j：日志，由其他依赖传递带入。

pom 还声明了 `jstarcraft-core-codec`、`redisson`、`ai4j-agent`、`solon-ai-agent`，源码和测试里都没有对应的 import。

## 4. 构建与运行

- Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`。
- `@ToolVariable` 的 name 必填，标在参数上和标在载荷字段上都要显式写。入参名取自注解，编译不需要 `-parameters`。
- 测试框架是 JUnit 4。测试不访问网络，不需要大模型地址、密钥和模型名：`SolonAgentBrainTestCase` 用 `MockChatModel` 代替真实的 `ChatModel`，`Ai4jAgentBrainTestCase` 用 `MockChatService` 代替真实的 `IChatService`。
