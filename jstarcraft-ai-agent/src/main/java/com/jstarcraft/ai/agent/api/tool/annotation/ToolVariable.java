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
 * name 必填:它是对模型广播的入参名,属于工具契约,显式写明后不随 Java 参数名/字段名的改动而变,
 * 也不依赖 -parameters 编译标志;name 为空的在构建 ToolInvoker 时失败,不回退 Java 参数名/字段名。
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

    /** 变量名称(必填;对模型广播的入参名) */
    String name();

    /** 变量描述 */
    String description();

    /** 是否必填(缺省可选;仅每次调用都必须提供的参数显式标 true) */
    boolean required() default false;

}
