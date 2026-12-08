package com.jstarcraft.ai.agent.api.tool.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记工具命令（方法级）：工具调用循环中 LLM 可调用的最小能力单元
 *
 * <pre>
 * name 缺省取方法名；description 必填——模型选择工具的首要信号。
 * 结果序列化固定为 JSON(JsonUtility),与 load_skill 等元工具一致。
 * </pre>
 *
 * @author Birdy
 *
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ToolCommand {

    /** 工具名称（缺省取方法名） */
    String name() default "";

    /** 工具描述 */
    String description();

}
