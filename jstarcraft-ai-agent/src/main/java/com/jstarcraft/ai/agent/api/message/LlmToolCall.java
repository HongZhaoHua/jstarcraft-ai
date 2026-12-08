package com.jstarcraft.ai.agent.api.message;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * LLM工具调用(模型发起的一次工具调用:标识/名称/参数JSON)
 *
 * @author Birdy
 *
 */
@AllArgsConstructor
@NoArgsConstructor
@Getter
@ToString
public class LlmToolCall {

    /** 工具调用标识 */
    private String id;

    /** 工具名称 */
    private String name;

    /** 参数JSON */
    private String arguments;

}
