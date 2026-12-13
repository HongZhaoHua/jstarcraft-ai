package com.jstarcraft.ai.agent.solon;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.hamcrest.CoreMatchers;
import org.junit.Assert;
import org.junit.Test;
import org.noear.solon.ai.AiUsage;
import org.noear.solon.ai.chat.ChatException;
import org.noear.solon.ai.chat.ChatOptions;
import org.noear.solon.ai.chat.ChatRole;
import org.noear.solon.ai.chat.content.AudioBlock;
import org.noear.solon.ai.chat.content.ContentBlock;
import org.noear.solon.ai.chat.content.ImageBlock;
import org.noear.solon.ai.chat.content.TextBlock;
import org.noear.solon.ai.chat.content.VideoBlock;
import org.noear.solon.ai.chat.message.AssistantMessage;
import org.noear.solon.ai.chat.message.ChatMessage;
import org.noear.solon.ai.chat.message.ToolMessage;
import org.noear.solon.ai.chat.message.UserMessage;
import org.noear.solon.ai.chat.tool.FunctionTool;
import org.noear.solon.ai.chat.tool.ToolCall;

import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmContentType;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmRole;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.MockToolModule;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.core.utility.KeyValue;

/**
 * {@link SolonAgentBrain} 单元测试(推理阶段的消息与工具双向翻译、用量翻译、异常包装)
 *
 * @author Birdy
 *
 */
public class SolonAgentBrainTestCase {

    private SolonAgentBrain createBrain(MockChatModel model) {
        return new SolonAgentBrain(model, 5);
    }

    @Test
    public void testReason() {
        // 第 1 次回复带用量,四个数各不相同;后两次没有用量
        AiUsage aiUsage = AiUsage.builder().promptTokens(80).thinkTokens(5).completionTokens(20).totalTokens(100).cacheReadInputTokens(64).build();
        MockChatModel model = new MockChatModel(MockChatModel.ofReply("ok", aiUsage), MockChatModel.ofToolCalls("先激活技能", new ToolCall(null, "call-1", "activate_skill", "{\"name\":\"demo\"}", null)), MockChatModel.ofReply("最终答案"));
        SolonAgentBrain brain = createBrain(model);
        ToolInvoker echo = ToolInvoker.scan(Collections.singletonList(new MockToolModule())).get("echo");
        ArrayList<LlmContentBlock> blocks = new ArrayList<>();
        blocks.add(LlmContentBlock.of(LlmContentType.Image, "http://localhost/image.png"));
        blocks.add(LlmContentBlock.of(LlmContentType.Video, "http://localhost/video.mp4"));
        blocks.add(LlmContentBlock.of(LlmContentType.Audio, "http://localhost/audio.mp3"));
        blocks.add(LlmContentBlock.of(LlmContentType.Text, "补充说明"));
        ArrayList<LlmToolCall> calls = new ArrayList<>();
        calls.add(new LlmToolCall("call-1", "echo", "{\"message\":\"你好\"}"));
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.ofSystem("系统指令"));
        messages.add(LlmMessage.ofUser("你好", null));
        messages.add(LlmMessage.ofUser("看图", blocks));
        messages.add(LlmMessage.ofAssistant("调用工具", null, calls));
        messages.add(LlmMessage.ofTool("echo:你好", "call-1"));

        KeyValue<LlmMessage, LlmUsage> first = brain.reason(messages, Collections.singletonList(echo));

        List<ChatMessage> prompt = model.getPrompt(0);
        Assert.assertThat("消息应逐条翻译,不增不减", prompt.size(), CoreMatchers.equalTo(5));
        Assert.assertThat("系统消息的角色", prompt.get(0).getRole(), CoreMatchers.equalTo(ChatRole.SYSTEM));
        Assert.assertThat("系统消息的内容", prompt.get(0).getContent(), CoreMatchers.equalTo("系统指令"));
        Assert.assertThat("纯文本用户消息的角色", prompt.get(1).getRole(), CoreMatchers.equalTo(ChatRole.USER));
        Assert.assertThat("纯文本用户消息的内容", prompt.get(1).getContent(), CoreMatchers.equalTo("你好"));
        UserMessage multimodal = (UserMessage) prompt.get(2);
        Assert.assertThat("多模态用户消息的文本", multimodal.getContent(), CoreMatchers.equalTo("看图"));
        List<ContentBlock> contents = multimodal.getBlocks();
        Assert.assertThat("多模态用户消息的内容块数量(文本 + 图片 + 视频 + 音频 + 补充文本)", contents.size(), CoreMatchers.equalTo(5));
        Assert.assertThat("图片块应翻译成地址", ((ImageBlock) contents.get(1)).getUrl(), CoreMatchers.equalTo("http://localhost/image.png"));
        Assert.assertThat("视频块应翻译成地址", ((VideoBlock) contents.get(2)).getUrl(), CoreMatchers.equalTo("http://localhost/video.mp4"));
        Assert.assertThat("音频块应翻译成地址", ((AudioBlock) contents.get(3)).getUrl(), CoreMatchers.equalTo("http://localhost/audio.mp3"));
        Assert.assertThat("补充文本块应保留", ((TextBlock) contents.get(4)).getContent(), CoreMatchers.equalTo("补充说明"));
        AssistantMessage assistant = (AssistantMessage) prompt.get(3);
        Assert.assertThat("助手消息的文本", assistant.getText(), CoreMatchers.equalTo("调用工具"));
        Assert.assertThat("助手消息的工具调用数量", assistant.getToolCalls().size(), CoreMatchers.equalTo(1));
        ToolCall toolCall = assistant.getToolCalls().get(0);
        Assert.assertThat("工具调用标识", toolCall.getId(), CoreMatchers.equalTo("call-1"));
        Assert.assertThat("工具名称", toolCall.getName(), CoreMatchers.equalTo("echo"));
        Assert.assertThat("工具参数原文", toolCall.getArgumentsStr(), CoreMatchers.equalTo("{\"message\":\"你好\"}"));
        ToolMessage tool = (ToolMessage) prompt.get(4);
        Assert.assertThat("工具消息的角色", tool.getRole(), CoreMatchers.equalTo(ChatRole.TOOL));
        Assert.assertThat("工具消息的内容", tool.getContent(), CoreMatchers.equalTo("echo:你好"));
        Assert.assertThat("工具消息应带上对应的工具调用标识", tool.getToolCallId(), CoreMatchers.equalTo("call-1"));

