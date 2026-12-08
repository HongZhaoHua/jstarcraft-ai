package com.jstarcraft.ai.agent.api;

import com.jstarcraft.core.utility.StringUtility;

/**
 * 智能体长期记忆契约(业务自定义实现,如家庭知识树;随会话持久化)
 *
 * <pre>
 * 记忆是智能体认知的持久半边:物品/空间/类型等业务状态、业务上下文(userId等)均封装在业务实现内;
 * 思考时经 toPrompt() 渲染为文本注入系统指令,工具执行时按 AgentMemory 类型注入。
 * </pre>
 *
 * @author Birdy
 *
 */
public interface AgentMemory {

    /**
     * 渲染为可注入系统指令的记忆文本(无记忆返回 null 或空串)
     */
    String toPrompt();

    /**
     * 获取激活技能名(空=未激活;默认空实现,支持技能持久化的记忆实现应覆写)
     */
    default String getSkill() {
        return StringUtility.EMPTY;
    }

    /**
     * 持久化激活技能名(默认空实现,支持技能持久化的记忆实现应覆写)
     */
    default void setSkill(String skill) {
    }

}
