# jstarcraft-ai 编码规范

> 编码阶段开工前阅读。只写项目里实际一致、或已经决定要遵循的写法；旧代码不一致的地方登记在文末的“现状偏差”。与设计有关的内容放 [DESIGN.md](DESIGN.md)。

以下各条按主代码 340 个文件、测试 201 个文件的实际写法归纳，括号里是核对时的数量。`agent` 模块和旧五个模块写法不同的地方，按 `agent` 的写法写成规则，旧代码列在“现状偏差”里。

## 1. 命名

- **包**：`com.jstarcraft.ai.<模块>.<领域>`，全小写，没有例外。测试类的包和被测类一致。
- **接口**用领域名词：`DataModule`、`MathMatrix`、`Evaluator`、`AgentBrain`。
- **实现类**按特征命名：`DenseMatrix`、`RedisQualityAttribute`、`CpuEnvironmentContext`。没有 `*Impl`、`*Utils`、`*Helper` 后缀（都是 0）。
- **固定后缀**：抽象类 `Abstract*`，工厂 `*Factory`，配置器 `*Configurator`，转换器 `*Converter`，评估器 `*Evaluator`，异常 `*Exception`，工具类 `*Utility`。
- **方法**：
  - 读取用 `getXxx`、`isXxx`、`hasXxx`；写入用 `setXxx`；转换用 `toXxx`、`convertXxx`。
  - 执行一步流程用 `doXxx`：`doForward`、`doBackward`、`doCache`、`doTask`。
  - 创建对象：旧模块用 `makeXxx`（`makeMatrix`、`makeDenseModule`），`agent` 用 `ofXxx`、`valueOf`。同一个模块内保持一种。
  - `MathCalculator` 类型的参数一律叫 `mode`（62 处，没有例外）。
- **循环变量**用 `index`，多维时用 `row`、`column`、`position` 这类名字，不用 `i`、`j`、`k`（主代码里 `for (int i` 是 0 处）。循环上界先取到局部变量：`for (int index = 0, size = array.length; index < size; index++)`。
- **常量**全大写，单词间用下划线：`ACTIVATE_SKILL`、`SERIAL`。持有对象或数组的 `static final` 字段用小驼峰：`logger`、`manager`、`instances`。
- **枚举常量**全大写：`ModemCodec.JSON`、`MathCalculator.PARALLEL`、`LlmRole.SYSTEM`。
- **测试**：类名以 `TestCase` 结尾，套件以 `TestSuite` 结尾（170 个和 21 个）；测试方法以 `test` 开头，名字写场景而不是写断言（`testConvert`、`testSort`、`testReason`）；可复用的测试替身和数据样本以 `Mock` 开头。

## 2. 代码风格

- 缩进用 4 个空格，不用 Tab。
- 左大括号不换行。空方法体写成左大括号换行、下一行缩进后直接右大括号，中间不空行（107 处里 101 处）。
- 成员之间只空一行，没有连续两个空行。注释和它说明的声明之间不空行（715 处注释块，0 个例外）。
- 类里的顺序：常量和字段在前，构造器其次，方法在后。私有的嵌套辅助类放在文件末尾。
- 接口方法不写 `public`（237 处里 232 处）。
- 修饰符顺序用 `public abstract`、`static final`。
- 不用通配符 import（主代码 1743 个 import 里 0 个 `*`），几乎不用静态 import（只有 2 处 `java.lang.Math`）。import 的顺序是 `java`、`javax` 在最前，然后依次是 `org`、`com`、其他；组间空一行，组内按字母排序（只有 18 个文件的组内没排序）。
- 局部变量不加 `final`（0 处），参数也不加（只有 `math` 有 13 处）。创建泛型对象用菱形 `<>`（126 比 6）。
- 需要并行时，用 lambda 把任务提交给 `EnvironmentContext`（243 处）。不用 Stream API，主代码只有 `ToolInvoker.valueOf` 一处 `stream()`。
- 行宽没有硬性限制，超过 120 列的行很常见（94 个文件里有）。
- 源文件一律 UTF-8，不带 BOM。换行符没有统一，CRLF 和 LF 混用。
- 字段访问：赋值时写 `this.`（`agent` 全部如此，构造器里全项目都如此）；简单 getter 直接 `return 字段;`，不加 `this.`（153 处里 151 处）。
- Lombok 只在 `agent` 的 `api.message` 四个类上用（`@Getter`、`@ToString`、`@AllArgsConstructor`、`@NoArgsConstructor`），其他模块不依赖 Lombok。

