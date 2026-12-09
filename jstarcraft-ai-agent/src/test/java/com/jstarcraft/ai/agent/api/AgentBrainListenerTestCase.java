package com.jstarcraft.ai.agent.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assert;
import org.junit.Test;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolModule;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;

/**
 * AgentBrain 监听器模式单元测试
 *
 * @author Birdy
 *
 */
public class AgentBrainListenerTestCase {

    @ToolModule
    public static class EchoModule {

        @ToolCommand(name = "echo", description = "原样返回文本")
        public String echo(@ToolVariable(name = "text", description = "文本", required = true) String text) {
            return "echo:" + text;
        }

    }

    private static class StubSkill implements AgentSkill {

        @Override
        public String getName() {
            return "demo";
        }

        @Override
        public String getDescription() {
            return "测试技能";
        }

        @Override
        public String getInstruction() {
            return "测试指令";
        }

        @Override
        public List<String> getTools() {
            return Collections.singletonList("echo");
        }

    }

    private static class ScriptedBrain extends AbstractAgentBrain {

        private final List<LlmMessage> replies;

        private final AtomicInteger cursor = new AtomicInteger(0);

        ScriptedBrain(int rounds, List<LlmMessage> replies) {
            super(rounds);
            this.replies = replies;
        }

        @Override
        protected LlmMessage reason(List<LlmMessage> messages, Collection<ToolInvoker> tools) {
            return this.replies.get(this.cursor.getAndIncrement());
        }

    }

    @Test
    public void testListenerLifecycleAndFaultIsolation() {
        List<String> events = new ArrayList<>();
        ArrayList<LlmToolCall> firstCalls = new ArrayList<>();
        firstCalls.add(new LlmToolCall("call-1", "activate_skill", "{\"name\":\"demo\"}"));
        ArrayList<LlmToolCall> secondCalls = new ArrayList<>();
        secondCalls.add(new LlmToolCall("call-2", "echo", "{\"text\":\"hello\"}"));

        List<LlmMessage> replies = new ArrayList<>();
        replies.add(LlmMessage.ofAssistant("先激活技能", null, firstCalls));
        replies.add(LlmMessage.ofAssistant("再调用工具", null, secondCalls));
        replies.add(LlmMessage.ofAssistant("最终答案", null, null));

        ScriptedBrain brain = new ScriptedBrain(5, replies);
        brain.addListener(new LoggingAgentBrainListener());
        brain.addListener(new AgentBrainListener() {

            @Override
            public void onBegin(AgentContext<?> context, List<LlmMessage> messages, int rounds) {
                events.add("start:" + rounds);
            }

            @Override
            public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply) {
                events.add("reason:" + round);
            }

            @Override
            public void onAction(int round, AgentContext<?> context, List<LlmToolCall> calls, List<LlmMessage> results) {
                events.add("action:" + round + ":" + calls.get(0).getName());
            }

            @Override
            public void onEnd(int rounds, AgentContext<?> context, LlmMessage reply) {
                events.add("complete:" + rounds + ":" + reply.getText());
            }

        });
        // 监听器自身抛异常不得中断思考主流程
        brain.addListener(new AgentBrainListener() {

            @Override
            public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply) {
                throw new IllegalStateException("listener boom");
            }

        });

        Collection<ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(new EchoModule())).values();
        AgentContext<?> context = new AgentContext<>("sys", null, Collections.singletonList(new StubSkill()), tools);
        LlmMessage result = brain.think(context, Collections.singletonList(LlmMessage.ofUser("hi", null)));

        Assert.assertEquals("最终答案", result.getText());
        Assert.assertEquals(7, events.size());
        Assert.assertEquals("start:5", events.get(0));
        Assert.assertEquals("reason:1", events.get(1));
        Assert.assertEquals("action:1:activate_skill", events.get(2));
        Assert.assertEquals("reason:2", events.get(3));
        Assert.assertEquals("action:2:echo", events.get(4));
        Assert.assertEquals("reason:3", events.get(5));
        Assert.assertEquals("complete:3:最终答案", events.get(6));
    }

    @Test
    public void testActivateSkillSchema() {
        AgentContext<?> context = new AgentContext<>("sys", null, Collections.singletonList(new StubSkill()), Collections.emptyList());
        String schema = context.getTools().get(AgentContext.ACTIVATE_SKILL).getInputSchema();

        Assert.assertTrue("activate_skill的入参名应固定为name:" + schema, schema.contains("\"name\":{"));
        Assert.assertTrue("activate_skill的技能名称应必填:" + schema, schema.contains("\"required\":[\"name\"]"));
    }

    @Test
    public void testListenerOnRoundLimitError() {
        List<String> errors = new ArrayList<>();
        ArrayList<LlmToolCall> calls = new ArrayList<>();
        calls.add(new LlmToolCall("call-1", "activate_skill", "{\"name\":\"demo\"}"));

        ScriptedBrain brain = new ScriptedBrain(1, Collections.singletonList(LlmMessage.ofAssistant("继续调工具", null, calls)));
        brain.addListener(new AgentBrainListener() {

            @Override
            public void onException(int round, AgentContext<?> context, Throwable error) {
                errors.add(round + ":" + error.getClass().getSimpleName());
            }

        });

        AgentContext<?> context = new AgentContext<>("sys", null, Collections.singletonList(new StubSkill()), Collections.emptyList());
        try {
            brain.think(context, Collections.singletonList(LlmMessage.ofUser("hi", null)));
            Assert.fail("预期抛出 AgentBrainException");
        } catch (AgentBrainException expected) {
            Assert.assertEquals(Collections.singletonList("1:AgentBrainException"), errors);
        }
    }

}
