/*
 * Decompiled with CFR 0.152.
 */
package com.jstarcraft.ai.agent.api;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.tool.ToolInvoker;
import java.util.Collection;
import java.util.List;

public interface LlmGateway {
    public LlmMessage call(List<LlmMessage> var1, Collection<ToolInvoker> var2);
}

