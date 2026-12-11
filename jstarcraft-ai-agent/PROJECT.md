# jstarcraft-ai-agent（PROJECT.md）

> 动这个模块之前阅读。只写长期稳定的内容：模块的定位、结构、依赖。类的职责放各个包的 MODULE.md，未处置的问题放 ISSUES.md。

## 1. 定位

智能体层：在具体的大模型框架之上提供一套与框架无关的契约——思考循环 `AgentBrain`、认知上下文 `AgentContext`、技能 `AgentSkill`、长期记忆 `AgentMemory`、工具调用 `ToolInvoker`——以及基于 solon-ai 的一个实现 `SolonAgentBrain`。

它是类库，没有运行入口；对话模型 `ChatModel` 由使用方装配后经构造器传入。它不依赖 jstarcraft-ai 的另外五个模块，也不被它们依赖。核心类的职责与关系见 [MODULE.md](src/main/java/com/jstarcraft/ai/agent/MODULE.md)。

## 2. 结构

主代码在 `src/main/java/com/jstarcraft/ai/agent/` 下，共四个包。

| 包 | 放什么 |
|---|---|
| `api` | 契约与思考循环：`AgentBrain`、`AbstractAgentBrain`、`AgentContext`、`AgentMemory`、`AgentSkill`、`AgentBrainListener`、`LoggingAgentBrainListener`、`AgentBrainException` |
| `api.message` | 与大模型通信的消息模型：`LlmMessage`、`LlmRole`、`LlmContentBlock`、`LlmContentType`、`LlmToolCall` |
| `api.tool`（含子包 `api.tool.annotation`） | 工具调用：`ToolInvoker`、`ToolParameter`，注解 `ToolModule`、`ToolCommand`、`ToolVariable` |
| `solon` | solon-ai 适配：`SolonAgentBrain`，把推理阶段接到 solon 的 `ChatModel` |

测试在 `src/test/java`，用例和被测类同包：

- `api.AgentBrainListenerTestCase`：思考循环、监听器与轮次上限。
- `api.tool.ToolInvokerTestCase`：`ToolInvoker` 的 Schema 推导、参数绑定、构建期校验，以及 `scan` 与 CGLIB 代理的兼容。
- `solon.SolonAgentBrainTestCase`：推理阶段的消息与工具双向翻译、异常包装。

可复用的替身只有两个：`api.tool.MockToolModule`（各个模式的工具）和 `solon.MockChatModel`（按脚本回复的对话模型）。

## 3. 依赖

项目内：不依赖其他 jstarcraft-ai 模块，也没有模块依赖它。

外部库（编译范围）：

- `jstarcraft-core-common` 1.0：提供 `StringUtility`、`ClassUtility`、`TypeUtility`、`ConversionUtility`、`JsonUtility`。Jackson 2.13.3 也由它带入，本模块的 pom 没有直接声明 Jackson。
- `solon-ai` 4.1.1：只有 `solon` 包使用。
- `spring-core`：`ToolInvoker` 和 `ToolParameter` 用到 `ClassUtils`、`AnnotationUtils`，测试用到其中的 ASM 与 CGLIB。pom 没有直接声明它，它进入编译类路径的途径是 test 范围的 `spring-test` 5.1.6。所以它的版本解析为 5.1.6，而 `jstarcraft-core-common` 带入的其余 Spring 包是 5.3.13。
- Lombok 1.18.22（provided）：`api.message` 的三个类使用。
- slf4j：日志，由其他依赖传递带入。

pom 还声明了 `jstarcraft-core-codec`、`redisson`、`ai4j`、`ai4j-agent`、`solon-ai-agent`，源码和测试里都没有对应的 import。

## 4. 构建与运行

- Java 8，Maven 构建，在根目录或本模块目录执行 `mvn install`。
- 编译器必须开 `-parameters`，pom 已配置。`@ToolVariable` 不写 name 时靠它取回 Java 参数名；缺了这个选项，这类参数在构建 `ToolInvoker` 时抛异常。
- 测试框架是 JUnit 4。测试不访问网络，不需要大模型地址、密钥和模型名：`SolonAgentBrainTestCase` 用 `MockChatModel` 代替真实的 `ChatModel`。
