package com.jstarcraft.ai.agent.api.message;

import java.util.ArrayList;

import com.jstarcraft.core.utility.StringUtility;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.ToString;

/**
 * LLM协议消息(单次请求的瞬态消息单元,支持四角色)
 *
 * <pre>
 * 构造经按角色静态工厂,工厂签名即该角色的合法字段集(SMELL-014:公开全参构造器无法保证角色-字段配对):
 * ofSystem(text) / ofUser(text, contentBlocks) / ofAssistant(text, contentBlocks, toolCalls) / ofTool(text, toolId)。
 * 读取对称约束:支持角色的字段返回实际值(null=支持但缺省),不支持角色的字段抛UnsupportedOperationException
 * (null只表示"缺省",异常表示"错用"——两者不混);getText全角色支持不设防。
 * 窗口记忆请使用WindowMessageData(com.rst.application.storage.agent.service,最小形态,随会话持久化)——本类为瞬态协议形态,不落Redis(无反序列化,无水合构造)。
 * </pre>
 *
 * @author Birdy
 *
 */
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@ToString
public class LlmMessage {

    /** 消息角色 */
    private LlmRole role;

    /** 文本内容 */
    private String text;

    /** 内容块(仅USER/ASSISTANT) */
    private ArrayList<LlmContentBlock> contentBlocks;

    /** 工具调用(仅ASSISTANT) */
    private ArrayList<LlmToolCall> toolCalls;

    /** 工具标识(仅TOOL) */
    private String toolId;

    public LlmRole getRole() {
        return role;
    }

    public String getText() {
        return text;
    }

    public ArrayList<LlmContentBlock> getContentBlocks() {
        if (role == LlmRole.SYSTEM || role == LlmRole.TOOL) {
            throw new UnsupportedOperationException(StringUtility.format("角色{}不支持contentBlocks", role));
        }
        return contentBlocks;
    }

    public ArrayList<LlmToolCall> getToolCalls() {
        if (role != LlmRole.ASSISTANT) {
            throw new UnsupportedOperationException(StringUtility.format("角色{}不支持toolCalls", role));
        }
        return toolCalls;
    }

    public String getToolId() {
        if (role != LlmRole.TOOL) {
            throw new UnsupportedOperationException(StringUtility.format("角色{}不支持toolId", role));
        }
        return toolId;
    }

    public static LlmMessage ofSystem(String prompt) {
        return new LlmMessage(LlmRole.SYSTEM, prompt, null, null, null);
    }

    public static LlmMessage ofUser(String text, ArrayList<LlmContentBlock> contentBlocks) {
        return new LlmMessage(LlmRole.USER, text, contentBlocks, null, null);
    }

    public static LlmMessage ofAssistant(String text, ArrayList<LlmContentBlock> contentBlocks, ArrayList<LlmToolCall> toolCalls) {
        return new LlmMessage(LlmRole.ASSISTANT, text, contentBlocks, toolCalls, null);
    }

    public static LlmMessage ofTool(String text, String toolId) {
        return new LlmMessage(LlmRole.TOOL, text, null, null, toolId);
    }

    public static LlmMessage ofTool(Throwable throwable, String toolId) {
        return new LlmMessage(LlmRole.TOOL, throwable.getMessage(), null, null, toolId);
    }

}
