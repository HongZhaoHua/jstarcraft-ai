# com.jstarcraft.ai.agent 契约（MODULE.md）

> 动这个模块之前阅读。只写长期稳定的内容：核心接口、核心类的职责与关系，仍然生效的设计决策。未处置的问题放同目录的 ISSUES.md。

## 1. 定位与边界

本模块由包 `com.jstarcraft.ai.agent` 及其子包 `api`、`api.message`、`api.tool`、`solon`、`ai4j` 组成，负责驱动一次完整的智能体思考：把模型、对话历史、技能、记忆和工具组织成 ReAct 循环，直到产出最终回复。

它不负责的事：

- 对话历史的持久化。`LlmMessage` 是瞬态的协议形态。
- 大模型客户端的装配。solon-ai 的 `ChatModel` 传给 `SolonAgentBrain`，ai4j 的 `IChatService` 和模型名传给 `Ai4jAgentBrain`，都由使用方构建。
- 业务工具的实现。使用方在自己的模块里写 `@ToolCommand` 方法，本模块只负责扫描和调用。
- 记忆的存储。业务方实现 `AgentMemory`。

## 2. 核心接口与核心类

### 思考

**AgentBrain**
- 角色：大脑的契约，对模型推理层做的防腐层，不依赖具体框架。
- 职责：`think(context, messages)` 和带轮次参数的 `think(context, messages, rounds)` 执行一次完整思考，返回助手的最终回复。`addListener`、`removeListener` 管理监听器。`messages` 是对话历史和当前用户消息，不含系统消息。
- 相关：`AbstractAgentBrain` 实现循环，`SolonAgentBrain`、`Ai4jAgentBrain` 提供具体的模型调用。

**AbstractAgentBrain**
- 角色：思考循环的模板。
- 职责：每轮先调 `reason` 做一次模型调用，取回助手消息和这次调用的用量。回复里没有工具调用，它就是最终回复；有工具调用，就走 `action`。循环最多 `rounds` 轮，用尽时抛 `AgentBrainException`。`reason` 抛出的异常原样向上抛。
- 相关：子类只实现 `reason`，返回 `KeyValue<LlmMessage, LlmUsage>`，键是助手消息，值是用量。它向 `AgentContext` 取工具集和系统消息，用 `ToolInvoker.execute` 执行工具，并通知 `AgentBrainListener`；每轮的用量随 `onReason` 交给监听器。

**AgentBrainException**
- 角色：思考失败。
- 职责：只表示轮次用尽后模型仍没有给出最终回复。它是 `RuntimeException`，由调用方捕获并决定怎么恢复。

**AgentBrainListener**
- 角色：思考过程的观察者。
- 职责：五个回调 `onBegin`、`onReason`、`onAction`、`onEnd`、`onException`，都有默认的空实现。回调里抛出的异常被大脑捕获并记警告，不影响思考。
- 用量审计：`onReason` 的最后一个参数是本轮模型调用的 `LlmUsage`，每次模型调用回调一次。服务方没有返回用量时它是 null。按轮记录还是累加，由监听器自己决定。
- 相关：`LoggingAgentBrainListener` 是现成的日志实现，推理日志里带用量。

**SolonAgentBrain**
- 角色：`AgentBrain` 在 solon-ai 上的实现。
- 职责：只实现 `reason`。把 `LlmMessage` 翻译成 solon 的 `ChatMessage`，按 `ToolInvoker` 的名称、描述和 inputSchema 构建 solon 的工具描述，关闭 solon 的自动工具调用，调用 `ChatModel`，再把回复翻译回 `LlmMessage`、把 `ChatResponse` 的 `AiUsage` 翻译成 `LlmUsage`。模型调用出错时记日志，并包成 `RuntimeException` 抛出。
- 相关：构造器接收使用方装配好的 `ChatModel` 和轮次上限。

