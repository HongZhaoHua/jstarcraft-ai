package com.jstarcraft.ai.agent.ai4j;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstarcraft.ai.agent.api.AbstractAgentBrain;
import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.core.common.conversion.json.JsonUtility;
import com.jstarcraft.core.utility.KeyValue;
import com.jstarcraft.core.utility.StringUtility;

import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletion;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatCompletionResponse;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.ChatMessage;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Choice;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Content;
import io.github.lnyocly.ai4j.platform.openai.chat.entity.Content.MultiModal;
import io.github.lnyocly.ai4j.platform.openai.chat.enums.ChatMessageType;
import io.github.lnyocly.ai4j.platform.openai.tool.Tool;
import io.github.lnyocly.ai4j.platform.openai.tool.ToolCall;
import io.github.lnyocly.ai4j.platform.openai.usage.Usage;
import io.github.lnyocly.ai4j.service.IChatService;

/**
 * ai4j 大脑实现(消息用 OpenAI 兼容的形态,平台差异由 ai4j 的各个 IChatService 实现转换;IChatService 与模型名由使用方装配后经构造器注入——与Spring解耦)
 *
 * <pre>
 * 思考循环由 AbstractAgentBrain 驱动:本类只做单次推理与消息模型翻译;
 * 工具集为本项目自有 ToolInvoker,其名称、描述与 inputSchema 原样广播(passThroughToolCalls 打开,ai4j 不执行工具)。
 * </pre>
 *
 * @author Birdy
 *
 */
public class Ai4jAgentBrain extends AbstractAgentBrain {

    private static final Logger logger = LoggerFactory.getLogger(Ai4jAgentBrain.class);

    /** 工具类型(OpenAI兼容协议目前只有 function) */
    private static final String FUNCTION_TYPE = "function";

    /** ai4j 对话服务 */
    private final IChatService chatService;

    /** 模型名称 */
    private final String model;

    public Ai4jAgentBrain(IChatService chatService, String model, int roundLimit) {
        super(roundLimit);
        this.chatService = chatService;
        this.model = model;
    }

    /**
     * 推理阶段:单次模型调用(消息与工具描述翻译成 ai4j 的请求;passThroughToolCalls 打开,执行权归思考循环)
     */
    @Override
    protected KeyValue<LlmMessage, LlmUsage> reason(List<LlmMessage> messages, Collection<ToolInvoker> tools) {
        ArrayList<ChatMessage> prompts = new ArrayList<>(messages.size());
        for (LlmMessage message : messages) {
            switch (message.getRole()) {
                case SYSTEM: {
                    prompts.add(ChatMessage.withSystem(toContentText(message.getText())));
                    break;
                }
                case USER: {
                    prompts.add(toUserPrompt(message));
                    break;
                }
                case ASSISTANT: {
                    prompts.add(toAssistantPrompt(message));
                    break;
                }
                case TOOL: {
                    prompts.add(ChatMessage.withTool(toContentText(message.getText()), message.getToolId()));
                }
            }
        }
        // ai4j 收到工具调用后默认自己执行(走它自己的 ToolUtil),本项目工具只认识 ToolInvoker,所以打开透传交回思考循环
        ChatCompletion request = ChatCompletion.builder().model(this.model).messages(prompts).tools(toTools(tools)).passThroughToolCalls(true).build();
        ChatCompletionResponse response;
        try {
            response = this.chatService.chatCompletion(request);
        } catch (Exception exception) {
            if (logger.isErrorEnabled()) {
                logger.error(StringUtility.format("LLM调用异常:{}", exception.getMessage()));
            }
            throw new RuntimeException(exception);
        }
        return toReply(response);
    }

    /**
     * 用户消息翻译(有内容块时用多模态形态:先文本,再逐个内容块)
     */
    private static ChatMessage toUserPrompt(LlmMessage message) {
        ArrayList<LlmContentBlock> blocks = message.getContentBlocks();
        if (blocks == null || blocks.isEmpty()) {
            return ChatMessage.withUser(toContentText(message.getText()));
        }
        ArrayList<MultiModal> modals = new ArrayList<>(blocks.size() + 1);
        if (!StringUtility.isBlank(message.getText())) {
            modals.add(MultiModal.builder().type(MultiModal.Type.TEXT.getType()).text(message.getText()).build());
        }
        for (LlmContentBlock block : blocks) {
            switch (block.getType()) {
                case Image: {
                    modals.add(MultiModal.builder().type(MultiModal.Type.IMAGE_URL.getType()).imageUrl(new MultiModal.ImageUrl(block.getContent())).build());
                    break;
                }
                case Video: {
                    modals.add(MultiModal.builder().type(MultiModal.Type.VIDEO_URL.getType()).videoUrl(new MultiModal.VideoUrl(block.getContent())).build());
                    break;
                }
                case Text: {
                    modals.add(MultiModal.builder().type(MultiModal.Type.TEXT.getType()).text(block.getContent()).build());
                    break;
                }
                default: {
                    // ai4j 的多模态内容只有文本、图片、视频三种,音频等内容块发不出去:抛出来,不悄悄丢掉
                    throw new UnsupportedOperationException(StringUtility.format("ai4j不支持{}类型的内容块,请改用其它大脑实现或去掉该内容块。", block.getType()));
                }
            }
        }
        return ChatMessage.builder().role(ChatMessageType.USER.getRole()).content(Content.ofMultiModals(modals)).build();
    }

