package com.jstarcraft.ai.agent.api;

import java.util.List;

import com.jstarcraft.ai.agent.api.message.LlmMessage;

/**
 * 智能体大脑(模型推理防腐契约,框架无关;当前实现:solon-ai)
 *
 * <pre>
 * think = 完整思考过程:内置工具调用循环(ReAct),直至产出最终回复;超过轮次限制抛 AgentBrainException。
 * 工具执行与系统消息构建依赖 AgentContext:每轮重建工具集与系统消息(select_skill 可能切换技能);
 * 未命中白名单的工具按"非法调用"转信文交 LLM 自我纠正,不中断循环。
 * </pre>
 *
 * @author Birdy
 *
 */
public interface AgentBrain {

    /**
     * 完整思考过程(按大脑初始化的默认轮次限制)
     *
     * @param context  智能体上下文(指令/技能/工具/记忆)
     * @param messages 对话历史与当前用户消息(不含系统消息,由大脑自动前置并每轮刷新)
     * @return 助手最终回复消息
     */
    LlmMessage think(AgentContext<?> context, List<LlmMessage> messages);

    /**
     * 完整思考过程(指定轮次限制)
     */
    LlmMessage think(AgentContext<?> context, List<LlmMessage> messages, int roundLimit);

    /**
     * 注册思考过程监听器
     */
    void addListener(AgentBrainListener listener);

    /**
     * 注销思考过程监听器
     */
    void removeListener(AgentBrainListener listener);

}
