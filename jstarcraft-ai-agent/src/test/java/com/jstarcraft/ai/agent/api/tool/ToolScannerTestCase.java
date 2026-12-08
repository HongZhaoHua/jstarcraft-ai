package com.jstarcraft.ai.agent.api.tool;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assert;
import org.junit.Test;
import org.springframework.cglib.proxy.Enhancer;
import org.springframework.cglib.proxy.MethodInterceptor;

import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolModule;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;

/**
 * {@link ToolInvoker#scan} 代理兼容契约测试(扫描走目标类,调用走代理壳)
 *
 * @author Birdy
 *
 */
public class ToolScannerTestCase {

    /** 假记忆(承载 userId) */
    public static class FakeMemory implements AgentMemory {

        private final long userId;

        public FakeMemory(long userId) {
            this.userId = userId;
        }

        public long getUserId() {
            return this.userId;
        }

        @Override
        public String toPrompt() {
            return null;
        }

    }

    /** 假工具模块 */
    @ToolModule
    public static class FakeToolModule {

        @ToolCommand(description = "回声")
        public String echo(@ToolVariable(description = "内容") String message, FakeMemory memory) {
            return "echo:" + message + ":" + memory.getUserId();
        }

    }

    /** 无工具命令的空模块 */
    @ToolModule
    public static class EmptyToolModule {

        public void withoutCommand() {
        }

    }

    /**
     * 生成 CGLIB 代理(覆写方法不带原注解,等价 Spring proxyTargetClass=true 产物)
     */
    private FakeToolModule createCglibProxy(FakeToolModule target, AtomicInteger counter) {
        Enhancer enhancer = new Enhancer();
        enhancer.setSuperclass(FakeToolModule.class);
        enhancer.setCallback((MethodInterceptor) (obj, method, args, proxy) -> {
            counter.incrementAndGet();
            return proxy.invoke(target, args);
        });
        return (FakeToolModule) enhancer.create();
    }

    @Test
    public void testScanProxiedModuleAndInvokeThroughProxy() {
        AtomicInteger invokeCounter = new AtomicInteger();
        FakeToolModule proxied = createCglibProxy(new FakeToolModule(), invokeCounter);
        Assert.assertTrue("未生成CGLIB代理,测试前提失效", proxied.getClass().getName().contains("$$"));
        Assert.assertNull("CGLIB覆写方法带注解了,与前提不符", proxied.getClass().getDeclaredMethods()[0].getAnnotation(ToolCommand.class));

        Map<String, ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(proxied));
        Assert.assertEquals("代理壳下扫描不到@ToolCommand方法——目标类归一化失效", 1, tools.size());

        AgentContext<FakeMemory> context = new AgentContext<>(null, new FakeMemory(9527L), Collections.emptyList(), tools.values());
        String result = tools.get("echo").execute(context, "call_1", "{\"message\":\"你好\"}").getText();

        Assert.assertEquals("调用未经过代理拦截器——事务静默失效", 1, invokeCounter.get());
        Assert.assertTrue("结果错误:" + result, result.contains("echo:你好:9527"));
    }

    @Test
    public void testScanPlainModule() {
        Map<String, ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(new FakeToolModule()));

        Assert.assertEquals("非代理模块扫描回归失败", 1, tools.size());
    }

    @Test
    public void testEmptyModule() {
        Map<String, ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(new EmptyToolModule()));

        Assert.assertTrue("空模块应返回空工具集", tools.isEmpty());
    }

}
