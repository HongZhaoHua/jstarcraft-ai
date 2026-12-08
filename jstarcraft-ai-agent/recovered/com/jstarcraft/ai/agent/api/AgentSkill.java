/*
 * Decompiled with CFR 0.152.
 */
package com.jstarcraft.ai.agent.api;

import java.util.List;

public interface AgentSkill {
    public String getName();

    public String getDescription();

    public String getInstruction();

    public List<String> getTools();
}

