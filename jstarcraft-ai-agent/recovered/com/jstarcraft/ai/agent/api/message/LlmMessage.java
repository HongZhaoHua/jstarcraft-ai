/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.jstarcraft.core.utility.StringUtility
 */
package com.jstarcraft.ai.agent.api.message;

import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmRole;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.core.utility.StringUtility;
import java.util.ArrayList;

public class LlmMessage {
    private LlmRole role;
    private String text;
    private ArrayList<LlmContentBlock> contentBlocks;
    private ArrayList<LlmToolCall> toolCalls;
    private String toolId;

    public LlmRole getRole() {
        return this.role;
    }

    public String getText() {
        return this.text;
    }

    public ArrayList<LlmContentBlock> getContentBlocks() {
        if (this.role == LlmRole.SYSTEM || this.role == LlmRole.TOOL) {
            throw new UnsupportedOperationException(StringUtility.format((String)"\u89d2\u8272{}\u4e0d\u652f\u6301contentBlocks", (Object[])new Object[]{this.role}));
        }
        return this.contentBlocks;
    }

    public ArrayList<LlmToolCall> getToolCalls() {
        if (this.role != LlmRole.ASSISTANT) {
            throw new UnsupportedOperationException(StringUtility.format((String)"\u89d2\u8272{}\u4e0d\u652f\u6301toolCalls", (Object[])new Object[]{this.role}));
        }
        return this.toolCalls;
    }

    public String getToolId() {
        if (this.role != LlmRole.TOOL) {
            throw new UnsupportedOperationException(StringUtility.format((String)"\u89d2\u8272{}\u4e0d\u652f\u6301toolId", (Object[])new Object[]{this.role}));
        }
        return this.toolId;
    }

    public static LlmMessage ofSystem(String text) {
        return new LlmMessage(LlmRole.SYSTEM, text, null, null, null);
    }

    public static LlmMessage ofUser(String text, ArrayList<LlmContentBlock> contentBlocks) {
        return new LlmMessage(LlmRole.USER, text, contentBlocks, null, null);
    }

    public static LlmMessage ofAssistant(String text, ArrayList<LlmContentBlock> contentBlocks, ArrayList<LlmToolCall> toolCalls) {
        return new LlmMessage(LlmRole.ASSISTANT, text, contentBlocks, toolCalls, null);
    }

    public static LlmMessage ofTool(String text, String toolId) {
        return new LlmMessage(LlmRole.TOOL, text, null, null, toolId);
    }

    private LlmMessage(LlmRole role, String text, ArrayList<LlmContentBlock> contentBlocks, ArrayList<LlmToolCall> toolCalls, String toolId) {
        this.role = role;
        this.text = text;
        this.contentBlocks = contentBlocks;
        this.toolCalls = toolCalls;
        this.toolId = toolId;
    }

    public String toString() {
        return "LlmMessage(role=" + (Object)((Object)this.getRole()) + ", text=" + this.getText() + ", contentBlocks=" + this.getContentBlocks() + ", toolCalls=" + this.getToolCalls() + ", toolId=" + this.getToolId() + ")";
    }
}

