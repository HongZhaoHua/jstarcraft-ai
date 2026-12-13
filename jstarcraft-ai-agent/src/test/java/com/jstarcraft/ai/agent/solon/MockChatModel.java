package com.jstarcraft.ai.agent.solon;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.noear.solon.ai.AiUsage;
import org.noear.solon.ai.chat.ChatConfig;
import org.noear.solon.ai.chat.ChatException;
import org.noear.solon.ai.chat.ChatModel;
import org.noear.solon.ai.chat.ChatOptions;
import org.noear.solon.ai.chat.ChatRequestDesc;
import org.noear.solon.ai.chat.ChatResponse;
import org.noear.solon.ai.chat.ChatSession;
import org.noear.solon.ai.chat.content.ContentBlock;
import org.noear.solon.ai.chat.event.ChatEvent;
import org.noear.solon.ai.chat.event.ChatEventFilter;
import org.noear.solon.ai.chat.message.AssistantMessage;
import org.noear.solon.ai.chat.message.ChatMessage;
import org.noear.solon.ai.chat.source.Citation;
import org.noear.solon.ai.chat.source.SearchResult;
import org.noear.solon.ai.chat.tool.ToolCall;

import com.jstarcraft.core.utility.StringUtility;

import reactor.core.publisher.Flux;

/**
 * 假对话模型(按脚本依次返回预设回复,并录下每次请求的消息与选项;不访问网络)
 *
 * @author Birdy
 *
 */
public class MockChatModel extends ChatModel {

    /** 脚本回复(每次 call 取用一条) */
    private final List<ChatResponse> replies;

    /** call 时抛出的异常(模拟网络故障,正常时为 null) */
    private final IOException failure;

    /** 录下的提示消息(按请求顺序) */
    private final List<List<ChatMessage>> prompts = new ArrayList<>();

    /** 录下的请求选项(按请求顺序) */
    private final List<ChatOptions> options = new ArrayList<>();

    private int cursor;

    public MockChatModel(ChatResponse... replies) {
        this(Arrays.asList(replies), null);
    }

    private MockChatModel(List<ChatResponse> replies, IOException failure) {
        super(mockConfig());
        this.replies = replies;
        this.failure = failure;
    }

    /**
     * 每次调用都抛出指定异常的模型(模拟网络故障)
     */
    public static MockChatModel ofFailure(IOException failure) {
        return new MockChatModel(Collections.emptyList(), failure);
    }

    /**
     * 纯文本的脚本回复
     */
    public static ChatResponse ofReply(String text) {
        return new Reply(new AssistantMessage(text), null);
    }

    /**
     * 带用量的纯文本脚本回复
     */
    public static ChatResponse ofReply(String text, AiUsage usage) {
        return new Reply(new AssistantMessage(text), null, usage);
    }

    /**
     * 带工具调用的脚本回复
     */
    public static ChatResponse ofToolCalls(String text, ToolCall... toolCalls) {
        return new Reply(new AssistantMessage(text, null, Arrays.asList(toolCalls), null), null);
    }

    /**
     * 出错的脚本回复
     */
    public static ChatResponse ofError(String message) {
        return new Reply(null, new ChatException(message));
    }

    /**
     * 生成够通过构造器校验的配置(地址与模型随意,服务方指定 openai 以选中方言)
     */
    private static ChatConfig mockConfig() {
        ChatConfig config = new ChatConfig();
        config.setApiUrl("http://localhost");
        config.setApiKey("mock");
        config.setProvider("openai");
        config.setModel("mock");
        return config;
    }

    @Override
    public ChatRequestDesc prompt(List<ChatMessage> messages) {
        Request request = new Request(this);
        this.prompts.add(new ArrayList<>(messages));
        this.options.add(request.options);
        return request;
    }

    /**
     * 取用脚本里的下一条回复(预设了异常或脚本耗尽时抛出)
     */
    private ChatResponse reply() throws IOException {
        if (this.failure != null) {
            throw this.failure;
        }
        if (this.cursor >= this.replies.size()) {
            throw new IllegalStateException(StringUtility.format("脚本回复已用完,这是第{}次调用。", this.cursor + 1));
        }
        return this.replies.get(this.cursor++);
    }

    /**
     * 获取第 index 次请求的提示消息(从 0 开始)
     */
    public List<ChatMessage> getPrompt(int index) {
        return this.prompts.get(index);
    }

    /**
     * 获取第 index 次请求的选项(从 0 开始)
     */
    public ChatOptions getOptions(int index) {
        return this.options.get(index);
    }

    /**
     * 假对话请求(记下调用方设置的选项,call 时向所属模型取下一条脚本回复)
     *
     * @author Birdy
     *
     */
    private static class Request implements ChatRequestDesc {

        /** 所属模型 */
        private final MockChatModel model;

        /** 调用方设置的选项 */
        private final ChatOptions options = new ChatOptions();

        Request(MockChatModel model) {
            this.model = model;
        }

        @Override
        public Request options(Consumer<ChatOptions> consumer) {
            consumer.accept(this.options);
            return this;
        }

        @Override
        public ChatResponse call() throws IOException {
            return this.model.reply();
        }

        @Override
        public Request session(ChatSession session) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Request role(String role) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Request instruction(String instruction) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Request systemPrompt(String systemPrompt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Request options(ChatOptions options) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Request eventFilter(ChatEventFilter eventFilter) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Flux<ChatEvent> stream() {
            throw new UnsupportedOperationException();
        }

    }

    /**
     * 假对话回复(只承载助手消息与错误,推理流程不读取的通道一律给空值)
     *
     * @author Birdy
     *
     */
    private static class Reply implements ChatResponse {

        /** 助手消息(出错时为 null) */
        private final AssistantMessage message;

        /** 错误(正常回复时为 null) */
        private final ChatException error;

        /** 用量(服务方没有返回用量时为 null) */
        private final AiUsage usage;

        Reply(AssistantMessage message, ChatException error) {
            this(message, error, null);
        }

        Reply(AssistantMessage message, ChatException error, AiUsage usage) {
            this.message = message;
            this.error = error;
            this.usage = usage;
        }

        @Override
        public AssistantMessage getMessage() {
            return message;
        }

        @Override
        public ChatException getError() {
            return error;
        }

        @Override
        public String getFrameRaw() {
            return null;
        }

        @Override
        public boolean isTerminal() {
            return true;
        }

        @Override
        public String getModel() {
            return "mock";
        }

        @Override
        public boolean isEmpty() {
            return message == null;
        }

        @Override
        public boolean hasContent() {
            return message != null && message.hasText();
        }

        @Override
        public String getContent() {
            return null;
        }

        @Override
        public String getText() {
            return null;
        }

        @Override
        public String getThinking() {
            return null;
        }

        @Override
        public List<ToolCall> getToolCalls() {
            return null;
        }

        @Override
        public List<ContentBlock> getBlocks() {
            return null;
        }

        @Override
        public List<SearchResult> getSearchResults() {
            return null;
        }

        @Override
        public List<Citation> getCitations() {
            return null;
        }

        @Override
        public String getFinishReason() {
            return null;
        }

        @Override
        public AiUsage getUsage() {
            return usage;
        }

        @Override
        public List<ChatEvent> getEvents() {
            return new ArrayList<>();
        }

    }

}