## 3. 常用类型与工具

- 字符串工具用 `StringUtility`（`jstarcraft-core-common`）。格式化用 `StringUtility.format("…{}…", 参数)`，占位符是 `{}`（27 处）；判空用 `isBlank`、`isNotBlank`。不用 `String.format`（主代码只有 2 处）。
- 核心库的其他工具：类型和反射用 `ClassUtility`、`TypeUtility`，类型转换用 `ConversionUtility`，JSON 用 `JsonUtility`。
- 整数、浮点的紧凑集合用 fastutil（`IntSet`、`IntList`、`FloatList`）。
- 成对的值用核心库的 `KeyValue`、`Integer2FloatKeyValue`。
- `equals`、`hashCode`、`toString` 用 commons-lang3 的 `EqualsBuilder`、`HashCodeBuilder`、`ToStringBuilder`（`math` 19 个文件，`model` 48 个文件）。
- 数学函数多数用 commons-math3 的 `FastMath`（62 个文件）。`java.lang.Math` 也有 33 个文件在用，没有统一。
- 日志门面用 slf4j 的 `Logger` 和 `LoggerFactory`。

## 4. 日志与注释

- 注释写中文。
- 每个类型都要有类型注释，结尾是 `@author Birdy`。带作者标签的 288 个文件都是这个名字，没有别的写法。不写 `@version`。
- 类型注释的第一行是一句话摘要，详细说明放在 `<pre>` 里。字段和简单方法用单行注释 `/** 说明 */`。
- 接口和抽象方法必须写注释，带 `@param`、`@return`，每个标签都写说明。`agent` 的 19 处 `@param` 全部带说明。
- `agent` 里除简单 getter 外，方法都写注释，包括私有辅助方法（17 个里 16 个）。
- 覆写方法不写注释，靠 `@Override` 继承接口的说明（1492 处覆写里只有 2 处写了）。
- 日志：
  - 字段名一律叫 `logger`。
  - `agent` 的写法是规范：`private static final Logger logger = LoggerFactory.getLogger(当前类.class);`，调用前判断级别，如 `if (logger.isWarnEnabled())`。消息用中文，参数用 `StringUtility.format` 的 `{}` 传入。
  - 日志用得很少，全项目只有 9 个类获取过 logger。
- 异常信息用中文，说清错在哪里、应该怎么改。`agent` 的异常全部带说明，例如“方法{}未标注@ToolCommand,构建失败。”。

## 5. 测试