**Ai4jAgentBrain**
- 角色：`AgentBrain` 在 ai4j 上的实现。
- 职责：只实现 `reason`。把 `LlmMessage` 翻译成 ai4j 的 `ChatMessage`，按 `ToolInvoker` 的名称、描述和 inputSchema 构建 ai4j 的 `Tool`，打开 ai4j 的 `passThroughToolCalls`，调用 `IChatService`，再把回复翻译回 `LlmMessage`、把 `ChatCompletionResponse` 的 `Usage` 翻译成 `LlmUsage`。模型调用出错时记日志，并包成 `RuntimeException` 抛出。与 solon 版不同的四处：
  - 没有工具时不带 `tools` 字段。
  - 文本为 null 的消息按空串发送。
  - 响应里没有候选回复时抛 `IllegalStateException`，不把空消息当成回复。
  - 用户消息带音频内容块时抛 `UnsupportedOperationException`。
- 相关：构造器接收使用方装配好的 `IChatService`、模型名和轮次上限。

### 认知

**AgentContext<T extends AgentMemory>**
- 角色：思考时用的认知上下文。
- 职责：持有基础指令、长期记忆、技能目录和全部业务工具，后两者按名称索引。对外提供四样东西：
  - `getTools()`：当前可用的工具集。技能目录为空时没有工具；否则一定有内置的 `activate_skill`，再加上已激活技能声明的、名称能对上的工具。
  - `buildSystemMessage()`：系统消息，由基础指令、已激活技能的指令、记忆文本三段拼成。
  - `activateSkill(name)`：内置工具。先校验技能存在且配置了指令，再写激活态。
  - `activeSkill()`：当前激活的技能，没有则返回 null。
- 相关：构造时用自己的 `activateSkill` 方法构建 `ToolInvoker`。

**AgentSkill**
- 角色：技能的契约。
- 职责：`getName()` 是路由键，`getDescription()` 是技能目录里的一行，`getInstruction()` 是指令全文，`getTools()` 是工具名单。
- 相关：`getTools()` 里的名称要与 `ToolInvoker.getName()` 一致，工具才会进入工具集。

**AgentMemory**
- 角色：业务长期记忆的契约。
- 职责：`toPrompt()` 把记忆渲染成可注入系统消息的文本。`getSkill()`、`setSkill()` 存取激活的技能名，默认实现是返回空串、不做任何事；需要跨会话记住技能的实现要覆写它们。
- 相关：`AgentContext` 激活技能时同时写实例字段和记忆。`ToolInvoker` 执行工具时把它注入给工具方法。

### 工具

**ToolInvoker**
- 角色：一个可以交给大模型调用的工具。
- 职责：构造器私有，只能经 `valueOf(target, method)` 从 `@ToolCommand` 方法构建，或经 `scan(modules)` 批量构建。构建时确定参数契约：
  - 标了 `@ToolVariable` 的参数由模型填值。没标的按类型注入，类型只能是 `AgentContext` 或 `AgentMemory` 的子类型。
  - 所有变量都是简单类型的是扁平模式，没有模型变量时也是扁平模式，inputSchema 是没有属性的空对象；恰好一个复杂类型的是嵌套模式。两种都不是，构建失败。
  - 同时推导 inputSchema 和 outputSchema。outputSchema 目前只推导，不广播。
- `execute(context, id, json)` 解析参数、绑定、反射调用，把结果收口成 TOOL 消息。内部的任何异常都转成 TOOL 消息，不向外抛。
- `parse(json)` 把模型给的参数解析成统一的键值表，供 `execute` 绑定和历史回放使用。扁平模式按变量名把值转成各参数的声明类型；嵌套模式把载荷挂在载荷的变量名下。
- `scan(modules)` 返回按名称索引的工具表，重名时后者覆盖前者并记警告。
- 相关：`AgentContext` 按名称索引它，`AbstractAgentBrain.action` 调用它，`SolonAgentBrain` 把它的元数据转成 solon 的工具描述，`Ai4jAgentBrain` 把它装进 ai4j 的 `Tool`，inputSchema 的携带方式见第 4 节第 14 条。

