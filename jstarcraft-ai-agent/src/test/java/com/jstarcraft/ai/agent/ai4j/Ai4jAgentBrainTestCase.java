package com.jstarcraft.ai.agent.ai4j;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.hamcrest.CoreMatchers;
import org.junit.Assert;
import org.junit.Test;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstarcraft.ai.agent.api.AgentBrain;
import com.jstarcraft.ai.agent.api.AgentListener;
import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.AgentSkill;
import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmContentType;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmRole;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.MockToolModule;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.json.JsonUtility;
import com.jstarcraft.core.utility.KeyValue;

import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletion;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletionResponse;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatMessage;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Content.MultiModal;
import io.github.lnyocly.ai4j.platform.openai.chat.enums.ChatMessageType;
import io.github.lnyocly.ai4j.platform.openai.tool.Tool;
import io.github.lnyocly.ai4j.platform.openai.tool.ToolCall;
import io.github.lnyocly.ai4j.platform.openai.usage.Usage;
import io.github.lnyocly.ai4j.platform.openai.usage.UsageDetails;

/**
 * {@link Ai4jAgentBrain} 单元测试(推理阶段的消息与工具双向翻译、用量翻译、入参 Schema 的携带、异常包装、完整思考循环)
 *
 * @author Birdy
 *
 */
public class Ai4jAgentBrainTestCase {

    private Ai4jAgentBrain createBrain(MockChatService service) {
        return new Ai4jAgentBrain(service, "mock", 5);
    }

    /**
     * 取请求里广播的工具名
     */
    private static List<String> getToolNames(ChatCompletion request) {
        List<Tool> tools = request.getTools();
        ArrayList<String> names = new ArrayList<>(tools.size());
        for (Tool tool : tools) {
            names.add(tool.getFunction().getName());
        }
        return names;
    }

    @Test
    public void testReason() {
        ToolCall call = new ToolCall("call-1", "function", new ToolCall.Function("activate_skill", "{\"name\":\"demo\"}"));
        // 第 1 次回复带用量和缓存明细,第 2 次有用量但没有缓存明细,第 3 次没有用量;四个数各不相同
        ChatCompletionResponse firstReply = MockChatService.ofReply("ok");
        Usage cachedUsage = new Usage(80, 20, 100);
        UsageDetails details = new UsageDetails();
        details.setCachedTokens(64L);
        cachedUsage.setPromptTokensDetails(details);
        firstReply.setUsage(cachedUsage);
        ChatCompletionResponse secondReply = MockChatService.ofToolCalls(null, call);
        secondReply.setUsage(new Usage(50, 10, 60));
        MockChatService service = new MockChatService(firstReply, secondReply, MockChatService.ofReply("最终答案"));
        Ai4jAgentBrain brain = createBrain(service);
        ToolInvoker echo = ToolInvoker.scan(Collections.singletonList(new MockToolModule())).get("echo");
        ArrayList<LlmContentBlock> blocks = new ArrayList<>();
        blocks.add(LlmContentBlock.of(LlmContentType.Image, "http://localhost/image.png"));
        blocks.add(LlmContentBlock.of(LlmContentType.Video, "http://localhost/video.mp4"));
        blocks.add(LlmContentBlock.of(LlmContentType.Text, "补充说明"));
        ArrayList<LlmToolCall> calls = new ArrayList<>();
        calls.add(new LlmToolCall("call-1", "echo", "{\"message\":\"你好\"}"));
        ArrayList<LlmToolCall> silentCalls = new ArrayList<>();
        silentCalls.add(new LlmToolCall("call-2", "echo", "{\"message\":\"再来一次\"}"));
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.ofSystem("系统指令"));
        messages.add(LlmMessage.ofUser("你好", null));
        messages.add(LlmMessage.ofUser("看图", blocks));
        messages.add(LlmMessage.ofAssistant("调用工具", null, calls));
        messages.add(LlmMessage.ofTool("echo:你好", "call-1"));
        // 只发起调用、不说话的助手回复,以及异常对象不带提示时的工具结果:文本都是 null
        messages.add(LlmMessage.ofAssistant(null, null, silentCalls));
        messages.add(LlmMessage.ofTool(new NullPointerException(), "call-2"));

