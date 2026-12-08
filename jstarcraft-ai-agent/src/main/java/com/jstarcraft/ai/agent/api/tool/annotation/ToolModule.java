package com.jstarcraft.ai.agent.api.tool.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记工具模块（类级）：一个模块包含多个工具命令，是 SkillTalent 扫描与管理的单位
 *
 * <pre>
 * 取代 solon ToolProvider 接口标记职责（框架无关版）。
 * name 缺省取类简名。
 * </pre>
 *
 * @author Birdy
 *
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ToolModule {

    /** 模块名称（缺省取类简名） */
    String name() default "";

    /** 模块描述 */
    String description() default "";

}
