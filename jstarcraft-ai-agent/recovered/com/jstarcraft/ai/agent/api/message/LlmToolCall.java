/*
 * Decompiled with CFR 0.152.
 */
package com.jstarcraft.ai.agent.api.message;

public class LlmToolCall {
    private String id;
    private String name;
    private String arguments;

    public String getId() {
        return this.id;
    }

    public String getName() {
        return this.name;
    }

    public String getArguments() {
        return this.arguments;
    }

    public LlmToolCall(String id, String name, String arguments) {
        this.id = id;
        this.name = name;
        this.arguments = arguments;
    }

    public LlmToolCall() {
    }

    public String toString() {
        return "LlmToolCall(id=" + this.getId() + ", name=" + this.getName() + ", arguments=" + this.getArguments() + ")";
    }
}

