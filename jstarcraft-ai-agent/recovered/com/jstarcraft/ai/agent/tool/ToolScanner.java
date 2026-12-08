/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.jstarcraft.core.utility.StringUtility
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.util.ClassUtils
 */
package com.jstarcraft.ai.agent.tool;

import com.jstarcraft.ai.agent.api.annotation.ToolCommand;
import com.jstarcraft.ai.agent.tool.ToolInvoker;
import com.jstarcraft.core.utility.StringUtility;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.ClassUtils;

public class ToolScanner {
    private static final Logger logger = LoggerFactory.getLogger(ToolScanner.class);
    private final Map<String, ToolInvoker> invokers = new LinkedHashMap<String, ToolInvoker>();

    public ToolScanner(Collection<Object> modules) {
        for (Object module : modules) {
            Class scanClass = ClassUtils.getUserClass((Object)module);
            int before = this.invokers.size();
            for (Method method : scanClass.getDeclaredMethods()) {
                ToolInvoker invoker;
                ToolInvoker previous;
                if (method.getAnnotation(ToolCommand.class) == null || (previous = this.invokers.put((invoker = ToolInvoker.valueOf(module, method)).getName(), invoker)) == null || !logger.isWarnEnabled()) continue;
                logger.warn(StringUtility.format((String)"\u5de5\u5177{}\u91cd\u540d,\u540e\u8005\u8986\u76d6\u524d\u8005", (Object[])new Object[]{invoker.getName()}));
            }
            if (this.invokers.size() != before) continue;
            throw new IllegalStateException(StringUtility.format((String)"\u5de5\u5177\u6a21\u5757{}\u672a\u626b\u63cf\u5230\u4efb\u4f55@ToolCommand\u65b9\u6cd5,\u626b\u63cf\u5931\u8d25\u3002\u5e38\u89c1\u6839\u56e0:JDK\u52a8\u6001\u4ee3\u7406\u4e0d\u53d7\u652f\u6301,\u987bproxyTargetClass=true(CGLIB)\u3002", (Object[])new Object[]{scanClass.getName()}));
        }
        if (logger.isInfoEnabled()) {
            logger.info(StringUtility.format((String)"ToolScanner \u7d22\u5f15\u6784\u5efa\u5b8c\u6210: {} \u4e2a\u5de5\u5177\u547d\u4ee4", (Object[])new Object[]{this.invokers.size()}));
        }
    }

    public Map<String, ToolInvoker> getTools(String ... names) {
        LinkedHashMap<String, ToolInvoker> tools = new LinkedHashMap<String, ToolInvoker>();
        for (String name : names) {
            ToolInvoker invoker = this.invokers.get(name);
            if (invoker == null) continue;
            tools.put(name, invoker);
        }
        return tools;
    }
}

