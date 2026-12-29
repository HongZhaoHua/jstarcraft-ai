# jstarcraft-ai-math（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

数学层，分两部分。一是数学结构：标量、向量、矩阵、张量、表单，以及它们在串行、并行环境下的各种实现。二是算法：微积分、距离与相似度、矩阵分解、核技巧、局部敏感哈希、概率分布。

它依赖 data 和 environment，是 evaluate 的基础。包里有一份 [README.md](README.md)，讲如何在标量、向量、矩阵与张量中用 int 存 float 而不丢精度。

## 2. 结构

主代码在 `com.jstarcraft.ai.math` 下，分 `algorithm` 和 `structure` 两支，根包放三个类。

- 根包：`UnitNumber`（单位数值，用“千位单位 + 尾数”表示数值，注释称运算比 BigDecimal 快、占用更小）、`MathUtility`、`MatrixUtility`。

| 包 | 放什么 |
|---|---|
| `algorithm.calculus` | 微积分函数 `CalculusFunction`：常量、幂、指数、对数，以及按加法、乘法、链式法则组合出的函数 |
| `algorithm.correlation` | 相关度 `MathCorrelation`，下分 `MathDistance` 和 `MathSimilarity`；子包 `distance` 有 10 个距离，`similarity` 有 10 个相似度 |
| `algorithm.decomposition` | `SingularValueDecomposition`（奇异值分解） |
| `algorithm.kernel` | 核技巧 `KernelTrick` 和 20 个核函数，多数继承径向基 `RbfKernelTrick` |
| `algorithm.lsh` | 局部敏感哈希：`LshHashFamily`、`VectorHashFunction`，以及 Cosine、Euclidean、Manhattan、MinHash、SimHash 五族哈希函数 |
| `algorithm.probability` | 概率分布 `MathProbability`：离散 `QualityProbability`、连续 `QuantityProbability` |
| `structure` | 结构层的公共契约与基础设施：`MathScalar`、`MathCalculator`（SERIAL、PARALLEL）、`MathCache` 及 `DenseCache`、`Nd4jCache`，还有访问器、监控器、消息和迭代器等接口 |
| `structure.matrix` | `MathMatrix`、`MatrixScalar`，以及稠密、稀疏、哈希、对称、区域、行/列数组、行/列组合、缓存、ND4J 等实现 |
| `structure.vector` | `MathVector`、`VectorScalar`，以及稠密、稀疏、哈希、对称、区域、数组、位向量、组合、ND4J 等实现 |
| `structure.tensor` | `MathTensor`、`TensorScalar`、`DenseTensor`、`Nd4jTensor` |
| `structure.table` | `MathTable`、`DenseTable`、`SparseTable` |
| `structure.message` | 累计消息 `AccumulationMessage` 的实现：Boundary、NonZeroMean、Norm、Sum、Variance |

## 3. 依赖

项目内：直接依赖 jstarcraft-ai-data 和 jstarcraft-ai-environment。数据结构把计算任务提交给 `EnvironmentContext`，并通过 data 的 modem 包（`ModemCycle`、`ModemDefinition`）支持保存和恢复。被 jstarcraft-ai-evaluate 直接依赖，model 经 evaluate 间接依赖。

外部库（编译范围）：

- commons-math3 3.6.1。
- `nd4j-api` 1.0.0-beta3：`MathScalar`、`Nd4jCache` 和三个 `Nd4j*` 结构使用。它经 jstarcraft-ai-environment 传递带入，本项目的 pom 没有直接声明。
- guava 28.1-jre：只有 `SparseMatrix` 使用，pom 的注释写着“准备替代”。

## 4. 构建与运行

Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`；单独构建本项目时，data 和 environment 要先安装到本地仓库。

测试是 JUnit 4，按包放测试类，部分包另有 Suite：`StructureTestSuite`（汇总矩阵、向量、张量、表单的测试）、`CorrelationTestSuite`（汇总距离与相似度）、`KernelTrickTestSuite`、`LshTestSuite`、`ProbabilityTestSuite`。测试范围引入了 `nd4j-native-platform`，ND4J 结构的测试需要它。
