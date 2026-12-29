# jstarcraft-ai-evaluate（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

评估层：提供评估器 `Evaluator` 和一批现成的评估指标，分两类——面向排名预测的（ranking）和面向评分预测的（rating）。

## 2. 结构

主代码都在 `com.jstarcraft.ai.evaluate` 及其两个子包里。

- 根包：`Evaluator<L, R>`（`evaluate` 返回 `Integer2FloatKeyValue`）、`AbstractEvaluator`，以及两个抽象基类——`RankingEvaluator`（入参是 `IntSet` 与 `IntList`）和 `RatingEvaluator`（入参是 `FloatList` 与 `FloatList`）。
- `ranking`：AUC、Diversity、MAP、MRR、NDCG、Novelty、Precision、Recall 八个排名评估器。
- `rating`：MAE、MPE、MSE 三个评分评估器。

## 3. 依赖

项目内：直接依赖 jstarcraft-ai-math，用到 `MathUtility`、`SymmetryMatrix`、`SparseMatrix`；并经 math 间接依赖 data 与 environment。被 jstarcraft-ai-model 直接依赖。

外部库：pom 只声明了 jstarcraft-ai-math。代码用到的 fastutil 类型（`IntSet`、`IntList`、`FloatList`）经 math 传递带入。

## 4. 构建与运行

Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`；单独构建本项目时，math 要先安装到本地仓库。

测试是 JUnit 4，每个指标一个 `*EvaluatorTestCase`。汇总入口 `EvaluatorTestSuite` 收了其中十个，不含 `NoveltyEvaluatorTestCase`。
