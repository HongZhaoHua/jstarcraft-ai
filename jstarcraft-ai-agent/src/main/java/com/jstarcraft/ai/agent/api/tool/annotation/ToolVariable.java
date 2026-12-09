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
 * name 缺省回退 Java 参数名/字段名【需 -parameters 编译标志(Eclipse 为"Store information about method parameters");
 * 编译产物缺参数名元数据时,参数级变量在构建期失败,不会静默退化成 argN 入参】。
 * required 缺省 false:模型对"必填"参数必须给出取值,可选的筛选条件一旦标成必填,模型只能编造取值
 * (如位置标识给字面量 "null"),所以仅对每次调用都必须提供的参数显式标 true。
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

    /** 是否必填(缺省可选;仅每次调用都必须提供的参数显式标 true) */
    boolean required() default false;

}