        KeyValue<LlmMessage, LlmUsage> first = brain.reason(messages, Collections.singletonList(echo));

        ChatCompletion request = service.getRequest(0);
        Assert.assertThat("模型名应取自构造器", request.getModel(), CoreMatchers.equalTo("mock"));
        Assert.assertThat("工具由思考循环执行,ai4j 的自动执行必须关闭", request.getPassThroughToolCalls(), CoreMatchers.equalTo(true));
        Assert.assertThat("广播的工具", getToolNames(request), CoreMatchers.equalTo(Collections.singletonList("echo")));
        Assert.assertThat("广播的描述应取自 ToolInvoker", request.getTools().get(0).getFunction().getDescription(), CoreMatchers.equalTo(echo.getDescription()));
        List<ChatMessage> prompts = request.getMessages();
        Assert.assertThat("消息应逐条翻译,不增不减", prompts.size(), CoreMatchers.equalTo(7));
        Assert.assertThat("系统消息的角色", prompts.get(0).getRole(), CoreMatchers.equalTo(ChatMessageType.SYSTEM.getRole()));
        Assert.assertThat("系统消息的内容", prompts.get(0).getContent().getText(), CoreMatchers.equalTo("系统指令"));
        Assert.assertThat("纯文本用户消息的内容", prompts.get(1).getContent().getText(), CoreMatchers.equalTo("你好"));
        ChatMessage multimodal = prompts.get(2);
        Assert.assertThat("多模态用户消息的角色", multimodal.getRole(), CoreMatchers.equalTo(ChatMessageType.USER.getRole()));
        List<MultiModal> modals = multimodal.getContent().getMultiModals();
        Assert.assertThat("多模态用户消息的内容块数量(文本 + 图片 + 视频 + 补充文本)", modals.size(), CoreMatchers.equalTo(4));
        Assert.assertThat("多模态用户消息的文本", modals.get(0).getText(), CoreMatchers.equalTo("看图"));
        Assert.assertThat("图片块应翻译成地址", modals.get(1).getImageUrl().getUrl(), CoreMatchers.equalTo("http://localhost/image.png"));
        Assert.assertThat("视频块应翻译成地址", modals.get(2).getVideoUrl().getUrl(), CoreMatchers.equalTo("http://localhost/video.mp4"));
        Assert.assertThat("补充文本块应保留", modals.get(3).getText(), CoreMatchers.equalTo("补充说明"));
        ToolCall toolCall = prompts.get(3).getToolCalls().get(0);
        Assert.assertThat("助手消息的文本", prompts.get(3).getContent().getText(), CoreMatchers.equalTo("调用工具"));
        Assert.assertThat("工具调用标识", toolCall.getId(), CoreMatchers.equalTo("call-1"));
        Assert.assertThat("工具调用类型", toolCall.getType(), CoreMatchers.equalTo("function"));
        Assert.assertThat("工具名称", toolCall.getFunction().getName(), CoreMatchers.equalTo("echo"));
        Assert.assertThat("工具参数原文", toolCall.getFunction().getArguments(), CoreMatchers.equalTo("{\"message\":\"你好\"}"));
        Assert.assertThat("工具消息的内容", prompts.get(4).getContent().getText(), CoreMatchers.equalTo("echo:你好"));
        Assert.assertThat("工具消息应带上对应的工具调用标识", prompts.get(4).getToolCallId(), CoreMatchers.equalTo("call-1"));
        Assert.assertThat("文本为 null 的助手消息应按空串发送", prompts.get(5).getContent().getText(), CoreMatchers.equalTo(""));
        Assert.assertThat("文本为 null 的助手消息仍应带上工具调用", prompts.get(5).getToolCalls().size(), CoreMatchers.equalTo(1));
        Assert.assertThat("文本为 null 的工具消息应按空串发送", prompts.get(6).getContent().getText(), CoreMatchers.equalTo(""));