    /**
     * 助手消息翻译(工具调用的类型固定为 function,参数原文回放)
     */
    private static ChatMessage toAssistantPrompt(LlmMessage message) {
        ArrayList<LlmToolCall> calls = message.getToolCalls();
        ArrayList<ToolCall> toolCalls = null;
        if (calls != null && !calls.isEmpty()) {
            toolCalls = new ArrayList<>(calls.size());
            for (LlmToolCall call : calls) {
                toolCalls.add(new ToolCall(call.getId(), FUNCTION_TYPE, new ToolCall.Function(call.getName(), call.getArguments())));
            }
        }
        return ChatMessage.withAssistant(toContentText(message.getText()), toolCalls);
    }

    /**
     * 消息文本兜底:ai4j 的 Content 不接受 null 文本(text 为 null 且没有多模态内容时,序列化抛 Invalid content state),
     * 所以统一按空串发送,四种角色下都是合法取值
     */
    private static String toContentText(String text) {
        return text == null ? StringUtility.EMPTY : text;
    }

    /**
     * 工具集翻译(没有工具时不带 tools 字段;入参 Schema 的携带方式见 {@link SchemaParameter})
     */
    private static List<Tool> toTools(Collection<ToolInvoker> tools) {
        if (tools.isEmpty()) {
            return null;
        }
        ArrayList<Tool> definitions = new ArrayList<>(tools.size());
        for (ToolInvoker invoker : tools) {
            ObjectNode schema = (ObjectNode) JsonUtility.string2Json(invoker.getInputSchema());
            definitions.add(new Tool(FUNCTION_TYPE, new Tool.Function(invoker.getName(), invoker.getDescription(), new SchemaParameter(schema))));
        }
        return definitions;
    }

    /**
     * 响应翻译(取第 0 个候选;没有候选时抛出,不把空消息当成回复)
     */
    private static KeyValue<LlmMessage, LlmUsage> toReply(ChatCompletionResponse response) {
        List<Choice> choices = response == null ? null : response.getChoices();
        if (choices == null || choices.isEmpty() || choices.get(0).getMessage() == null) {
            throw new IllegalStateException("LLM响应里没有候选回复(choice),请检查模型名称与服务配置。");
        }
        ChatMessage assistant = choices.get(0).getMessage();
        List<ToolCall> calls = assistant.getToolCalls();
        ArrayList<LlmToolCall> toolCalls = null;
        if (calls != null && !calls.isEmpty()) {
            toolCalls = new ArrayList<>(calls.size());
            for (ToolCall toolCall : calls) {
                toolCalls.add(new LlmToolCall(toolCall.getId(), toolCall.getFunction().getName(), toolCall.getFunction().getArguments()));
            }
        }
        Content content = assistant.getContent();
        return new KeyValue<>(LlmMessage.ofAssistant(content == null ? null : content.getText(), null, toolCalls), toUsage(response.getUsage()));
    }

    /**
     * 用量翻译(服务方没有返回用量时为 null;返回了用量但没有缓存明细时,缓存命中总量为 0)
     */
    private static LlmUsage toUsage(Usage usage) {
        if (usage == null) {
            return null;
        }
        Long cachedTokens = usage.getCachedTokens();
        return LlmUsage.of(usage.getTotalTokens(), usage.getPromptTokens(), usage.getCompletionTokens(), cachedTokens == null ? 0L : cachedTokens);
    }

    /**
     * 取节点里的文本(没有这个键时为 null)
     */
    private static String text(ObjectNode schema, String key) {
        JsonNode value = schema.get(key);
        return value == null ? null : value.asText();
    }

