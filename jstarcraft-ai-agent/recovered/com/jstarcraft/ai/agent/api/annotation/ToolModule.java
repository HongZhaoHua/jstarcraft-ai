/*
 * Decompiled with CFR 0.152.
 */
package com.jstarcraft.ai.agent.api.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target(value={ElementType.TYPE})
@Retention(value=RetentionPolicy.RUNTIME)
public @interface ToolModule {
    public String name() default "";

    public String description() default "";
}