        // 用量按框架给的原值翻译:输入、输出、全部、缓存命中各不相同,参数传反顺序会在这里暴露
        LlmUsage usage = first.getValue();
        Assert.assertThat("全部Tokens应取总token", usage.getTotalTokens(), CoreMatchers.equalTo(100L));
        Assert.assertThat("输出Tokens应取完成token", usage.getOutputTokens(), CoreMatchers.equalTo(20L));
        Assert.assertThat("输入Tokens应取提示词token", usage.getInputTokens(), CoreMatchers.equalTo(80L));
        Assert.assertThat("缓存命中总量应取缓存token", usage.getCacheTokens(), CoreMatchers.equalTo(64L));

        KeyValue<LlmMessage, LlmUsage> second = brain.reason(Collections.singletonList(LlmMessage.ofUser("hi", null)), Collections.emptyList());
        Assert.assertThat("有用量但没有缓存明细时,缓存命中总量为 0", second.getValue().getCacheTokens(), CoreMatchers.equalTo(0L));
        LlmMessage toolCalls = second.getKey();
        Assert.assertThat("没有工具时不应广播空的工具列表", service.getRequest(1).getTools(), CoreMatchers.nullValue());
        Assert.assertThat("回复的角色", toolCalls.getRole(), CoreMatchers.equalTo(LlmRole.ASSISTANT));
        Assert.assertThat("只发起调用的回复没有正文", toolCalls.getText(), CoreMatchers.nullValue());
        Assert.assertThat("模型发起的工具调用数量", toolCalls.getToolCalls().size(), CoreMatchers.equalTo(1));
        LlmToolCall replyCall = toolCalls.getToolCalls().get(0);
        Assert.assertThat("工具调用标识", replyCall.getId(), CoreMatchers.equalTo("call-1"));
        Assert.assertThat("工具名称", replyCall.getName(), CoreMatchers.equalTo("activate_skill"));
        Assert.assertThat("工具参数原文", replyCall.getArguments(), CoreMatchers.equalTo("{\"name\":\"demo\"}"));

