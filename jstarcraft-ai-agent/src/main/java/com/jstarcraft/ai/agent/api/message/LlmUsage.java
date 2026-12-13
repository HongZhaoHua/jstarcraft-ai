package com.jstarcraft.ai.agent.api.message;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.ToString;

/**
 * LLM用量(单次模型调用消耗的token数)
 *
 * <pre>
 * 一次模型调用对应一份,由框架适配层从服务方返回的用量换算而来。
 * </pre>
 *
 * @author Birdy
 *
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Getter
@ToString
public class LlmUsage {

    /** 全部Tokens(本次调用消耗的token总数) */
    private long totalTokens;

    /** 输入Tokens(送入模型的提示词token数) */
    private long inputTokens;

    /** 输出Tokens(模型生成的token数) */
    private long outputTokens;

    /** 缓存命中总量(输入Tokens中命中提示词缓存的token数) */
    private long cacheTokens;

    /**
     * 构造用量
     *
     * @param totalTokens    全部Tokens
     * @param outputTokens   输出Tokens
     * @param inputTokens    输入Tokens
     * @param cacheHitTokens 缓存命中总量
     * @return 用量
     */
    public static LlmUsage of(long totalTokens, long inputTokens, long outputTokens, long cacheTokens) {
        return new LlmUsage(totalTokens, inputTokens, outputTokens, cacheTokens);
    }

}