- 用 JUnit 4。
- 一个测试类通常只有一个用例，断言按顺序写在这一个方法里。行为能分成几块时才拆成几个场景用例，名字写场景，如 `testForward`、`testBackward`、`testIllegalArgument`。不要一个断言一个用例：旧五个模块带用例的 45 个类里，27 个只有 1 个用例，12 个有 2 个，超过 3 个的只有 `MatrixTestCase`、`MatrixUtilityTestCase`、`UnitNumberTestCase`、`ScalarIteratorTestCase` 四个。
- 一个接口的多种实现共用抽象测试基类：基类写 `@Test` 方法和断言，子类只覆写提供被测对象的工厂方法。
- 断言写 `Assert.assertEquals(...)` 这种带类名的形式，不用静态导入。匹配器用 hamcrest 的 `CoreMatchers` 配合 `Assert.assertThat`。不用 Mockito。
- 相等断言的惯用写法是 `Assert.assertThat(说明, 实际值, CoreMatchers.equalTo(期望值))`（旧测试里 141 处）。实际值的静态类型比较宽时也能用：`Map<String, Object>` 的取值配 `equalTo`，`Throwable` 配 `instanceOf`。这一点在 JDK 8、JUnit 4.13.1、hamcrest-core 1.3 下实测过，能编译，通过和失败都符合预期，不必退回 `assertTrue(... instanceof ...)`。
- 断言带说明，写清期望是什么。`agent` 的 60 处断言全部带说明。
- 测试数据放 `src/test/resources` 下和包路径对应的目录，用 `getClass().getResource(...)` 读取。
- 随机数在测试开头用 `RandomUtility.setSeed(...)` 固定种子，常用 `0L`。需要环境线程的用例整体放进 `EnvironmentFactory.getContext().doTask(...)`，再 `task.get()`。
- 外部依赖不用 mock 框架：旧模块连真实的服务，`agent` 用手写替身。
- 替身能少则少。可复用的替身和数据样本写成顶层的 `Mock*` 类，每个模块不超过 4 个（`data` 4 个，`math`、`model` 各 1 个，`evaluate`、`environment` 没有）。只在用例里用一次的小实现直接写在那里：只有一个抽象方法的接口用 lambda，方法多的用匿名类，如 `DataSorterTestCase` 里的 `new DataSorter() {...}`。
- 第三方框架的类型也手写替身。solon-ai 的 `ChatModel` 可以直接继承：构造器只要求 `apiUrl`、`model` 非空且能选到方言，覆写 `prompt(List<ChatMessage>)`、返回自己实现的 `ChatRequestDesc` 就能完全不联网。`ChatRequestDesc` 和 `ChatResponse` 是接口，没有默认方法，用不到的方法给空实现或抛 `UnsupportedOperationException`。写法见 `agent` 的 `MockChatModel`，请求和回复的替身是它的私有嵌套类。依据：solon-ai 4.1.1 的字节码（`javap`）和 `SolonAgentBrainTestCase` 的运行结果。
- ai4j 的 `IChatService` 是只有四个方法的接口，直接实现：`chatCompletion(ChatCompletion)` 按脚本返回回复并录下请求，用不到的三个重载抛 `UnsupportedOperationException`。写法见 `agent` 的 `MockChatService`。ai4j 的请求体由各个服务自己序列化，要检查实际广播的内容，用 `new ObjectMapper()` 把录下的 `ChatCompletion` 序列化后再比对，`OpenAiChatService` 内部就是这么做的。依据：ai4j 2.8.1 的源码和字节码（`javap`）。
- 测试方法上基本不写 javadoc（旧测试里只有 4 处），方法体内可以用 `//` 注释说明这一段在验证什么（181 个文件里 33 个有）。中间结果直接用 `System.out.println` 打印（`math`、`model` 的测试里有 69 处）。

## 6. 构建与提交

- 用 Java 8 编译（`source` 和 `target` 都是 1.8），Maven 构建，在根目录执行 `mvn install`。
- 版本统一是 1.0。模块间依赖在子 `pom.xml` 里显式写 `<version>1.0</version>`。新增第三方依赖，先在根 `pom.xml` 的 `dependencyManagement` 里登记版本。
- 根 `pom.xml` 有三处依赖排除，引入同类依赖时照做：`parquet-avro` 和 `deeplearning4j-core` 排除 fastutil，`hadoop-minicluster` 排除 `slf4j-log4j12`。
- 工程用 Eclipse 加 m2e，每个模块带 `.project` 和 `.classpath`。
- 分支和提交信息的约定在项目文件里找不到依据，暂不写。

## 7. 注意事项

**1. `@ToolVariable` 必须写 name，写成空白在构建期失败**
- 现象：`@ToolVariable` 不写 name 编译不过。写成空白串的，构建 `ToolInvoker` 时抛 `IllegalStateException`，提示里点名出问题的参数或字段。
- 原因：name 是对模型广播的入参名，属于工具契约。取自 Java 参数名或字段名的话，重命名参数或字段，模型看到的 Schema 就跟着变；参数名还只有开了 `-parameters` 才留在字节码里，换一种编译器或构建工具，Schema 里就会出现 `arg0` 这样的名字。
- 正确做法：标在参数上和标在载荷字段上，都显式写 name。编译配置不需要 `-parameters`。
- 依据：`ToolVariable`、`ToolParameter.of`、`ToolParameter.ofField` 的注释，`ToolInvokerTestCase.testBuildFailure`、`testUnnamedParameters`。

