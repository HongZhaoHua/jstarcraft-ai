# jstarcraft-ai-environment（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

环境层：为上层的矩阵、向量运算提供统一的执行入口 `EnvironmentContext`，把“串行还是并行、CPU 还是 GPU、ND4J 还是纯 Java”的差异收到同一个抽象后面。math 的数据结构都通过它提交计算任务。

## 2. 结构

只有一个包 `com.jstarcraft.ai.environment`，十个类。

- `EnvironmentContext`：抽象环境上下文。`doTask` 提交任务；`doAlgorithmByAny`、`doAlgorithmByEvery`、`doStructureByAny`、`doStructureByEvery` 在任一线程或所有线程上执行指令；静态方法 `getContext()` 取当前环境线程的上下文。
- `EnvironmentFactory`：三个现成的上下文 `CPU`、`GPU`、`JAVA`。`getContext()` 按类路径上有没有 ND4J 的 `AffinityManager` 实现来选：有 CPU 实现选 CPU，有 GPU 实现选 GPU，都没有则用 JAVA。
- 三个包内可见的实现：`CpuEnvironmentContext`、`GpuEnvironmentContext`、`JavaEnvironmentContext`。
- 线程：`EnvironmentThread` 及其实现 `JavaEnvironmentThread`、`Nd4jEnvironmentThread`，配套的线程工厂 `JavaEnvironmentThreadFactory`、`Nd4jEnvironmentThreadFactory`。

## 3. 依赖

项目内：不依赖其他 jstarcraft-ai 子项目。被 jstarcraft-ai-math 直接依赖，evaluate 和 model 经 math 间接依赖。

外部库（编译范围）：`jstarcraft-core-codec` 1.0，并由它带入 `jstarcraft-core-common`；`nd4j-api` 1.0.0-beta3，并由它带入 commons-math3 3.6.1。

ND4J 的具体后端不是本项目的编译依赖。本仓库只在测试范围引入了 CPU 后端 `nd4j-native-platform`；使用方按 README 的说明自己添加 CPU 或 GPU 后端。

## 4. 构建与运行

Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`。

测试只有 `EnvironmentContextTestCase` 一个，依次在 CPU、GPU、JAVA 三个上下文里提交任务。测试范围引入的 `nd4j-native-platform` 提供 CPU 后端。
