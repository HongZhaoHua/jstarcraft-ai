package com.jstarcraft.ai.agent.api;

import java.util.List;

/**
 * 技能角色契约(元技能与域技能的统一形态;SkillTalent 元技能与 SkillConfiguration 域技能分别实现)
 *
 * @author Birdy
 *
 */
public interface AgentSkill {

    /**
     * 获取技能名称(路由键)
     */
    String getName();

    /**
     * 获取技能描述(技能目录一行)
     */
    String getDescription();

    /**
     * 获取技能指令全文
     */
    String getInstruction();

    /**
     * 获取技能包含的工具名单
     */
    List<String> getTools();

}
