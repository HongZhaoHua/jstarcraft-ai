# jstarcraft-ai-model（PROJECT.md）

> 动这个项目之前阅读。只写长期稳定的内容：项目的定位、结构、依赖。类的职责放各模块的 MODULE.md，未处置的问题放各模块的 ISSUES.md。

## 1. 定位

模型层：以计算图为核心的神经网络实现。图由节点和层组成，配合损失函数、优化器、学习器等组件做正向和反向传播。此外还有少量传统模型（规则模型、朴素贝叶斯）和估计器。

## 2. 结构

主代码在 `com.jstarcraft.ai.model` 下。

- 根包：`Updateable<I>`（可增量更新）。
- `neuralnetwork`：三种模型形态在这里汇合——`Model` 规定 `doForward`、`doBackward`，`Graph` 是计算图（多输入多输出），`Vertex` 是多输入单输出的节点，`Layer` 是单输入单输出的层。`GraphConfigurator` 登记节点和边。`Graph` 的构造器接收配置器、优化器和若干损失函数，用 `practice` 训练，用 `predict` 预测。

| 子包 | 放什么 |
|---|---|
| `vertex` | `Vertex` 及 `LayerVertex`、`ShareVertex`、`Nd4jVertex`；子包 `accumulation`（内积、外积、欧氏距离、求和）、`operation`（加减乘除、平均、缩放、平移、限幅）、`transformation`（水平与垂直方向的拼接、拆分） |
| `layer` | `Layer` 及 `WeightLayer`、`EmbedLayer`、`RandomLayer`，掩码器 `Masker` 的几个实现，`ParameterConfigurator` |
| `activation` | `ActivationFunction` 和 13 个激活函数 |
| `loss` | `LossFunction` 和 15 个损失函数 |
| `optimization` | `Optimizer`、`StochasticGradientOptimizer` |
| `learn` | `Learner` 和 SGD、AdaGrad、AdaDelta、AdaMax、Adam、Nadam、Nesterov、RmsProp 等学习器 |
| `parameter` | `ParameterFactory` 和 Xavier、Normal、Distribution、Copy 等参数工厂 |
| `normalization` | `Normalizer` 和 Clip、ClipNorm2、Norm2 等归一化器 |
| `schedule` | `Schedule` 和七种调度，`ScheduleType` |
| `step` | `StepFunction` 和四个步长函数 |
| `condition` | `Condition` 和三种停止条件：时长上限、Epsilon、无效分数 |

- `supervised`：`Practicer`（训练器）、`Predictor`（预测器）。
- `unsupervised`：`Associator`、`Clusterer`。
- `estimate`：`Estimator` 及离散、连续两种估计器的契约，实现有 `DiscreteEstimator`。
- `rule`：规则模型。`supervised.classify` 下有 `OneRuleClassifier`、`ZeroRuleClassifier`，`supervised.regress` 下有 `ZeroRuleRegressor`。
- `pg`：概率图模型。`supervised.classify` 下有 `NaiveBayesianClassifier`。

## 3. 依赖

项目内：直接依赖 jstarcraft-ai-evaluate，但主代码没有 import 它。math、data、environment 都是经 evaluate 间接依赖的，主代码实际用到 math 的数据结构、`EnvironmentContext`、`DataInstance` 和 modem。

外部库（编译范围）：

- `nd4j-api` 1.0.0-beta3：`Nd4jVertex` 和部分激活函数、损失函数、参数工厂使用。
- commons-math3 3.6.1：激活函数、损失函数、学习器、归一化器等广泛使用。
- `deeplearning4j-core` 1.0.0-beta3：主代码没有 import，但测试用到它。13 个测试类拿 DL4J 的实现做参考，和本项目的结果对拍，例如 `GraphTestCase` 用 DL4J 的 `ComputationGraph` 对比本项目的 `Graph`。不少类的注释写着“参考 Deeplearning4j 团队”，实现是本项目自己的代码。
- `tribuo-all` 4.0.1：pom 声明了，主代码和测试都没有 import。

## 4. 构建与运行

Java 8，Maven 构建，在根目录或本项目目录执行 `mvn install`；单独构建本项目时，evaluate 及其上游要先安装到本地仓库。

测试是 JUnit 4，覆盖 `neuralnetwork` 下的 activation、layer、learn、loss、vertex 和 `supervised`，没有组织 Suite。
