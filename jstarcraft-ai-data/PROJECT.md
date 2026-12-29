# jstarcraft-ai-data（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

数据层：把各种来源的数据统一表示成“属性、模块、实例”，供 math 及其上层使用。

本项目还带有“调制解调”（modem）：按 `@ModemDefinition` 列出的字段名，在对象的字段与可序列化的 `ModemData` 之间互相转换。math 和 model 的结构类靠它保存和恢复。README 把调制解调单列为一项特性，代码在本项目。

## 2. 结构

主代码在 `src/main/java/com/` 下，分 `com.jstarcraft.ai.data` 和 `com.jstarcraft.ai.modem` 两个根包。

| 包 | 放什么 |
|---|---|
| `data` | 核心契约：`DataAttribute`、`DataInstance`、`DataModule`、`DataSpace`（登记属性和模块），访问器 `QualityAccessor`、`QuantityAccessor`，容量数组 `CapacityArray`、`IntegerArray`、`FloatArray` |
| `data.attribute` | 离散属性 `QualityAttribute` 与连续属性 `QuantityAttribute`，各有内存实现（`Memory*`）和 Redis 实现（`Redis*`） |
| `data.module` | 模块实现 `AbstractModule`、`DenseModule`、`SparseModule`、`ReferenceModule`；实例实现 `ArrayInstance`、`DenseInstance`、`HashInstance`、`ReferenceInstance`、`SparseInstance` |
| `data.converter` | `DataConverter` 与各格式转换器：流式 `StreamConverter`（下有 CSV、JSON、ARFF），列式 `ParquetConverter`，行式 `QueryConverter`（读 Hibernate 的 `ScrollableResults`） |
| `data.processor` | 数据处理：`DataSelector`（选择）、`DataSorter`（排序）、`DataSplitter`（切割） |
| `data.exception` | `DataException` 及子类 `DataCapacityException`、`DataCursorException` |
| `modem` | 调制解调：`ModemCodec`（CSV、JSON、KRYO、STANDARD 四种）、`ModemAccessor`、`ModemData`、`ModemDefinition`、`ModemCycle`；异常在子包 `modem.exception` |

## 3. 依赖

项目内：不依赖其他 jstarcraft-ai 子项目。被 jstarcraft-ai-math 直接依赖，evaluate 和 model 经 math 间接依赖。

外部库（编译范围）：

- `jstarcraft-core-common` 1.0。
- `jstarcraft-core-codec` 1.0：`ModemCodec` 的四种编解码都建立在它的 `ContentCodec` 之上。
- fastutil 8.2.2、commons-lang3 3.9：由 `jstarcraft-core-common` 传递带入，本项目的 pom 没有直接声明。`DataModule` 的公开方法直接使用 fastutil 的 `Int2IntSortedMap`、`Int2FloatSortedMap`，这些类型会出现在调用方的代码里。
- `redisson` 3.17.4：`RedisQualityAttribute`、`RedisQuantityAttribute`。
- `parquet-avro`、`parquet-hadoop` 1.11.1：`ParquetConverter`。
- `hibernate-core`、`hibernate-java8` 5.6.10.Final：`QueryConverter`。
- `spring-orm` 5.3.13：pom 声明了，主代码没有 import。

## 4. 构建与运行

- Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`。
- 测试是 JUnit 4，按包组织成 Suite，总入口 `DataTestSuite` 汇总属性、转换器、模块、处理器四个套件和 `DataSpaceTestCase`。转换器测试的样本在 `src/test/resources/com/jstarcraft/ai/data/converter/`。
- 属性套件包含 `RedisQualityAttributeTestCase` 和 `RedisQuantityAttributeTestCase`。它们连接 `redis://127.0.0.1:6379`，并在每个用例前后执行 `flushdb`。机器上没有 Redis，或 Redis 里有要保留的数据时，不要跑整套，单独选不需要 Redis 的测试类。
- `QueryConverterTestCase` 通过 Spring 的测试运行器连 H2，连接配置在 `jdbc.properties`，库文件建在 `/target/database/test`。
