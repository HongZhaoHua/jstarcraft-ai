package com.jstarcraft.ai.agent.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.core.utility.KeyValue;
import com.jstarcraft.core.utility.StringUtility;

/**
 * 智能体大脑骨架(ReAct 思考循环模板:每轮分为推理 {@link #reason} 与行动 {@link #action} 两个阶段)
 *
 * <pre>
 * 每轮:推理(reason) → 无工具调用即产出最终回复;有工具调用则进入行动(action)——
 * 行动前先全量校验本轮所有工具是否存在于当前白名单(防止边检查边执行导致无法回滚),
 * 全部合法后再逐一执行;每轮刷新系统消息与工具集,超过轮次限制抛 AgentBrainException。
 * </pre>
 *
 * @author Birdy
 *
 */
public abstract class AbstractAgentBrain implements AgentBrain {

    private static final Logger logger = LoggerFactory.getLogger(AbstractAgentBrain.class);

    /** 默认思考轮次限制 */
    private final int rounds;

    /** 思考过程监听器列表 */
    private final CopyOnWriteArrayList<AgentListener> listeners = new CopyOnWriteArrayList<>();

    protected AbstractAgentBrain(int rounds) {
        this.rounds = rounds;
    }

    @Override
    public void addListener(AgentListener listener) {
        if (listener != null) {
            this.listeners.addIfAbsent(listener);
        }
    }

    @Override
    public void removeListener(AgentListener listener) {
        if (listener != null) {
            this.listeners.remove(listener);
        }
    }

    private void notifyListeners(Consumer<AgentListener> callback) {
        for (AgentListener listener : this.listeners) {
            try {
                callback.accept(listener);
            } catch (Throwable throwable) {
                if (logger.isWarnEnabled()) {
                    logger.warn(StringUtility.format("智能体大脑监听器执行异常:{}", throwable.getMessage()));
                }
            }
        }
    }

    /**
     * 推理阶段:单次模型调用(由具体框架适配子类实现)
     *
     * @param messages 本轮送入模型的完整消息列表(含系统消息)
     * @param tools    本轮广播给模型的工具
     * @return 助手消息与本次调用用量组成的键值对(用量在服务方没有返回时为 null)
     */
    protected abstract KeyValue<LlmMessage, LlmUsage> reason(List<LlmMessage> messages, Collection<ToolInvoker> tools);

    /**
     * 行动阶段:先全量校验所有工具存在性,全部合法后再逐一执行
     */
    protected List<LlmMessage> action(AgentContext<?> context, List<LlmToolCall> calls) {
        Map<String, ToolInvoker> tools = context.getTools();
        ArrayList<String> missing = new ArrayList<>();
        for (LlmToolCall call : calls) {
            if (!tools.containsKey(call.getName())) {
                missing.add(call.getName());
            }
        }
        ArrayList<LlmMessage> messages = new ArrayList<>(calls.size());
        if (!missing.isEmpty()) {
            // 存在非法工具时本轮全部不执行,为每个 tool_call_id 回填报错以保持协议完整并交 LLM 自我纠正
            for (LlmToolCall data : calls) {
                String message = tools.containsKey(data.getName()) ? StringUtility.format("本轮存在非法工具{},所有工具均未执行,请修正后重试。", missing) : StringUtility.format("未找到工具{}，请确认该工具属于当前激活技能。", data.getName());
                messages.add(LlmMessage.ofTool(message, data.getId()));
            }
            return messages;
        }
        for (LlmToolCall call : calls) {
            messages.add(tools.get(call.getName()).execute(context, call.getId(), call.getArguments()));
        }
        return messages;
    }

    @Override
    public LlmMessage think(AgentContext<?> context, List<LlmMessage> messages) {
        return think(context, messages, this.rounds);
    }

    @Override
    public LlmMessage think(AgentContext<?> context, List<LlmMessage> messages, int rounds) {
        this.notifyListeners(listener -> listener.onBegin(context, messages, rounds));
        ArrayList<LlmMessage> working = new ArrayList<>(messages.size() + 1);
        working.add(context.buildSystemMessage());
        working.addAll(messages);
        for (int round = 0; round < rounds; round++) {
            int current = round + 1;
            try {
                // 用量原样交给监听器,大脑不累加:审计方自己按轮记录或汇总,服务方没返回用量时收到的是 null
                KeyValue<LlmMessage, LlmUsage> response = reason(working, context.getTools().values());
                LlmMessage reply = response.getKey();
                this.notifyListeners(listener -> listener.onReason(current, context, working, reply, response.getValue()));
                ArrayList<LlmToolCall> calls = reply.getToolCalls();
                if (calls == null || calls.isEmpty()) {
                    this.notifyListeners(listener -> listener.onEnd(current, context, reply));
                    return reply;
                }
                working.add(reply);
                List<LlmMessage> actions = action(context, calls);
                this.notifyListeners(listener -> listener.onAction(current, context, calls, actions));
                working.addAll(actions);
                working.set(0, context.buildSystemMessage());
            } catch (Throwable throwable) {
                this.notifyListeners(listener -> listener.onException(current, context, throwable));
                throw throwable;
            }
        }
        AgentBrainException exception = new AgentBrainException(StringUtility.format("思考轮次超过限制{},模型仍未产出最终回复", rounds));
        this.notifyListeners(listener -> listener.onException(rounds, context, exception));
        throw exception;
    }

}
