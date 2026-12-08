package com.jstarcraft.ai.agent.api.message;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * LLM内容块(非文本载荷——Image为图片地址;Text为补充文本)
 *
 * @author Birdy
 *
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
@ToString
public class LlmContentBlock {

    /** 内容块类型 */
    private LlmContentType type;

    /** 内容(URL或文本) */
    private String content;

    /**
     * 构造内容块
     */
    public static LlmContentBlock of(LlmContentType type, String content) {
        return new LlmContentBlock(type, content);
    }

}