**2. 传给 `ToolInvoker` 的对象不要剥掉 Spring 代理**
- 现象：剥了壳再传入，工具方法上的 `@Transactional` 不生效，而扫描照样成功。
- 原因：扫描用的是目标类，调用走的是传入的实例。在代理实例上调用目标类的方法才会进入拦截器。
- 正确做法：把 Spring 的 Bean 原样传入。
- 依据：`ToolInvoker.valueOf` 的注释，`ToolInvokerTestCase.testScan`。

**3. int 和 float 互转用位运算接口，不要强转**
- 做法：用 `Float.intBitsToFloat` 和 `Float.floatToIntBits`。
- 原因：注释说明这样能防止精度丢失。
- 依据：`ScalarIterator` 的类注释，`jstarcraft-ai-math/README.md`。

**4. ND4J 的向量视图要先复制，再参与矩阵乘法**
- 原因：ND4J 的 gemm 不支持视图向量。
- 正确做法：乘之前把向量复制一份。
- 依据：`Nd4jMatrix` 的三处注释。

**5. 模型给出的 `"null"`、`"undefined"` 表示缺席**
- 做法：解析工具参数前，把对象字段的值和数组元素里的这两个字面量换成 null。
- 原因：字符串型参数收到 `"null"` 时如果原样透传，会被当成真实的取值。
- 依据：`ToolInvoker.normalizeAbsentLiterals`，`ToolInvokerTestCase.testAbsentLiteral`。
- 边界：只有这两个字面量算缺席，空白字符串不算。枚举入参留空或填了非法值时工具调用直接失败，不要为它另加“空白视同缺席”的处理。依据：agent 的 `MODULE.md` 第 4 节第 13 条。

**6. 发给 ai4j 的消息文本不能是 null**
- 现象：用 `ChatMessage.withAssistant(null, 工具调用)`、`withTool(null, 调用标识)`、`withSystem(null)`、`withUser(null)` 构造的消息，序列化请求时抛 `JsonMappingException`，提示 `Invalid content state`。
- 原因：`Content` 的 `text` 为 null 且没有多模态内容时，`@JsonValue` 标注的 `toJson()` 没有值可返回。
- 正确做法：文本先兜成空串再构造。只带工具调用的助手回复文本就是 null，要到回放它的下一轮请求才出错，容易漏掉。
- 依据：ai4j 2.8.1 `Content.java` 第 41 到 47 行；2026-12-11 在 Jackson 2.13.3 上实测。设计上的取舍见 agent 的 `MODULE.md` 第 4 节第 15 条。

**7. 验证 ai4j 的序列化行为，要用本模块实际解析到的 Jackson 版本**
- 现象：ai4j 2.8.1 的 pom 声明 Jackson 2.16.0，本模块解析出来的却是 2.13.3。
- 原因：`jstarcraft-core-common` 带入 2.13.3，与 ai4j 的依赖深度相同，`jstarcraft-ai-agent` 的 pom 里 `jstarcraft-core-common` 写在前面，Maven 取先声明的那一个。
- 正确做法：验证 ai4j 的请求体格式、注解是否生效时，在本模块的类路径上实测，不以 ai4j 的声明版本为准。
- 依据：`mvn dependency:tree -Dverbose=true` 的输出里，ai4j 的 2.16.0 标着 `omitted for conflict with 2.13.3`（2026-12-11）。

