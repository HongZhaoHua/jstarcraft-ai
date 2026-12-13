# jstarcraft-ai 设计规范

> 设计阶段开工前阅读。只写项目里实际一致、或已经决定要遵循的设计约定；旧代码不一致的地方登记在 [CODE.md](CODE.md) 的“现状偏差”。与写法有关的内容放 CODE.md。

以下各条按主代码 340 个文件的实际结构归纳，括号里是核对时的数量。各模块的包结构和依赖见各自的 `PROJECT.md`。`jstarcraft-ai-agent` 的类职责和它自己的设计决策记录在该模块包根下的 `MODULE.md` 里，这里不重复。

## 1. 技术栈与模块结构

- Java 8，Maven 多模块，所有模块和模块间依赖的版本都是 1.0。第三方依赖的版本只写在根 `pom.xml` 的 `dependencyManagement` 里，子模块的 `pom.xml` 只写坐标。
- 六个模块，依赖是单向的。`environment` 和 `data` 是底座，互不依赖；`math` 依赖这两个；`evaluate` 依赖 `math`；`model` 依赖 `evaluate`；`agent` 不依赖任何兄弟模块。
- 代码里的依赖比 `pom.xml` 声明的更窄：`model` 的主代码没有 import `evaluate`，用到的只有 `math`、`data`、`environment`。新代码不要让底层模块 import 上层模块，也不要给 `agent` 引入其他模块的依赖。

## 2. 分层与职责

- **契约用接口，实现按特征命名。** 每个领域一个包，接口和它的实现放在一起或放在下一级包。实现类按存储方式或后端命名，如 `DenseModule`、`SparseModule`、`MemoryQualityAttribute`、`RedisQualityAttribute`、`DenseMatrix`、`Nd4jMatrix`。全项目没有 `*Impl` 后缀的类。
- **抽象类只承担三类事。** 类名以 `Abstract` 开头（共 8 个），用来放公共的受保护字段（`AbstractModule`、`AbstractConverter`）、模板方法（`AbstractEvaluator`、`AbstractAgentBrain`）或公共辅助方法（`AbstractCorrelation`）。模板方法写成 final 的，子类只填变化点：`AbstractEvaluator.evaluate` 固定调用 `count` 和 `measure`，新指标只实现这两个方法；`AbstractAgentBrain.think` 驱动循环，子类只实现 `reason`。
- **并发交给环境层。** 数学结构不自己建线程（`math`、`model` 的主代码里没有 `new Thread`，也没有 `ExecutorService`）。运算方法带一个 `MathCalculator` 参数，串行就在当前线程循环，并行就经 `EnvironmentContext` 的 `doStructureByAny`、`doAlgorithmByAny` 分发到各个线程。线程池、缓存和 CPU、GPU、纯 Java 的差别都只在 `environment` 模块里。
- **可替换的组件用接口加手工装配。** `model` 的损失函数、优化器、学习器、归一化器、调度、步长、停止条件、激活函数、参数工厂都是接口，由构造器和配置器（`GraphConfigurator`、`ParameterConfigurator`）组装。旧五个模块的主代码不依赖 Spring。全项目只有 `agent` 的 `ToolInvoker`、`ToolParameter` 用到 `spring-core` 的两个工具类。
- **大模型框架关在适配层后面。** `agent` 的 `api` 包只认自己的 `AgentBrain`、`LlmMessage`、`ToolInvoker`。solon-ai 只出现在 `solon` 包的 `SolonAgentBrain` 里，ai4j 只出现在 `ai4j` 包的 `Ai4jAgentBrain` 里。

## 3. 接口与数据契约