        ChatOptions options = model.getOptions(0);
        Assert.assertThat("工具由思考循环执行,模型的自动调用必须关闭", options.isAutoToolCall(), CoreMatchers.equalTo(false));
        FunctionTool broadcast = options.tool("echo");
        Assert.assertNotNull("工具未广播给模型", broadcast);
        Assert.assertThat("广播的描述应取自 ToolInvoker", broadcast.description(), CoreMatchers.equalTo(echo.getDescription()));
        Assert.assertThat("广播的入参 Schema 应取自 ToolInvoker", broadcast.inputSchema(), CoreMatchers.equalTo(echo.getInputSchema()));

        // 用量按框架给的原值翻译:输入、输出、全部、缓存命中各不相同,参数传反顺序会在这里暴露
        LlmUsage usage = first.getValue();
        Assert.assertThat("全部Tokens应取总token", usage.getTotalTokens(), CoreMatchers.equalTo(100L));
        Assert.assertThat("输出Tokens应取完成token", usage.getOutputTokens(), CoreMatchers.equalTo(20L));
        Assert.assertThat("输入Tokens应取提示词token", usage.getInputTokens(), CoreMatchers.equalTo(80L));
        Assert.assertThat("缓存命中总量应取缓存读取token", usage.getCacheTokens(), CoreMatchers.equalTo(64L));

        LlmMessage toolCalls = brain.reason(Collections.singletonList(LlmMessage.ofUser("hi", null)), Collections.emptyList()).getKey();
        Assert.assertThat("回复的角色", toolCalls.getRole(), CoreMatchers.equalTo(LlmRole.ASSISTANT));
        Assert.assertThat("回复的文本", toolCalls.getText(), CoreMatchers.equalTo("先激活技能"));
        Assert.assertThat("模型发起的工具调用数量", toolCalls.getToolCalls().size(), CoreMatchers.equalTo(1));
        LlmToolCall call = toolCalls.getToolCalls().get(0);
        Assert.assertThat("工具调用标识", call.getId(), CoreMatchers.equalTo("call-1"));
        Assert.assertThat("工具名称", call.getName(), CoreMatchers.equalTo("activate_skill"));
        Assert.assertThat("工具参数原文", call.getArguments(), CoreMatchers.equalTo("{\"name\":\"demo\"}"));

        KeyValue<LlmMessage, LlmUsage> third = brain.reason(Collections.singletonList(LlmMessage.ofUser("hi", null)), Collections.emptyList());
        Assert.assertThat("纯文本回复的文本", third.getKey().getText(), CoreMatchers.equalTo("最终答案"));
        Assert.assertNull("纯文本回复不应带工具调用", third.getKey().getToolCalls());
        Assert.assertNull("服务方没有返回用量时应为 null,不补成 0", third.getValue());
    }

    @Test
    public void testReasonFailure() {
        try {
            createBrain(new MockChatModel(MockChatModel.ofError("服务端出错"))).reason(Collections.emptyList(), Collections.emptyList());
            Assert.fail("响应带错误时应抛出,而不是把空消息当成回复");
        } catch (RuntimeException exception) {
            Assert.assertThat("原始错误应作为原因保留", exception.getCause(), CoreMatchers.instanceOf(ChatException.class));
            Assert.assertThat("原始错误的提示应保留", exception.getCause().getMessage(), CoreMatchers.equalTo("服务端出错"));
        }

        try {
            createBrain(MockChatModel.ofFailure(new IOException("connection refused"))).reason(Collections.emptyList(), Collections.emptyList());
            Assert.fail("调用出错时应抛出");
        } catch (RuntimeException exception) {
            Assert.assertThat("原始异常应作为原因保留", exception.getCause(), CoreMatchers.instanceOf(IOException.class));
            Assert.assertThat("原始异常的提示应保留", exception.getCause().getMessage(), CoreMatchers.equalTo("connection refused"));
        }
    }

}
