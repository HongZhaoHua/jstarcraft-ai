package com.jstarcraft.ai.agent.solon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.noear.solon.ai.AiUsage;
import org.noear.solon.ai.chat.ChatModel;
import org.noear.solon.ai.chat.ChatRequestDesc;
import org.noear.solon.ai.chat.ChatResponse;
import org.noear.solon.ai.chat.content.AudioBlock;
import org.noear.solon.ai.chat.content.Contents;
import org.noear.solon.ai.chat.content.ImageBlock;
import org.noear.solon.ai.chat.content.VideoBlock;
import org.noear.solon.ai.chat.message.AssistantMessage;
import org.noear.solon.ai.chat.message.ChatMessage;
import org.noear.solon.ai.chat.message.SystemMessage;
import org.noear.solon.ai.chat.message.ToolMessage;
import org.noear.solon.ai.chat.message.UserMessage;
import org.noear.solon.ai.chat.tool.FunctionToolDesc;
import org.noear.solon.ai.chat.tool.ToolCall;
import org.noear.solon.ai.chat.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.jstarcraft.ai.agent.api.AbstractAgentBrain;
import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.api.message.LlmUsage;
import com.jstarcraft.ai.agent.api.tool.ToolInvoker;
import com.jstarcraft.core.utility.KeyValue;
import com.jstarcraft.core.utility.StringUtility;

/**
 * solon-ai 大脑实现(OpenAI兼容协议,可接DeepSeek/GLM/通义等;ChatModel 由 AgentConfigurer
 * 装配后构造器注入——与Spring解耦)
 *
 * <pre>
 * 思考循环由 AbstractAgentBrain 驱动:本类只做单次推理(call 原语)与消息模型翻译;
 * 工具集为本项目自有 ToolInvoker,经元数据重建 solon FunctionToolDesc 广播(autoToolCall关闭,不执行)。
 * </pre>
 *
 * @author Birdy
 *
 */
public class SolonAgentBrain extends AbstractAgentBrain {

    private static final Logger logger = LoggerFactory.getLogger(SolonAgentBrain.class);

    /** solon-ai 对话模型 */
    private final ChatModel chatModel;

    public SolonAgentBrain(ChatModel chatModel, int roundLimit) {
        super(roundLimit);
        this.chatModel = chatModel;
    }

    /**
     * 推理阶段:单次模型调用(消息与工具描述双向翻译;autoToolCall关闭,执行权归思考循环)
     */
    @Override
    protected KeyValue<LlmMessage, LlmUsage> reason(List<LlmMessage> messages, Collection<ToolInvoker> tools) {
        List<ChatMessage> prompts = new ArrayList<>(messages.size());
        for (LlmMessage message : messages) {
            switch (message.getRole()) {
            case SYSTEM: {
                prompts.add(new SystemMessage(message.getText()));
                break;
            }
            case USER: {
                if (message.getContentBlocks() != null && !message.getContentBlocks().isEmpty()) {
                    Contents contents = new Contents();
                    if (!StringUtility.isBlank(message.getText())) {
                        contents.addText(message.getText());
                    }
                    for (LlmContentBlock block : message.getContentBlocks()) {
                        switch (block.getType()) {
                        case Image: {
                            contents.addBlock(ImageBlock.ofUrl(block.getContent()));
                            break;
                        }
                        case Video: {
                            contents.addBlock(VideoBlock.ofUrl(block.getContent()));
                            break;
                        }
                        case Audio: {
                            contents.addBlock(AudioBlock.ofUrl(block.getContent()));
                            break;
                        }
                        case Text: {
                            contents.addText(block.getContent());
                        }
                        }
                    }
                    prompts.add(new UserMessage(contents));
                    break;
                }
                prompts.add(new UserMessage(new Contents(message.getText())));
                break;
            }
            case ASSISTANT: {
                ArrayList<ToolCall> toolCalls = null;
                if (message.getToolCalls() != null && !message.getToolCalls().isEmpty()) {
                    toolCalls = new ArrayList<>(message.getToolCalls().size());
                    for (LlmToolCall data : message.getToolCalls()) {
                        toolCalls.add(new ToolCall(null, data.getId(), data.getName(), data.getArguments(), null));
                    }
                }
                prompts.add(new AssistantMessage(message.getText(), null, toolCalls, null));
                break;
            }
            case TOOL: {
                prompts.add(new ToolMessage(ToolResult.success(message.getText()), null, message.getToolId(), false));
            }
            }
        }
        ChatRequestDesc request = this.chatModel.prompt(prompts).options(options -> {
            options.autoToolCall(false);
            for (ToolInvoker invoker : tools) {
                options.toolAdd(new FunctionToolDesc(invoker.getName()).description(invoker.getDescription()).inputSchema(invoker.getInputSchema()));
            }
        });
        KeyValue<LlmMessage, LlmUsage> reply;
        try {
            ChatResponse response = request.call();
            if (response.getError() != null) {
                throw response.getError();
            }
            AssistantMessage assistant = response.getMessage();
            ArrayList<LlmToolCall> toolCalls = null;
            if (assistant.isToolCalls() && assistant.getToolCalls() != null && !assistant.getToolCalls().isEmpty()) {
                toolCalls = new ArrayList<>(assistant.getToolCalls().size());
                for (ToolCall toolCall : assistant.getToolCalls()) {
                    toolCalls.add(new LlmToolCall(toolCall.getId(), toolCall.getName(), toolCall.getArgumentsStr()));
                }
            }
            reply = new KeyValue<>(LlmMessage.ofAssistant(assistant.getText(), null, toolCalls), toUsage(response.getUsage()));
        } catch (Exception exception) {
            if (logger.isErrorEnabled()) {
                logger.error(StringUtility.format("LLM调用异常:{}", exception.getMessage()));
            }
            throw new RuntimeException(exception);
        }
        return reply;
    }

    /**
     * 用量翻译(服务方没有返回用量时为 null)
     */
    private static LlmUsage toUsage(AiUsage usage) {
        if (usage == null) {
            return null;
        }
        return LlmUsage.of(usage.totalTokens(), usage.promptTokens(), usage.completionTokens(), usage.cacheReadInputTokens());
    }

}
