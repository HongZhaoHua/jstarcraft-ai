package com.jstarcraft.ai.agent.ai4j;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.jstarcraft.core.utility.StringUtility;

import io.github.lnyocly.ai4j.listener.SseListener;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletion;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletionResponse;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatMessage;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Choice;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Content;
import io.github.lnyocly.ai4j.platform.openai.chat.enums.ChatMessageType;
import io.github.lnyocly.ai4j.platform.openai.tool.ToolCall;
import io.github.lnyocly.ai4j.service.IChatService;

/**
 * 假对话服务(按脚本依次返回预设回复,并录下每次请求;不访问网络)
 *
 * @author Birdy
 *
 */
public class MockChatService implements IChatService {

    /** 正常结束的原因 */
    private static final String STOP = "stop";

    /** 工具调用的结束原因 */
    private static final String TOOL_CALLS = "tool_calls";

    /** 脚本回复(每次 chatCompletion 取用一条) */
    private final List<ChatCompletionResponse> replies;

    /** chatCompletion 时抛出的异常(模拟网络故障,正常时为 null) */
    private final Exception failure;

    /** 录下的请求(按调用顺序) */
    private final List<ChatCompletion> requests = new ArrayList<>();

    private int cursor;

    public MockChatService(ChatCompletionResponse... replies) {
        this(Arrays.asList(replies), null);
    }

    private MockChatService(List<ChatCompletionResponse> replies, Exception failure) {
        this.replies = replies;
        this.failure = failure;
    }

    /**
     * 每次调用都抛出指定异常的服务(模拟网络故障)
     */
    public static MockChatService ofFailure(Exception failure) {
        return new MockChatService(Collections.<ChatCompletionResponse>emptyList(), failure);
    }

    /**
     * 纯文本的脚本回复
     */
    public static ChatCompletionResponse ofReply(String text) {
        return ofMessage(ChatMessage.withAssistant(text));
    }

    /**
     * 带工具调用的脚本回复(text 为 null 时不带正文,与只发起调用、不说话的真实回复一致)
     */
    public static ChatCompletionResponse ofToolCalls(String text, ToolCall... toolCalls) {
        ChatMessage message = ChatMessage.builder().role(ChatMessageType.ASSISTANT.getRole()).content(text == null ? null : Content.ofText(text)).toolCalls(Arrays.asList(toolCalls)).build();
        return ofMessage(message);
    }

    /**
     * 包成只有一个候选的响应
     */
    private static ChatCompletionResponse ofMessage(ChatMessage message) {
        List<ToolCall> toolCalls = message.getToolCalls();
        Choice choice = new Choice();
        choice.setIndex(0);
        choice.setMessage(message);
        choice.setFinishReason(toolCalls == null || toolCalls.isEmpty() ? STOP : TOOL_CALLS);
        ChatCompletionResponse response = new ChatCompletionResponse();
        response.setChoices(Collections.singletonList(choice));
        return response;
    }

    @Override
    public ChatCompletionResponse chatCompletion(ChatCompletion chatCompletion) throws Exception {
        this.requests.add(chatCompletion);
        if (this.failure != null) {
            throw this.failure;
        }
        if (this.cursor >= this.replies.size()) {
            throw new IllegalStateException(StringUtility.format("脚本回复已用完,这是第{}次调用。", this.cursor + 1));
        }
        return this.replies.get(this.cursor++);
    }

    @Override
    public ChatCompletionResponse chatCompletion(String baseUrl, String apiKey, ChatCompletion chatCompletion) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void chatCompletionStream(String baseUrl, String apiKey, ChatCompletion chatCompletion, SseListener eventSourceListener) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void chatCompletionStream(ChatCompletion chatCompletion, SseListener eventSourceListener) {
        throw new UnsupportedOperationException();
    }

    /**
     * 获取第 index 次请求(从 0 开始)
     */
    public ChatCompletion getRequest(int index) {
        return this.requests.get(index);
    }

    /**
     * 获取录下的请求数量
     */
    public int getRequestCount() {
        return this.requests.size();
    }

}
