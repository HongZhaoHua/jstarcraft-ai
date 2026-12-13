package com.jstarcraft.ai.agent.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assert;
import org.junit.Test;

import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.MockToolModule;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.core.utility.KeyValue;

/**
 * AgentBrain 监听器模式单元测试
 *
 * @author Birdy
 *
 */
public class AgentBrainListenerTestCase {

    private AgentSkill getSkill() {
        return new AgentSkill() {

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

        };
    }

    /**
     * 按脚本依次回复的大脑(不接模型,只用来驱动思考循环;每次调用都没有用量)
     */
    private AbstractAgentBrain getBrain(int rounds, List<LlmMessage> replies) {
        return getBrain(rounds, replies, Collections.nCopies(replies.size(), null));
    }

    /**
     * 按脚本依次回复的大脑(回复与用量按脚本一一对应,用量可以为 null)
     */
    private AbstractAgentBrain getBrain(int rounds, List<LlmMessage> replies, List<LlmUsage> usages) {
        AtomicInteger cursor = new AtomicInteger(0);
        return new AbstractAgentBrain(rounds) {

            @Override
            protected KeyValue<LlmMessage, LlmUsage> reason(List<LlmMessage> messages, Collection<ToolInvoker> tools) {
                int index = cursor.getAndIncrement();
                return new KeyValue<>(replies.get(index), usages.get(index));
            }

        };
    }

    private AgentContext<AgentMemory> createContext(Collection<ToolInvoker> tools) {
        AgentMemory memory = () -> null;
        return new AgentContext<>("sys", memory, Collections.singletonList(getSkill()), tools);
    }

    @Test
    public void testListenerLifecycleAndFaultIsolation() {
        List<String> events = new ArrayList<>();
        List<String> systems = new ArrayList<>();
        ArrayList<LlmToolCall> firstCalls = new ArrayList<>();
        firstCalls.add(new LlmToolCall("call-1", "activate_skill", "{\"name\":\"demo\"}"));
        ArrayList<LlmToolCall> secondCalls = new ArrayList<>();
        secondCalls.add(new LlmToolCall("call-2", "echo", "{\"message\":\"hello\"}"));

        List<LlmMessage> replies = new ArrayList<>();
        replies.add(LlmMessage.ofAssistant("先激活技能", null, firstCalls));
        replies.add(LlmMessage.ofAssistant("再调用工具", null, secondCalls));
        replies.add(LlmMessage.ofAssistant("最终答案", null, null));
        // 各轮的用量:第 2 轮服务方没有返回用量
        List<LlmUsage> usages = new ArrayList<>();
        usages.add(LlmUsage.of(100, 80, 20, 64));
        usages.add(null);
        usages.add(LlmUsage.of(30, 20, 10, 0));
        List<LlmUsage> audited = new ArrayList<>();

        AbstractAgentBrain brain = getBrain(5, replies, usages);
        brain.addListener(new Slf4jAgentListener());
        brain.addListener(new AgentListener() {

            @Override
            public void onBegin(AgentContext<?> context, List<LlmMessage> messages, int rounds) {
                events.add("start:" + rounds);
            }

            @Override
            public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply, LlmUsage usage) {
                events.add("reason:" + round);
                systems.add(working.get(0).getText());
                audited.add(usage);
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
        brain.addListener(new AgentListener() {

            @Override
            public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply, LlmUsage usage) {
                throw new IllegalStateException("listener boom");
            }

        });

        Collection<ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(new MockToolModule())).values();
        AgentContext<?> context = createContext(tools);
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
        // 用量审计:每轮的用量按顺序原样交给监听器,服务方没有返回用量的那一轮是 null
        Assert.assertEquals("各轮推理交给监听器的用量", Arrays.asList(usages.get(0), null, usages.get(2)), audited);

        // 系统消息要在行动之后、下一轮推理之前刷新,技能激活后的指令才会生效
        String activated = context.buildSystemMessage().getText();
        Assert.assertEquals("每轮推理拿到的系统消息", Arrays.asList("sys", activated, activated), systems);
        Assert.assertTrue("激活技能后系统消息应包含技能指令:" + systems.get(1), systems.get(1).contains("测试指令"));
    }

    @Test
    public void testActivateSkillSchema() {
        AgentContext<?> context = createContext(Collections.emptyList());
        String schema = context.getTools().get(AgentContext.ACTIVATE_SKILL).getInputSchema();

        Assert.assertTrue("activate_skill的入参名应固定为name:" + schema, schema.contains("\"name\":{"));
        Assert.assertTrue("activate_skill的技能名称应必填:" + schema, schema.contains("\"required\":[\"name\"]"));
    }

    @Test
    public void testListenerOnRoundLimitError() {
        List<String> errors = new ArrayList<>();
        ArrayList<LlmToolCall> calls = new ArrayList<>();
        calls.add(new LlmToolCall("call-1", "activate_skill", "{\"name\":\"demo\"}"));

        AbstractAgentBrain brain = getBrain(1, Collections.singletonList(LlmMessage.ofAssistant("继续调工具", null, calls)));
        brain.addListener(new AgentListener() {

            @Override
            public void onException(int round, AgentContext<?> context, Throwable error) {
                errors.add(round + ":" + error.getClass().getSimpleName());
            }

        });

        AgentContext<?> context = createContext(Collections.emptyList());
        try {
            brain.think(context, Collections.singletonList(LlmMessage.ofUser("hi", null)));
            Assert.fail("预期抛出 AgentBrainException");
        } catch (AgentBrainException expected) {
            Assert.assertEquals(Collections.singletonList("1:AgentBrainException"), errors);
        }
    }

}