**ToolParameter**
- 角色：一个方法参数或载荷字段的绑定元数据。
- 职责：只保存位置、名称、泛型类型和注解四项，其余由此派生：是不是模型变量、是不是简单类型、是否必填、描述。名称只取 `@ToolVariable` 的 name，为空时构建失败，不取 Java 参数名或字段名。`convertValue` 把模型给的值转成目标类型，转换不了时直接抛出。

**@ToolModule、@ToolCommand、@ToolVariable**
- 角色：把普通方法声明成工具的三个注解。
- 职责：
  - `@ToolCommand` 标在方法上。name 缺省取方法名，description 必填。`ToolInvoker.scan` 靠它识别工具。
  - `@ToolVariable` 标在参数上，表示模型要填的变量；标在字段上，表示嵌套载荷的一个属性。name 必填，是对模型广播的入参名；required 缺省 false。
  - `@ToolModule` 标在类上，只是标记，本模块的主代码不读取它。

### 消息

**LlmMessage**
- 角色：与大模型通信的一条消息。
- 职责：四个角色 SYSTEM、USER、ASSISTANT、TOOL，只能经静态工厂创建：`ofSystem`、`ofUser`、`ofAssistant`、`ofTool`。工厂的参数就是该角色的全部合法字段。读取按角色设防：`getContentBlocks()` 只对 USER 和 ASSISTANT 开放，`getToolCalls()` 只对 ASSISTANT，`getToolId()` 只对 TOOL，用错角色抛 `UnsupportedOperationException`；返回 null 表示这个字段缺省。`getText()` 对所有角色开放。
- 相关：它是思考循环的工作消息和返回值，`SolonAgentBrain`、`Ai4jAgentBrain` 分别在它和各自框架的消息之间双向翻译。

**LlmToolCall、LlmContentBlock、LlmContentType、LlmRole**
- `LlmToolCall`：模型发起的一次工具调用，含 `id`、`name` 和 JSON 字符串形式的 `arguments`。
- `LlmContentBlock`：消息里的非文本内容，类型是 Text、Image、Video、Audio 之一，`content` 是地址或文本。

**LlmUsage**
- 角色：一次模型调用的用量，与框架无关的值对象，放在消息包 `api.message` 里，但不是消息。
- 职责：只承载四个计数，只能经静态工厂 `of(totalTokens, outputTokens, inputTokens, cacheHitTokens)` 创建，构造器私有。
  - `getTotalTokens()`：全部 token，本次调用消耗的 token 总数。
  - `getOutputTokens()`：输出 token，模型生成的部分。
  - `getInputTokens()`：输入 token，送入模型的提示词。
  - `getCacheHitTokens()`：缓存命中总量，输入 token 里命中提示词缓存的部分，计入 `getInputTokens()`。
- 相关：`LlmMessage` 不携带它。`SolonAgentBrain`、`Ai4jAgentBrain` 各自在 `reason` 里把框架的用量翻译成它，`AbstractAgentBrain` 再经 `AgentBrainListener.onReason` 交给监听器。翻译时全部、输出、输入分别取框架的总、完成、提示词 token，缓存命中取缓存读取的 token（ai4j 没有缓存明细时为 0）；服务方没有返回用量时为 null。口径的依据见第 4 节第 17 条。

## 3. 协作关系

一次 `think` 的过程：