**8. 交给 ai4j 的对象可能被三种 JSON 库序列化**
- 现象：同一个对象，`OpenAiChatService` 等用 Jackson 序列化，`OllamaAiChatService` 用 fastjson2，`DashScopeChatService` 交给 SDK 的 Gson。只按 Jackson 的习惯写，在后两者手里会变形：fastjson2 不认不带 `get` 前缀的 `@JsonAnyGetter`，还把 transient 字段和与它同名的 getter 一起忽略；fastjson2 和 Gson 都不认识 Jackson 的节点类型，会把节点当成普通对象输出。
- 正确做法：要跨服务生效的数据，值用普通集合，不用 `JsonNode`；any-getter 的方法名带 `get` 前缀，并且不与任何 transient 字段同名。
- 依据：ai4j 2.8.1 的源码（`OpenAiChatService`、`OllamaAiChatService`、`DashScopeChatService`）和 dashscope-sdk-java 2.19.0 的字节码（`JsonUtils` 基于 Gson）；2026-12-11 在 fastjson2 2.0.43、Gson 2.8.9 上实测。写法见 `Ai4jAgentBrain.SchemaParameter`，用例是 `Ai4jAgentBrainTestCase.testToolSchema`。设计上的取舍见 agent 的 `MODULE.md` 第 4 节第 14 条。

## 8. 本项目接受的写法

- **为了挂序列化行为而继承第三方的数据类。** `Ai4jAgentBrain.SchemaParameter` 继承 ai4j 的 `Tool.Function.Parameter`，`SchemaProperty` 继承 `Tool.Function.Property`。ai4j 的字段类型是具体类，不继承就放不进去。继承来的 `equals`、`hashCode`、`enforceStrictSchema()` 用不到，代码也不依赖它们。不算被拒绝的遗赠，也不算纯数据类。依据：agent 的 `MODULE.md` 第 4 节第 14 条。

## 9. 现状偏差

旧代码里与上面的规范不一致的地方。新代码不要模仿，旧代码不要求一次改完。

1. **拼写**：`model` 的 `QuanntityEstimator` 应为 `QuantityEstimator`；`data` 的 `DataSpace` 等处把参数名拼成了 `Difinitions`，测试里也这样用。新代码不要沿用这两个拼写，要不要改名由维护者定。
2. **枚举常量**：`agent` 的 `LlmContentType` 用首字母大写（`Text`、`Image`、`Video`、`Audio`）。规范是全大写，同模块的 `LlmRole` 和测试里的 `MockToolModule.Order` 是对的。
3. **缩进**：`math` 的 `BitVector`、`ManhattanHashFunction`、`SimHashFamily`、`SimHashFunction` 四个文件用 Tab。规范是 4 个空格。
4. **修饰符顺序**：`environment` 的 `EnvironmentContext`、`EnvironmentThread` 和 `data` 的 `AbstractModule` 把 `public abstract` 写成了 `abstract public`，`data` 还有 14 处 `final static`。规范是 `public abstract`、`static final`。
5. **接口里的 `public`**：`data` 的 `CapacityArray`，`math` 的 `ScalarIterator`。规范是接口方法不写 `public`。
6. **import 排序**：18 个文件的组内没按字母排，如 `data` 的 `DataSpace`，`model` 的 `WeightLayer` 和多个 Vertex 实现。规范见第 2 节。
7. **字段访问**：旧模块不少方法体里直接写字段名赋值，如 `FloatArray`、`IntegerArray`、`MemoryQuantityAttribute`、`NDCGEvaluator`、`UnitNumber`、`Nd4jMatrix`。规范是写 `this.`。
8. **类型注释**：`math` 和 `model` 各有 32 个类、`data` 有 2 个类没有类型注释。规范是每个类型都有。
9. **方法注释**：旧模块实现类里，不覆写的公开方法有 128 个没写注释（71 个写了），私有方法 62 个都没写，字段绝大多数没写；`@param`、`@return` 多数只列名字，不给说明。规范见第 4 节。
10. **异常**：旧模块大量抛出不带说明的异常，`math` 48 处，`model` 36 处，`data` 20 处。规范是带中文说明。
11. **日志**：旧模块的 logger 有静态和实例两种声明，获取方式有 `类.class` 和 `getClass()` 两种，多数调用前不判断级别。规范是 `agent` 的写法。
12. **断言**：旧模块的断言基本不带说明。规范是带说明。
13. **注释与代码不符**：`agent` 主代码的注释里有一批过时的提法，包括 `select_skill`（实际是 `activate_skill`）、`load_skill`、`SkillTalent`、`SkillConfiguration`、`AgentConfigurer`、`AgentData`、`WindowMessageData`。改到这些注释时顺手更正，不要照着它们理解代码。
