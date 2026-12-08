/*
 * Decompiled with CFR 0.152.
 */
package com.jstarcraft.ai.agent.api.message;

import com.jstarcraft.ai.agent.api.message.LlmContentType;

public class LlmContentBlock {
    private LlmContentType type;
    private String content;

    public LlmContentType getType() {
        return this.type;
    }

    public String getContent() {
        return this.content;
    }

    public static LlmContentBlock of(LlmContentType type, String content) {
        return new LlmContentBlock(type, content);
    }

    private LlmContentBlock(LlmContentType type, String content) {
        this.type = type;
        this.content = content;
    }

    private LlmContentBlock() {
    }

    public String toString() {
        return "LlmContentBlock(type=" + (Object)((Object)this.getType()) + ", content=" + this.getContent() + ")";
    }
}