1. 调用方构建 `AgentContext`，传入指令、记忆、技能，以及 `ToolInvoker.scan` 得到的工具表；再把对话消息交给 `AgentBrain.think`。
2. 大脑新建工作消息，在第 0 位放一条 `context.buildSystemMessage()`。
3. 每一轮，`reason`（`SolonAgentBrain` 或 `Ai4jAgentBrain`）把 `context.getTools()` 的元数据广播给模型，取回一条助手消息和这次调用的用量；用量随 `onReason` 交给监听器。
4. 回复里没有工具调用，思考结束，这条就是最终回复。
5. 有工具调用时，`action` 先检查本轮所有工具名是否都在工具集里。有不在的，本轮一个都不执行，给每个调用回一条报错的 TOOL 消息；全部合法才逐个 `ToolInvoker.execute`。
6. 助手消息和工具结果追加进工作消息，然后刷新第 0 条系统消息，进入下一轮。

三条贯穿全程的约束：

- **系统消息只由大脑维护。** 调用方传的 `messages` 里不要放系统消息。
- **工具集和系统消息每轮重新取。** 工具执行可能触发 `activate_skill`，激活的技能变了，可用的工具和系统消息都要跟着变，所以刷新必须在行动之后、下一轮推理之前。
- **激活技能要单独占一轮。** 第 5 步的校验用的是行动开始时的工具集，里面还没有新技能的工具。`activate_skill` 和新技能的工具放在同一轮，整轮都会被拒绝，连 `activate_skill` 也不执行。

## 4. 设计决策

以下各条中，第 1 到 12 条整理自代码注释，第 13 条是维护者的决定。除第 7 条外，注释里没有记录决策日期：第 1 到 10 条录入于 2026-12-10，第 11 到 13 条录入于 2026-12-11。第 14 到 16 条录入于 2026-12-11，整理自实现 `Ai4jAgentBrain` 时对 ai4j 2.8.1 的实测。第 17 条录入于 2026-12-11，通道由维护者决定，载体和 null 的语义是实施时定的。第 6 条于 2026-12-12 由维护者改定：`@ToolVariable` 的 name 改为必填。第 18 条录入于 2026-12-13，是维护者的决定。

**1. 工具由思考循环执行，solon 只做单次推理**
- 决定：`SolonAgentBrain` 关闭 solon 的自动工具调用，工具的执行统一走 `AbstractAgentBrain.action` 和 `ToolInvoker.execute`。
- 理由：思考循环属于框架无关的契约，不能交给某个具体框架执行；工具调用还需要本模块的参数绑定和上下文注入。
- ai4j 同理：`Ai4jAgentBrain` 打开 `ChatCompletion` 的 `passThroughToolCalls`，ai4j 收到工具调用后只回传、不执行。ai4j 2.8.1 的 12 个对话服务实现都读取这个开关（2026-12-11 核对源码）。

**2. 行动前先全量校验，再逐个执行**
- 决定：一轮里有任何一个工具不在工具集里，本轮所有工具都不执行。
- 理由：边检查边执行的话，发现非法工具时前面的已经执行完，无法回滚。

**3. 非法工具调用不中断循环**
- 决定：遇到非法工具时，给本轮每个调用都回一条 TOOL 消息说明情况，循环继续。
- 理由：每个工具调用都要有对应的结果，协议才完整；把纠正的机会交回给模型。

**4. 监听器的异常由大脑兜住**
- 决定：回调抛出的异常被捕获并记警告，思考照常进行。
- 理由：观察者不能打断思考主流程。

**5. `LlmMessage` 只经按角色的静态工厂创建，读取也按角色设防**
- 决定：不提供公开的全参构造器；不支持的角色读某个字段时抛异常。
- 理由：全参构造器保证不了角色和字段的配对。null 表示“这个字段缺省”，异常表示“用错了角色”，两种情况不混在一起。

