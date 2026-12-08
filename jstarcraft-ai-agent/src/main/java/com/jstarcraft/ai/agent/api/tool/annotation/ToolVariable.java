package com.jstarcraft.ai.agent.api.tool.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 双侧 schema 变量:参数上 = inputSchema 变量(模型填);载荷 DTO 字段上 = outputSchema 变量(工具返回)
 *
 * <pre>
 * name 缺省回退 Java 参数名/字段名【需 -parameters 编译标志】。
 * </pre>
 *
 * @author Birdy
 *
 */
@Documented
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface ToolVariable {

    /** 变量名称(缺省回退 Java 参数名/字段名) */
    String name() default "";

    /** 变量描述 */
    String description();

    /** 是否必填 */
    boolean required() default true;

}
