package com.jstarcraft.ai.agent.api;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.core.utility.StringUtility;

/**
 * 智能体大脑思考过程日志监听器
 *
 * <pre>
 * 将 ReAct 思考循环的每个阶段(开始/每轮推理/每轮工具行动/完成/异常)打印到日志,便于排查与观测。
 * </pre>
 *
 * @author Birdy
 *
 */
public class Slf4jAgentListener implements AgentListener {

    private final Logger logger;

    public Slf4jAgentListener() {
        this(LoggerFactory.getLogger(Slf4jAgentListener.class));
    }

    public Slf4jAgentListener(Logger logger) {
        this.logger = logger;
    }

    @Override
    public void onBegin(AgentContext<?> context, List<LlmMessage> messages, int rounds) {
        if (this.logger.isInfoEnabled()) {
            this.logger.info(StringUtility.format("智能体开始思考:输入消息数={},最大轮次={}", messages == null ? 0 : messages.size(), rounds));
        }
    }

    @Override
    public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply, LlmUsage usage) {
        if (!this.logger.isInfoEnabled()) {
            return;
        }
        ArrayList<LlmToolCall> toolCalls = reply == null ? null : reply.getToolCalls();
        if (toolCalls != null && !toolCalls.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (LlmToolCall call : toolCalls) {
                if (names.length() > 0) {
                    names.append(", ");
                }
                names.append(call.getName()).append("(").append(call.getArguments()).append(")");
            }
            this.logger.info(StringUtility.format("智能体第{}轮推理:文本={},工具调用=[{}],用量={}", round, reply.getText(), names, usage));
        } else {
            this.logger.info(StringUtility.format("智能体第{}轮推理(最终回复):{},用量={}", round, reply == null ? null : reply.getText(), usage));
        }
    }

    @Override
    public void onAction(int round, AgentContext<?> context, List<LlmToolCall> calls, List<LlmMessage> results) {
        if (!this.logger.isInfoEnabled()) {
            return;
        }
        int size = Math.min(calls == null ? 0 : calls.size(), results == null ? 0 : results.size());
        for (int index = 0; index < size; ++index) {
            LlmToolCall call = calls.get(index);
            LlmMessage result = results.get(index);
            this.logger.info(StringUtility.format("智能体第{}轮行动:工具={},结果={}", round, call.getName(), result.getText()));
        }
    }

    @Override
    public void onEnd(int rounds, AgentContext<?> context, LlmMessage reply) {
        if (this.logger.isInfoEnabled()) {
            this.logger.info(StringUtility.format("智能体思考完成:共{}轮,回复={}", rounds, reply == null ? null : reply.getText()));
        }
    }

    @Override
    public void onException(int round, AgentContext<?> context, Throwable error) {
        if (this.logger.isInfoEnabled()) {
            this.logger.info(StringUtility.format("智能体第{}轮思考异常:{}", round, error == null ? null : error.getMessage()));
        }
    }

}