**6. `@ToolVariable` 的 name 必填，入参名不取自 Java 参数名或字段名**
- 决定：标在参数上和标在载荷字段上，都显式写 name。写成空白的在构建 `ToolInvoker` 时抛 `IllegalStateException`，不回退 Java 参数名或字段名。编译配置不需要 `-parameters`。
- 理由：name 是对模型广播的入参名，属于工具契约。取自 Java 名字的话，重命名参数或字段，模型看到的 Schema 就跟着变；参数名还只有开了 `-parameters` 才留在字节码里，换一种编译器或构建工具，要么 Schema 里出现 `arg0` 这样的名字，模型没法正确填参，要么构建失败。
- 代价：注解里多写一个 name，多数情况下与参数名或字段名相同。
- 日期：2026-12-12，维护者的决定。
- 依据：`ToolVariable`、`ToolParameter.of`、`ToolParameter.ofField` 的注释，`ToolInvokerTestCase.testBuildFailure`、`testUnnamedParameters`。

**7. 扫描走目标类，调用走代理壳**
- 决定：`ToolInvoker.valueOf` 的 `target` 必须原样传入 Spring 的 Bean，带着 CGLIB 代理壳；装配侧不许剥壳。只支持 CGLIB 代理。
- 理由：方法注解只在目标类上，所以 `scan` 用目标类找方法；而目标类的方法在代理实例上调用会进入拦截器，`@Transactional` 这类增强照常生效。剥了壳传入，事务会无声失效，而且扫描照样能过，很难发现。
- 日期：2026-11-26，注释里记录的核实日期。

**8. `required` 缺省为 false**
- 决定：`@ToolVariable` 的参数默认是可选的，只给每次调用都必须提供的参数显式标 true。
- 理由：可选的筛选条件标成必填，模型只能编造取值，比如给位置标识一个字面量 `"null"`。

**9. 缺席字面量在解析前归一为 null**
- 决定：模型给出的 `"null"`、`"undefined"` 忽略大小写和首尾空白，在解析前换成 null，顶层参数、对象字段的值和数组的元素都适用。
- 理由：字符串型参数收到 `"null"` 时原样透传，会被当成真实的取值。

**10. 嵌套 Schema 的推导深度上限是 2**
- 决定：递归推导 POJO 字段的 Schema 时，深度超过 2 就退化成不含属性定义的 object。
- 理由：类型自引用会让递归停不下来。

**11. 参数重名在构建期失败**
- 决定：两个参数的变量名相同时，`ToolInvoker.valueOf` 抛 `IllegalStateException`，提示里点名重复的参数名。变量名取 `@ToolVariable` 的 name。
- 理由：参数按名索引，重名会让后一个覆盖前一个，实参数组填不满。
- 依据：`ToolInvoker.valueOf` 的注释，`ToolInvokerTestCase.testBuildFailure`。

**12. 扁平模式的参数在 parse 阶段转成声明类型**
- 决定：扁平模式下 `ToolInvoker.parse` 按键名找到对应的 `@ToolVariable` 参数，把模型给的值转成该参数的声明类型。没有对应变量的键原样保留，绑定时不会取用。
- 理由：扁平模式的 Type 只有 HashMap，解析不出各参数的声明类型。比如 JSON 里的 100 是 Integer 而参数要 Long，枚举名是 String。
- 依据：`ToolInvoker.parse` 的注释，`ToolInvokerTestCase.testExecute`。

**13. 枚举入参不做特殊处理**
- 决定：`ToolParameter.convertValue` 只把缺席字面量（`"null"`、`"undefined"`）归一为 null，其余取值原样交给 `ConversionUtility`。枚举入参是空白或非法取值时不视同缺席，也不另给纠正指引，转换直接失败，由 `ToolInvoker.execute` 转成工具消息回给模型。
- 理由：让工具快速失败，不为某一种类型加兜底。可选值已经写在 inputSchema 的 `enum` 里，模型看得到。
- 代价：失败原因是 `ConversionUtility` 的原始报错，没有统一的格式。空白取值的报错里带着类的全名（2026-12-11 实测）。
- 日期：2026-12-11，维护者的决定。
- 依据：`ToolParameter.convertValue` 的注释，`ToolInvokerTestCase.testExecute`。

