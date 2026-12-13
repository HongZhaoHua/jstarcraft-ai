package com.jstarcraft.ai.agent.api;

import java.util.List;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;

/**
 * 智能体大脑思考过程监听器
 *
 * <pre>
 * 观察 ReAct 思考循环的关键节点(开始 → 每轮推理 → 每轮行动 → 完成/异常);
 * 所有回调均提供默认空实现,按需覆写;监听器抛出的异常由大脑兜底隔离,不中断思考主流程。
 * </pre>
 *
 * @author Birdy
 *
 */
public interface AgentListener {

    /**
     * 思考开始
     *
     * @param context  智能体上下文
     * @param messages 初始对话消息(不含系统消息)
     * @param rounds   最大思考轮次限制
     */
    default void onBegin(AgentContext<?> context, List<LlmMessage> messages, int rounds) {
    }

    /**
     * 单轮推理完成
     *
     * @param round   当前轮次(从 1 开始)
     * @param context 智能体上下文
     * @param working 本轮送入模型的完整消息列表(含系统消息)
     * @param reply   模型本轮返回消息
     * @param usage   本轮模型调用的用量(服务方没有返回用量时为 null)
     */
    default void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply, LlmUsage usage) {
    }

    /**
     * 单轮行动完成
     *
     * @param round   当前轮次(从 1 开始)
     * @param context 智能体上下文
     * @param calls   本轮模型发起的工具调用列表
     * @param results 本轮工具执行返回的工具信文列表
     */
    default void onAction(int round, AgentContext<?> context, List<LlmToolCall> calls, List<LlmMessage> results) {
    }

    /**
     * 思考正常完成
     *
     * @param rounds  实际消耗的思考轮次
     * @param context 智能体上下文
     * @param reply   助手最终回复消息
     */
    default void onEnd(int rounds, AgentContext<?> context, LlmMessage reply) {
    }

    /**
     * 思考异常终止(如超过轮次限制或模型调用异常)
     *
     * @param round   发生异常时的轮次(从 1 开始)
     * @param context 智能体上下文
     * @param error   异常对象
     */
    default void onException(int round, AgentContext<?> context, Throwable error) {
    }

}
