package com.jstarcraft.ai.agent.api;

/**
 * 智能体思考异常(模型层的失败:思考轮次超过限制等;由调用方捕获并决定恢复策略)
 *
 * @author Birdy
 *
 */
public class AgentBrainException extends RuntimeException {

    private static final long serialVersionUID = 6835297550856351697L;

    public AgentBrainException(String message) {
        super(message);
    }

    public AgentBrainException(String message, Throwable cause) {
        super(message, cause);
    }

}
