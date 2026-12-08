/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.jstarcraft.core.utility.StringUtility
 *  org.noear.solon.ai.chat.ChatModel
 *  org.noear.solon.ai.chat.ChatRequestDesc
 *  org.noear.solon.ai.chat.ChatResponse
 *  org.noear.solon.ai.chat.content.AudioBlock
 *  org.noear.solon.ai.chat.content.ContentBlock
 *  org.noear.solon.ai.chat.content.Contents
 *  org.noear.solon.ai.chat.content.ImageBlock
 *  org.noear.solon.ai.chat.content.VideoBlock
 *  org.noear.solon.ai.chat.message.AssistantMessage
 *  org.noear.solon.ai.chat.message.SystemMessage
 *  org.noear.solon.ai.chat.message.ToolMessage
 *  org.noear.solon.ai.chat.message.UserMessage
 *  org.noear.solon.ai.chat.tool.FunctionTool
 *  org.noear.solon.ai.chat.tool.FunctionToolDesc
 *  org.noear.solon.ai.chat.tool.ToolCall
 *  org.noear.solon.ai.chat.tool.ToolResult
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.jstarcraft.ai.agent.solon;

import com.jstarcraft.ai.agent.api.LlmGateway;
import com.jstarcraft.ai.agent.api.message.LlmContentBlock;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.message.LlmToolCall;
import com.jstarcraft.ai.agent.tool.ToolInvoker;
import com.jstarcraft.core.utility.StringUtility;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.noear.solon.ai.chat.ChatModel;
import org.noear.solon.ai.chat.ChatRequestDesc;
import org.noear.solon.ai.chat.ChatResponse;
import org.noear.solon.ai.chat.content.AudioBlock;
import org.noear.solon.ai.chat.content.ContentBlock;
import org.noear.solon.ai.chat.content.Contents;
import org.noear.solon.ai.chat.content.ImageBlock;
import org.noear.solon.ai.chat.content.VideoBlock;
import org.noear.solon.ai.chat.message.AssistantMessage;
import org.noear.solon.ai.chat.message.SystemMessage;
import org.noear.solon.ai.chat.message.ToolMessage;
import org.noear.solon.ai.chat.message.UserMessage;
import org.noear.solon.ai.chat.tool.FunctionTool;
import org.noear.solon.ai.chat.tool.FunctionToolDesc;
import org.noear.solon.ai.chat.tool.ToolCall;
import org.noear.solon.ai.chat.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SolonLlmGateway
implements LlmGateway {
    private static final Logger logger = LoggerFactory.getLogger(SolonLlmGateway.class);
    private final ChatModel chatModel;

    public SolonLlmGateway(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public LlmMessage call(List<LlmMessage> messages, Collection<ToolInvoker> tools) {
        ChatResponse response;
        ArrayList<Object> prompts = new ArrayList<Object>(messages.size());
        for (LlmMessage message : messages) {
            switch (message.getRole()) {
                case SYSTEM: {
                    prompts.add(new SystemMessage(message.getText()));
                    break;
                }
                case USER: {
                    if (message.getContentBlocks() != null && !message.getContentBlocks().isEmpty()) {
                        Contents contents = new Contents();
                        if (!StringUtility.isBlank((CharSequence)message.getText())) {
                            contents.addText(message.getText());
                        }
                        for (LlmContentBlock block : message.getContentBlocks()) {
                            switch (block.getType()) {
                                case Image: {
                                    contents.addBlock((ContentBlock)ImageBlock.ofUrl((String)block.getContent()));
                                    break;
                                }
                                case Video: {
                                    contents.addBlock((ContentBlock)VideoBlock.ofUrl((String)block.getContent()));
                                    break;
                                }
                                case Audio: {
                                    contents.addBlock((ContentBlock)AudioBlock.ofUrl((String)block.getContent()));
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
                        toolCalls = new ArrayList<ToolCall>(message.getToolCalls().size());
                        for (LlmToolCall data : message.getToolCalls()) {
                            toolCalls.add(new ToolCall(null, data.getId(), data.getName(), data.getArguments(), null));
                        }
                    }
                    prompts.add(new AssistantMessage(message.getText(), null, toolCalls, null));
                    break;
                }
                case TOOL: {
                    prompts.add(new ToolMessage(ToolResult.success((String)message.getText()), null, message.getToolId(), false));
                }
            }
        }
        ChatRequestDesc request = this.chatModel.prompt(prompts).options(options -> {
            options.autoToolCall(false);
            for (ToolInvoker invoker : tools) {
                options.toolAdd(new FunctionTool[]{new FunctionToolDesc(invoker.getName()).description(invoker.getDescription()).inputSchema(invoker.getInputSchema())});
            }
        });
        try {
            response = request.call();
        }
        catch (Exception exception) {
            if (logger.isErrorEnabled()) {
                logger.error(StringUtility.format((String)"LLM\u8c03\u7528\u5f02\u5e38:{}", (Object[])new Object[]{exception.getMessage()}));
            }
            throw new RuntimeException(exception);
        }
        if (response.getError() != null) {
            throw response.getError();
        }
        AssistantMessage assistant = response.getMessage();
        ArrayList<LlmToolCall> toolCalls = null;
        if (assistant.isToolCalls() && assistant.getToolCalls() != null && !assistant.getToolCalls().isEmpty()) {
            toolCalls = new ArrayList<LlmToolCall>(assistant.getToolCalls().size());
            for (ToolCall toolCall : assistant.getToolCalls()) {
                toolCalls.add(new LlmToolCall(toolCall.getId(), toolCall.getName(), toolCall.getArgumentsStr()));
            }
        }
        return LlmMessage.ofAssistant(assistant.getText(), null, toolCalls);
    }
}