**14. `Ai4jAgentBrain` 不把 inputSchema 转成 ai4j 的强类型，装不下的键在序列化时补回**
- 决定：每个 `ToolInvoker` 的 inputSchema 解析成节点后装进 `SchemaParameter`，属性和数组的元素各是一个 `SchemaProperty`。类型化字段只承载它装得下的键（`type`、`properties`、`required`、`description`、`enum`、`items`），其余的键原样留在 `rest` 里，由 `@JsonAnyGetter` 标注的 `getRemainder()` 在序列化时补回。
- 理由：`Tool.Function.Parameter` 是强类型，装不下 inputSchema。实测按它转换，数组型 Schema 只剩 `type`，顶层的 `description` 和嵌套对象的 `properties`、`required` 会丢，带 `additionalProperties` 的连转换都失败。而 ai4j 的各个对话服务用三种方式序列化请求，这一种写法能同时照顾到：Jackson 和 fastjson2 都认 any-getter，输出与 inputSchema 原文一致；Gson 只认字段，得到类型化视图。
  - 用 Jackson 的：OpenAi、Zhipu、DeepSeek、Doubao、Lingyi、Minimax、Moonshot、Baichuan、Hunyuan、Anthropic。
  - 用 fastjson2 的：Ollama。
  - 用 Gson 的：DashScope，经它依赖的 SDK。
- 写法上的三个约束，缺一个都会在某种序列化器下丢键或输出垃圾：
  - any-getter 的方法名要带 `get` 前缀，fastjson2 只认这种写法。
  - `rest` 标 `transient`，Gson 才不会把它当成字段输出；它又不能和 getter 同名，fastjson2 会把 transient 字段和与它同名的 getter 一起忽略。
  - `rest` 的值是普通集合。fastjson2 和 Gson 都不认识 Jackson 的节点类型，会把节点当成普通对象输出。
- 代价：DashScope 拿到的是类型化视图，数组型 Schema 只剩 `type`，与 ai4j 自带的工具在该服务下相同。继承自 ai4j 的 `equals`、`hashCode` 和 `enforceStrictSchema()` 不认识 `rest`；ai4j 只对它自带的工具调用 `enforceStrictSchema()`。
- 日期：2026-12-11。
- 依据：ai4j 2.8.1 的源码（`McpToolConversionSupport.convertInputSchema`、`ToolUtil.applyStrictMode`、各个 `IChatService` 实现里的序列化调用）和 dashscope-sdk-java 2.19.0 的字节码（`JsonUtils` 基于 Gson）。Jackson 和 fastjson2 两条由 `Ai4jAgentBrainTestCase.testToolSchema` 覆盖；另用回环地址上的假服务驱动 `OpenAiChatService`、`ZhipuChatService`、`AnthropicChatService`、`OllamaAiChatService` 做过实测，Gson 下的输出用一次性探针实测过，这两部分没有进入用例。

**15. 发给 ai4j 的消息文本不取 null**
- 决定：`Ai4jAgentBrain` 翻译消息时，文本为 null 一律按空串发送，四种角色一样。
- 理由：ai4j 的 `Content` 在 `text` 为 null 且没有多模态内容时，序列化抛 `Invalid content state`。只带工具调用的助手回复文本就是 null，异常对象不带提示时工具结果的文本也是 null，这两种消息要到回放它们的下一轮请求才出错。`ChatMessage.withAssistant(null, 调用)`、`withTool(null, 标识)` 都不能直接用。
- 代价：这类消息的正文在请求里是空串，不是省略。
- 日期：2026-12-11。
- 依据：ai4j 2.8.1 `Content.java` 的 `toJson()`；`Ai4jAgentBrain.toContentText` 的注释；`Ai4jAgentBrainTestCase.testReason`、`testThink`。