    /**
     * 取节点里的字符串数组(没有这个键时为 null)
     */
    private static List<String> strings(JsonNode array) {
        if (array == null) {
            return null;
        }
        ArrayList<String> values = new ArrayList<>(array.size());
        for (JsonNode value : array) {
            values.add(value.asText());
        }
        return values;
    }

    /**
     * 取出 Schema 节点里不由强类型字段承载的键(保持原顺序;值转成普通集合)
     */
    private static Map<String, Object> toRemainder(ObjectNode schema, String... typedKeys) {
        List<String> keys = Arrays.asList(typedKeys);
        LinkedHashMap<String, Object> remainder = new LinkedHashMap<>();
        for (Iterator<Entry<String, JsonNode>> fields = schema.fields(); fields.hasNext();) {
            Entry<String, JsonNode> field = fields.next();
            if (!keys.contains(field.getKey())) {
                remainder.put(field.getKey(), JsonUtility.convert(field.getValue(), Object.class));
            }
        }
        return remainder;
    }

    /**
     * 原样携带入参 Schema 的参数定义(类型化字段 + 只在序列化时补回的剩余键)
     *
     * <pre>
     * ai4j 的 Tool.Function.Parameter 是强类型,装不下 inputSchema 里的东西:数组型 Schema 只剩 type,
     * 顶层的 description 和嵌套对象的属性定义会丢,带 additionalProperties 的连转换都会失败。
     * 所以类型化字段只承载它装得下的键,其余的键原样留在 rest 里,由 any-getter 在序列化时补回。
     * ai4j 的各个对话服务用三种方式序列化请求:Jackson(OpenAi、GLM、Anthropic 等)和 fastjson2(Ollama)都认 any-getter,
     * 输出与 inputSchema 原文一致;Gson(DashScope)只认字段,得到类型化视图,rest 标成 transient 就不会混进输出。
     * rest 的值必须是普通集合:fastjson2 和 Gson 都不认识 Jackson 的节点,会把节点当成普通对象输出。
     * </pre>
     *
     * @author Birdy
     *
     */
    private static class SchemaParameter extends Tool.Function.Parameter {

        /**
         * 强类型字段装不下的键(序列化时经 {@link #getRemainder()} 补回)
         *
         * <pre>
         * transient 是为了不进入 Gson 的输出;字段名不与 getRemainder() 同名也是有意的:fastjson2 会把 transient 字段
         * 和与它同名的 getter 一起忽略,同名的话 any-getter 在它那里就不生效了。
         * </pre>
         */
        private final transient Map<String, Object> rest;

        SchemaParameter(ObjectNode schema) {
            this.setType(text(schema, "type"));
            this.setRequired(strings(schema.get("required")));
            JsonNode properties = schema.get("properties");
            if (properties != null) {
                LinkedHashMap<String, Tool.Function.Property> typed = new LinkedHashMap<>();
                for (Iterator<Entry<String, JsonNode>> fields = properties.fields(); fields.hasNext();) {
                    Entry<String, JsonNode> field = fields.next();
                    typed.put(field.getKey(), new SchemaProperty((ObjectNode) field.getValue()));
                }
                this.setProperties(typed);
            }
            this.rest = toRemainder(schema, "type", "properties", "required");
        }

        /**
         * 序列化时补回强类型字段装不下的键(方法名要带 get 前缀:fastjson2 只认这种写法的 any-getter)
         */
        @JsonAnyGetter
        public Map<String, Object> getRemainder() {
            return this.rest;
        }

    }

    /**
     * 原样携带入参 Schema 的一个属性(做法同 {@link SchemaParameter}:类型化字段 + 只在序列化时补回的剩余键)
     *
     * @author Birdy
     *
     */
    private static class SchemaProperty extends Tool.Function.Property {

        /** 强类型字段装不下的键(序列化时经 {@link #getRemainder()} 补回;字段 transient、不与 getter 同名的原因见 SchemaParameter) */
        private final transient Map<String, Object> rest;

        SchemaProperty(ObjectNode schema) {
            this.setType(text(schema, "type"));
            this.setDescription(text(schema, "description"));
            this.setEnumValues(strings(schema.get("enum")));
            JsonNode items = schema.get("items");
            if (items != null) {
                this.setItems(new SchemaProperty((ObjectNode) items));
            }
            this.rest = toRemainder(schema, "type", "description", "enum", "items");
        }

        /**
         * 序列化时补回强类型字段装不下的键(方法名要带 get 前缀:fastjson2 只认这种写法的 any-getter)
         */
        @JsonAnyGetter
        public Map<String, Object> getRemainder() {
            return this.rest;
        }

    }

}