        KeyValue<LlmMessage, LlmUsage> third = brain.reason(Collections.singletonList(LlmMessage.ofUser("hi", null)), Collections.emptyList());
        Assert.assertThat("纯文本回复的文本", third.getKey().getText(), CoreMatchers.equalTo("最终答案"));
        Assert.assertNull("纯文本回复不应带工具调用", third.getKey().getToolCalls());
        Assert.assertNull("服务方没有返回用量时应为 null,不补成 0", third.getValue());
    }

    /**
     * 入参 Schema 要原样到达模型。ai4j 的各个对话服务序列化请求的方式不同,这里分别按三种方式检查:
     * 整份请求交给 Jackson(OpenAi、GLM 等)、取走 getParameters() 后交给 Jackson(Anthropic)、交给 fastjson2(Ollama)。
     * Gson(DashScope)只认字段,拿到的是类型化视图;本模块不依赖 Gson,没有纳入用例
     */
    @Test
    public void testToolSchema() throws Exception {
        class Location {

            @ToolVariable(name = "city", description = "城市", required = true)
            public String city;

        }
        class Address {

            @ToolVariable(name = "detail", description = "详细地址")
            public String detail;

            @ToolVariable(name = "location", description = "所在位置")
            public Location location;

        }
        // Map 载荷与嵌套对象:强类型的 Parameter 装不下它们
        Object module = new Object() {

            @ToolCommand(description = "设置属性")
            public String setAttributes(@ToolVariable(name = "attributes", description = "属性名与属性值") Map<String, String> attributes) {
                return "ok";
            }

            @ToolCommand(description = "创建地址")
            public String createAddress(@ToolVariable(name = "address", description = "地址载荷") Address address) {
                return "ok";
            }

        };
        Map<String, ToolInvoker> tools = new LinkedHashMap<>(ToolInvoker.scan(Collections.singletonList(new MockToolModule())));
        tools.put("setAttributes", ToolInvoker.valueOf(module, module.getClass().getDeclaredMethod("setAttributes", Map.class)));
        tools.put("createAddress", ToolInvoker.valueOf(module, module.getClass().getDeclaredMethod("createAddress", Address.class)));
        List<ToolInvoker> invokers = new ArrayList<>(tools.values());

        MockChatService service = new MockChatService(MockChatService.ofReply("ok"));
        createBrain(service).reason(Collections.singletonList(LlmMessage.ofUser("hi", null)), invokers);

        ChatCompletion request = service.getRequest(0);
        List<Tool> functions = request.getTools();
        ObjectMapper mapper = new ObjectMapper();
        JsonNode wire = JsonUtility.string2Json(mapper.writeValueAsString(request));
        Assert.assertThat("passThroughToolCalls 只是 ai4j 的本地开关,不应进入请求体", wire.has("passThroughToolCalls"), CoreMatchers.equalTo(false));
        Assert.assertThat("广播的工具数量", functions.size(), CoreMatchers.equalTo(invokers.size()));
        for (int index = 0, size = functions.size(); index < size; index++) {
            ToolInvoker invoker = invokers.get(index);
            JsonNode schema = JsonUtility.string2Json(invoker.getInputSchema());
            Tool.Function function = functions.get(index).getFunction();
            Assert.assertThat("工具类型", wire.at("/tools/" + index + "/type").asText(), CoreMatchers.equalTo("function"));
            Assert.assertThat("工具名称", function.getName(), CoreMatchers.equalTo(invoker.getName()));
            Assert.assertThat("广播的描述应取自 ToolInvoker", function.getDescription(), CoreMatchers.equalTo(invoker.getDescription()));
            Assert.assertThat("整份请求经 Jackson 序列化后,入参 Schema 应与 ToolInvoker 的完全一致:" + invoker.getName(), wire.at("/tools/" + index + "/function/parameters"), CoreMatchers.equalTo(schema));
            Assert.assertThat("getParameters() 经 Jackson 序列化后,入参 Schema 应与 ToolInvoker 的完全一致:" + invoker.getName(), JsonUtility.string2Json(mapper.writeValueAsString(function.getParameters())), CoreMatchers.equalTo(schema));
            JSONObject tool = JSON.parseObject(JSON.toJSONString(functions.get(index)));
            Assert.assertThat("经 fastjson2 序列化后,入参 Schema 应与 ToolInvoker 的完全一致:" + invoker.getName(), JsonUtility.string2Json(tool.getJSONObject("function").getJSONObject("parameters").toJSONString()), CoreMatchers.equalTo(schema));
        }
    }

    @Test
    public void testThink() throws Exception {
        // 三次模型调用各带用量,数值互不相同
        ChatCompletionResponse first = MockChatService.ofToolCalls(null, new ToolCall("call-1", "function", new ToolCall.Function("activate_skill", "{\"name\":\"demo\"}")));
        first.setUsage(new Usage(90, 10, 100));
        ChatCompletionResponse second = MockChatService.ofToolCalls(null, new ToolCall("call-2", "function", new ToolCall.Function("echo", "{\"message\":\"hello\"}")));
        second.setUsage(new Usage(120, 15, 135));
        ChatCompletionResponse third = MockChatService.ofReply("最终答案");
        third.setUsage(new Usage(150, 20, 170));
        MockChatService service = new MockChatService(first, second, third);
        AgentBrain brain = createBrain(service);
        // 用量审计:每次模型调用的用量都经 onReason 交给监听器,由监听器自己累加
        List<LlmUsage> usages = new ArrayList<>();
        brain.addListener(new AgentListener() {

            @Override
            public void onReason(int round, AgentContext<?> context, List<LlmMessage> working, LlmMessage reply, LlmUsage usage) {
                usages.add(usage);
            }

        });
        AgentSkill skill = new AgentSkill() {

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
        AgentMemory memory = () -> "9527";
        AgentContext<AgentMemory> context = new AgentContext<>("sys", memory, Collections.singletonList(skill), ToolInvoker.scan(Collections.singletonList(new MockToolModule())).values());

        LlmMessage result = brain.think(context, Collections.singletonList(LlmMessage.ofUser("hi", null)));

        long totalTokens = 0;
        for (LlmUsage usage : usages) {
            totalTokens += usage.getTotalTokens();
        }
        Assert.assertThat("每次模型调用的用量都应交给监听器", usages.size(), CoreMatchers.equalTo(3));
        Assert.assertThat("三次模型调用的全部Tokens之和", totalTokens, CoreMatchers.equalTo(405L));
        Assert.assertThat("思考消耗的轮次", service.getRequestCount(), CoreMatchers.equalTo(3));
        Assert.assertThat("最终回复", result.getText(), CoreMatchers.equalTo("最终答案"));
        Assert.assertThat("技能激活前只有内置的 activate_skill", getToolNames(service.getRequest(0)), CoreMatchers.equalTo(Arrays.asList("activate_skill")));
        Assert.assertThat("技能激活后应带上该技能的工具", getToolNames(service.getRequest(1)), CoreMatchers.equalTo(Arrays.asList("activate_skill", "echo")));

        List<ChatMessage> prompts = service.getRequest(2).getMessages();
        Assert.assertThat("最后一轮的消息数(系统 + 用户 + 两轮的调用与结果)", prompts.size(), CoreMatchers.equalTo(6));
        Assert.assertThat("系统消息应在技能激活后刷新", prompts.get(0).getContent().getText(), CoreMatchers.equalTo(context.buildSystemMessage().getText()));
        Assert.assertThat("只发起调用的助手回复回放时应按空串发送", prompts.get(2).getContent().getText(), CoreMatchers.equalTo(""));
        Assert.assertThat("回放的技能激活调用", prompts.get(2).getToolCalls().get(0).getFunction().getName(), CoreMatchers.equalTo("activate_skill"));
        Assert.assertThat("工具结果应回放", prompts.get(5).getContent().getText(), CoreMatchers.equalTo("echo:hello:9527"));
        Assert.assertThat("工具结果应对应到工具调用", prompts.get(5).getToolCallId(), CoreMatchers.equalTo("call-2"));
        // 回放后的请求要能序列化成请求体:ai4j 的消息正文不接受 null,否则这里会抛 Invalid content state
        Assert.assertThat("回放后的请求应能序列化", JsonUtility.string2Json(new ObjectMapper().writeValueAsString(service.getRequest(2))).at("/messages").size(), CoreMatchers.equalTo(6));
    }

    @Test
    public void testReasonFailure() {
        try {
            createBrain(MockChatService.ofFailure(new IOException("connection refused"))).reason(Collections.emptyList(), Collections.emptyList());
            Assert.fail("调用出错时应抛出");
        } catch (RuntimeException exception) {
            Assert.assertThat("原始异常应作为原因保留", exception.getCause(), CoreMatchers.instanceOf(IOException.class));
            Assert.assertThat("原始异常的提示应保留", exception.getCause().getMessage(), CoreMatchers.equalTo("connection refused"));
        }

        // 响应里没有候选回复时抛出,不把空消息当成回复
        try {
            createBrain(new MockChatService(new ChatCompletionResponse())).reason(Collections.emptyList(), Collections.emptyList());
            Assert.fail("响应没有候选回复时应抛出");
        } catch (IllegalStateException exception) {
            Assert.assertThat("异常提示应说明该检查什么", exception.getMessage(), CoreMatchers.containsString("模型名称"));
        }
        try {
            createBrain(new MockChatService((ChatCompletionResponse) null)).reason(Collections.emptyList(), Collections.emptyList());
            Assert.fail("响应为 null 时应抛出");
        } catch (IllegalStateException expected) {
        }

        // ai4j 的多模态内容没有音频:应抛出,而不是悄悄丢掉
        ArrayList<LlmContentBlock> blocks = new ArrayList<>();
        blocks.add(LlmContentBlock.of(LlmContentType.Audio, "http://localhost/audio.mp3"));
        try {
            createBrain(new MockChatService()).reason(Collections.singletonList(LlmMessage.ofUser("听音", blocks)), Collections.emptyList());
            Assert.fail("ai4j 发不出音频内容块时应抛出");
        } catch (UnsupportedOperationException exception) {
            Assert.assertThat("异常提示应点名发不出去的内容块类型", exception.getMessage(), CoreMatchers.containsString("Audio"));
        }
    }

}