**16. ai4j 版不翻译音频内容块**
- 决定：用户消息带 `Audio` 内容块时，`Ai4jAgentBrain` 抛 `UnsupportedOperationException`。
- 理由：ai4j 的 `Content.MultiModal` 只有文本、图片、视频三种。悄悄丢掉会让模型少看到内容，而调用方不知道。
- 代价：带音频的对话不能用 ai4j 版的大脑。
- 日期：2026-12-11。
- 依据：ai4j 2.8.1 的 `Content.MultiModal.Type`；`Ai4jAgentBrain.toUserPrompt`；`Ai4jAgentBrainTestCase.testReasonFailure`。

**17. 用量经监听器带出，`reason` 以键值对带回**
- 决定：用量是模型调用的元数据，独立成值对象 `LlmUsage`，不放进 `LlmMessage`。适配层的 `reason` 返回 `KeyValue<LlmMessage, LlmUsage>`，键是助手消息，值是这次调用的用量。`AbstractAgentBrain` 每轮把用量原样交给 `AgentBrainListener.onReason`，自己不累加。服务方没有返回用量时用量是 null，不补成 0。
- 理由：`LlmMessage` 的工厂参数是该角色的全部合法字段（第 5 条），用量不属于任何一个角色。一次 `think` 有多次模型调用，逐次交给监听器，做用量审计的一方既能按轮记录，也能自己累加。null 和 0 的含义不同，补成 0 会让审计把“服务方没给”记成“没有消耗”。
- 口径：缓存命中是输入的一部分。solon-ai 4.1.1 的 `AiUsage.promptTokens` 含缓存读写，Anthropic 方言已把它归一为 `input_tokens` 加缓存创建和缓存读取；ai4j 2.8.1 的 `AnthropicChatService.toUsage` 也把这两项并入 `promptTokens`。所以两个适配器都按“全部取总 token、输出取完成 token、输入取提示词 token、缓存命中取缓存读取 token”翻译。
- 代价：
  - `onReason` 多一个参数，`reason` 的返回类型变了。没标 `@Override` 的旧四参 `onReason` 编译能过，但不再被调用；标了的，以及自定义的 `AbstractAgentBrain` 子类，编译报错。
  - ai4j 2.8.1 的 `Usage` 从 `prompt_tokens_details.cached_tokens` 取缓存命中。服务方把缓存命中放在别的字段时（Moonshot 的顶层 `cached_tokens` 除外），ai4j 版拿到的缓存命中是 0。
- 日期：2026-12-11。
- 依据：solon-ai-core 4.1.1 的 `AiUsage.java`（字段注释），ai4j 2.8.1 的 `Usage.java`、`UsageDetails.java`、`AnthropicChatService.toUsage`；`AgentBrainListenerTestCase.testListenerLifecycleAndFaultIsolation`、`SolonAgentBrainTestCase.testReason`、`Ai4jAgentBrainTestCase.testReason`、`Ai4jAgentBrainTestCase.testThink`。

**18. 没有模型变量的工具按扁平模式构建**
- 决定：`@ToolCommand` 方法只有上下文注入参数时，`ToolInvoker.valueOf` 不判为构建失败，按扁平模式构建：type 是 HashMap，inputSchema 是没有属性的空对象 `{"type":"object","properties":{}}`，执行时只按类型注入上下文，模型给的参数一律不参与绑定。
- 理由：清单、盘点这类工具不需要模型提供任何取值。原先的构建期判失败是为了防漏标 `@ToolVariable`，但漏标的参数不是 `AgentContext` 或 `AgentMemory`，前面的上下文注入类型校验已经拦下，这道判失败没有额外的保护作用。为了它给工具加一个用不上的入参，反而会诱导模型编造取值（第 8 条）。
- 代价：这类工具在模型看来没有参数可填，它做什么只能靠描述说明。
- 日期：2026-12-13，维护者的决定。
- 依据：`ToolInvoker.valueOf` 的注释，`ToolInvokerTestCase.testNoVariable`。
