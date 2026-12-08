package com.jstarcraft.ai.agent.api.solon;

import org.junit.Test;
import org.noear.solon.ai.chat.ChatModel;
import org.springframework.beans.factory.annotation.Value;

import com.jstarcraft.ai.agent.solon.SolonAgentBrain;

public class SolonAgentBrainTestCase {

    private String agentUrl;

    private String agentKey;

    private String agentModel;

    @Test
    public void testThink() {
        ChatModel.Builder builder = ChatModel.of(this.agentUrl).apiKey(this.agentKey).model(this.agentModel);
        ChatModel model = builder.build();

        SolonAgentBrain brain = new SolonAgentBrain(model, 5);
        brain.think(null, null);
    }

}
