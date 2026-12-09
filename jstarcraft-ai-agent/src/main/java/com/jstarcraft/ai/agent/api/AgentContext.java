package com.jstarcraft.ai.agent.api;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.utility.StringUtility;

/**
 * 智能体认知上下文(具体实现:指令 + 长期记忆 + 技能目录与状态机 + 工具白名单)
 *
 * <pre>
 * 持有 agentMemory、agentSkills、agentTools,内置 activate_skill 工具实现渐进披露;
 * 激活态优先委托给 agentMemory.getSkill()/setSkill() 持久化(默认空实现不支持时回落实例字段)。
 * </pre>
 *
 * @author Birdy
 *
 * @param <T> 记忆类型
 */
public class AgentContext<T extends AgentMemory> {

    /** 技能选择工具名 */
    public static final String ACTIVATE_SKILL = "activate_skill";

    /** 基础系统指令 */
    private final String instruction;

    /** 长期记忆 */
    private final T memory;

    /** 可用技能索引(名称 → 技能) */
    private final Map<String, AgentSkill> skills;

    /** 全局业务工具索引(装配期扫描缓存,跨请求共享) */
    private final Map<String, ToolInvoker> tools;

    /** 内置技能选择调用器 */
    private final ToolInvoker activeSkillInvoker;

    /** 内存态激活技能名(当 agentMemory 未覆写 getSkill/setSkill 时的回落) */
    private String activeSkillName;

    public AgentContext(String instruction, T memory, Collection<? extends AgentSkill> skills, Collection<ToolInvoker> tools) {
        this.instruction = instruction;
        this.memory = memory;
        this.skills = new LinkedHashMap<>();
        if (skills != null) {
            for (AgentSkill skill : skills) {
                this.skills.put(skill.getName(), skill);
            }
        }
        this.tools = new LinkedHashMap<>();
        if (tools != null) {
            for (ToolInvoker tool : tools) {
                this.tools.put(tool.getName(), tool);
            }
        }
        try {
            Method method = AgentContext.class.getDeclaredMethod("activateSkill", String.class);
            this.activeSkillInvoker = ToolInvoker.valueOf(this, method);
        } catch (NoSuchMethodException exception) {
            throw new IllegalStateException("内置技能选择方法缺失,构建失败。", exception);
        }
    }

    /**
     * 获取基础系统指令
     */
    public String getInstruction() {
        return this.instruction;
    }

    /**
     * 获取可用技能目录
     */
    public Collection<AgentSkill> availableSkills() {
        return Collections.unmodifiableCollection(this.skills.values());
    }

    /**
     * 激活指定技能(内置技能选择工具:先校验存在与指令齐备,再写激活态)
     */
    @ToolCommand(name = ACTIVATE_SKILL, description = "装载技能目录中的某项技能,获得其完整指令与工具集;切换任务时再次调用即可切换技能")
    public void activateSkill(@ToolVariable(name = "name", description = "技能名称,必须来自技能目录", required = true) String name) {
        AgentSkill skill = this.skills.get(name);
        if (skill == null) {
            throw new IllegalStateException("未找到技能\"" + name + "\"。");
        }
        if (StringUtility.isBlank(skill.getInstruction())) {
            throw new IllegalStateException("技能\"" + name + "\"未配置指令,请联系运营补充后重试。");
        }
        this.activeSkillName = name;
        if (this.memory != null) {
            this.memory.setSkill(name);
        }
    }

    /**
     * 获取当前已激活的技能(未激活返回 null;激活态优先读记忆的持久化槽,缺省回落实例字段)
     */
    public AgentSkill activeSkill() {
        String name = this.memory == null ? StringUtility.EMPTY : this.memory.getSkill();
        if (StringUtility.isBlank(name)) {
            name = this.activeSkillName;
        }
        return StringUtility.isBlank(name) ? null : this.skills.get(name);
    }

    /**
     * 获取当前轮次可用工具集(无可用技能时返回空表;有技能时含内置 select_skill + 激活技能白名单)
     */
    public Map<String, ToolInvoker> getTools() {
        if (this.skills.isEmpty()) {
            return Collections.emptyMap();
        }
        LinkedHashMap<String, ToolInvoker> tools = new LinkedHashMap<>();
        tools.put(ACTIVATE_SKILL, this.activeSkillInvoker);
        AgentSkill skill = activeSkill();
        if (skill != null && skill.getTools() != null) {
            for (String name : skill.getTools()) {
                ToolInvoker invoker = this.tools.get(name);
                if (invoker != null) {
                    tools.put(name, invoker);
                }
            }
        }
        return tools;
    }

    /**
     * 获取业务长期记忆
     */
    public T getMemory() {
        return this.memory;
    }

    /**
     * 构建当前轮次的完整系统消息(基础指令 + 激活技能指令 + 长期记忆)
     */
    public LlmMessage buildSystemMessage() {
        StringBuilder system = new StringBuilder(this.instruction == null ? StringUtility.EMPTY : this.instruction);
        AgentSkill skill = activeSkill();
        if (skill != null && !StringUtility.isBlank(skill.getInstruction())) {
            system.append("\n\n【激活技能指令】(").append(skill.getName()).append(")\n").append(skill.getInstruction());
        }
        if (this.memory != null) {
            String prompt = this.memory.toPrompt();
            if (!StringUtility.isBlank(prompt)) {
                system.append("\n\n【记忆】\n").append(prompt);
            }
        }
        return LlmMessage.ofSystem(system.toString());
    }

}