- 接口签名直接使用 fastutil 的集合类型和 ND4J 的 `INDArray`，不再包一层。`DataModule`、评估器、数学结构的公开方法里都有。
- Redis、Hibernate、Parquet、solon 这些第三方类型不出现在接口上，只出现在对应的实现类里。转换器的契约是泛型的 `DataConverter<T>`，`ScrollableResults` 和 `ParquetReader` 只在 `QueryConverter`、`ParquetConverter` 的签名里。
- 需要成对返回时用核心库的 `KeyValue`、`Integer2FloatKeyValue`，不另造配对类。`Evaluator.evaluate` 返回的 `Integer2FloatKeyValue` 就是“数量 + 分数”。
- 创建对象走工厂方法。旧模块是 `makeXxx`（`DataSpace.makeDenseModule`、`MathCache.makeMatrix`），`agent` 是 `ofXxx`、`valueOf`（`LlmMessage.ofTool`、`ToolInvoker.valueOf`）。`EnvironmentContext` 是例外：它的构造器是包私有的，外部不能实例化，只能用 `EnvironmentFactory` 的公开常量或 `getContext()` 获取。
- 执行流程里的一步用 `doXxx` 命名，如 `doTask`、`doForward`、`doBackward`、`doCache`。`model` 的 `Model` 契约只有 `doForward` 和 `doBackward` 两个方法。
- 错误用非受检异常表达，自定义异常都继承 `RuntimeException`（`DataException`、`ModemException`、`AgentBrainException`）。唯一声明受检异常的地方是转换器的 `parseData`（`throws IOException`），由基类捕获后包成运行时异常抛出。

## 4. 持久化

- 保存和恢复对象走 `data` 模块的 modem 包，不用 Java 序列化。主代码没有任何类实现 `Serializable` 或 `Externalizable`。
- 要保存的类在类上标 `@ModemDefinition(value = { "字段名", ... })`，列出要保存的字段（`math` 9 处，`model` 23 处）。保存前后要做转换的，再实现 `ModemCycle`：在 `beforeSave` 里整理状态，在 `afterLoad` 里恢复。`Graph`、各个 `Learner`、`Nd4jMatrix` 都这样做。
- 编解码交给 `ModemCodec`，有 CSV、JSON、KRYO、STANDARD 四种，底层是 `jstarcraft-core-codec` 的 `ContentCodec`。按名称读写被保存的字段用 `ModemAccessor`。
- 第三方原生对象不直接保存：字段标 `transient`，保存前拷贝成数组或基础类型，加载后重建。`Nd4jMatrix` 把 `INDArray` 拷到 `float[] data` 就是这个做法。
- 外部数据的导入走转换器。`DataConverter.convert(module, source)` 返回导入的实例数，来源是流（CSV、JSON、ARFF）、Parquet 文件或 Hibernate 的查询结果。属性和模块先在 `DataSpace` 里登记。
- 关系数据库只出现在 `QueryConverter` 的读路径上，Redis 只出现在两个 `Redis*Attribute` 里。项目里没有数据库实体、主键和事务边界的约定。

## 5. 事件与异步

- 异步只有一个入口 `EnvironmentContext`。`doTask` 提交一个完整任务；`doAlgorithmByAny`、`doStructureByAny` 把指令交给其中一个线程；带 `ByEvery` 的两个方法在所有线程上执行，并等全部完成。
- 串行还是并行由调用方决定。每个运算方法带 `MathCalculator` 参数，不为两种模式各写一个方法。
- 观察者用简单的监听器接口，回调给默认空实现，例如 `AgentBrainListener`、`EpochMonitor`。`agent` 的约定是监听器的异常不能打断思考，由 `AbstractAgentBrain` 兜住。
- 生命周期的回调用 `ModemCycle` 的 `beforeSave`、`afterLoad` 和各组件的 `doCache`。项目里没有事件总线。

## 6. 外部系统对接

- 一个外部系统只出现在一个实现类里：
  - 大模型：`SolonAgentBrain`、`Ai4jAgentBrain`，一个框架一个适配类。前者的 `ChatModel`、后者的 `IChatService` 与模型名由使用方装配后经构造器传入。
  - Redis：`RedisQualityAttribute`、`RedisQuantityAttribute`，基于 redisson。
  - Parquet 和 Hadoop：`ParquetConverter`。
  - Hibernate：`QueryConverter`。
- 在边界上把异常包装后重抛。`ModemAccessor` 捕获后记错误日志，再抛 `RuntimeException`；`SolonAgentBrain`、`Ai4jAgentBrain` 记日志后包成 `RuntimeException`。
- 按类路径探测能力只用在环境选择上。`EnvironmentFactory.getContext()` 用 `Class.forName` 探测 ND4J 的 CPU、GPU 实现，都没有就用纯 Java 的上下文。
- 超时和重试没有统一的约定。`agent` 的思考循环只有轮次上限，没有超时。

## 7. 可测试性

- 一个接口的多种实现共用一套用例。抽象测试基类写 `@Test` 方法和断言，每种实现的子类只覆写提供被测对象的工厂方法。`DataModuleTestCase` 和 `DenseModuleTestCase` 就是这样一对。
- 新实现和参考实现对拍。`math` 和 `model` 有 57 个测试类通过 `getOldFunction`、`getNewFunction` 两个方法，把本项目的结果和 DL4J 等参考实现逐项比较。
- 不用 mock 框架，测试里没有 Mockito。外部依赖分两种处理：
  - 旧模块用真实的服务：Redis 连 `127.0.0.1:6379`，数据库用 H2。
  - `agent` 用手写的替身，测试不访问网络：`MockChatModel` 继承 solon-ai 的 `ChatModel`，按脚本返回模型回复并录下每次请求；`MockChatService` 实现 ai4j 的 `IChatService`，同样按脚本回复并录下每次请求；`MockToolModule` 提供各个模式的工具。记忆、技能、按脚本回复的大脑各自只用在一个用例类里，就地用 lambda 或匿名类实现。
- 随机性要固定。测试开头调用 `RandomUtility.setSeed(...)` 设定种子，多数用 `0L`。需要环境线程的用例整体放进 `EnvironmentFactory.getContext().doTask(...)`，再 `get()`。

## 8. 设计原则与取舍

- **环境和结构分开。** 一套数据结构的算法只写一遍，串行、并行、CPU、GPU 的差别全部收在 `environment` 模块。代价是每个运算方法多一个 `MathCalculator` 参数（主代码 62 处）。
- **持久化不侵入类型体系。** 用注解声明要保存的字段，再配一个独立的编解码器。类不需要为了保存去实现接口或改继承关系，状态复杂的类用 `ModemCycle` 的两个钩子补齐。
- **流程骨架放在抽象类的 final 方法里。** 子类只填变化点，调用方看到的是一个稳定的入口。`AbstractEvaluator`、`AbstractAgentBrain`、`AbstractConverter` 都是这样。
- **外部系统只碰一个实现类。** 换后端、换框架时，接口和调用方不用动。`agent` 接入第二个框架 ai4j 时只新增了 `Ai4jAgentBrain`，`api` 包的代码没有改动。
- **`agent` 的取舍**（工具由思考循环执行、行动前先全量校验、扫描走目标类而调用走代理壳等 10 条）单独记录在它的 `MODULE.md` 第 4 节。

## 9. 注意事项

`agent` 的注意事项写在它的 `MODULE.md` 第 4 节。下面是其余模块在设计层面留下的约束。

**1. 稀疏矩阵建好后，坐标不再变**
- 正确做法：按 `SparseMatrix` 类注释里的三条使用规约。整个生命周期内元素的数量与坐标保持不变；无论怎么操作，尽量保证元素非 0；尽量在准备阶段构建稀疏矩阵。
- 依据：`SparseMatrix.java` 第 24 到 27 行。

**2. `UnitNumber` 的加减法必须在相同基准上做**
- 正确做法：相加或相减之前，先把两个数的单位对齐。
- 依据：`UnitNumber.java` 第 99、139、287、317 行的注释。

**3. ND4J 的向量视图不能直接参与矩阵乘法**
- 原因：ND4J 的 gemm 不支持视图向量。
- 正确做法：乘之前把向量复制一份。
- 依据：`Nd4jMatrix.java` 第 527、535、580 行的注释。

**4. 环境任务结束后要销毁缓存并触发垃圾回收**
- 做法：每个 `doTask` 在任务前后给所有线程构建、销毁缓存，最后调用 `System.gc()`。注释写的是“必须触发垃圾回收”，没有写原因。改写 `doTask` 或新增环境上下文时保留这一步。
- 依据：`CpuEnvironmentContext.java` 第 87、123 行等 6 处。

**5. 根 `pom.xml` 里的依赖排除不要删**
- 做法：`parquet-avro` 和 `deeplearning4j-core` 排除了 fastutil，`hadoop-minicluster` 排除了 `slf4j-log4j12`。引入同类依赖时照此排除。
- 原因 `pom.xml` 里没有写。能确认的是依赖树里 fastutil 最终来自 `jstarcraft-core-common`（8.2.2）。
