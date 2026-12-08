package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolModule;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;

/**
 * {@link ToolInvoker} 契约测试(嵌套载荷递归 Schema 与平铺参数绑定)
 *
 * @author Birdy
 *
 */
public class ToolInvokerTestCase {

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

    /** 假载荷(嵌套 POJO) */
    public static class FakeItemPayload {

        @ToolVariable(description = "物品名称")
        public String name;

        @ToolVariable(description = "库存数量")
        public Integer stock;

        @ToolVariable(description = "类型标签标识列表")
        public List<Long> tags;

    }

    /** 假工具模块 */
    @ToolModule
    public static class FakeItemModule {

        private FakeItemPayload captured;

        @ToolCommand(description = "创建物品")
        public String createItem(FakeMemory memory, @ToolVariable(description = "物品载荷") FakeItemPayload item) {
            this.captured = item;
            Assert.assertEquals("记忆未按类型注入", 1L, memory.getUserId());
            return "created";
        }

        public FakeItemPayload getCaptured() {
            return this.captured;
        }

    }

    private ToolInvoker createInvoker(FakeItemModule module) throws NoSuchMethodException {
        Method method = FakeItemModule.class.getDeclaredMethod("createItem", FakeMemory.class, FakeItemPayload.class);
        return ToolInvoker.valueOf(module, method);
    }

    private AgentContext<FakeMemory> createContext(long userId) {
        return new AgentContext<>(null, new FakeMemory(userId), Collections.emptyList(), Collections.emptyList());
    }

    @Test
    public void testNestedPayloadSchemaRecursive() throws NoSuchMethodException {
        ToolInvoker invoker = createInvoker(new FakeItemModule());

        String schema = invoker.getInputSchema();

        Assert.assertTrue("字段级 @ToolVariable 未进 Schema:" + schema, schema.contains("\"name\""));
        Assert.assertTrue("字段级 @ToolVariable 未进 Schema:" + schema, schema.contains("\"stock\""));
        Assert.assertTrue("字段级 @ToolVariable 未进 Schema:" + schema, schema.contains("\"tags\""));
        Assert.assertTrue("集合字段未推导 items:" + schema, schema.contains("\"type\":\"array\""));
        Assert.assertFalse("嵌套模式不应包载荷参数名外壳:" + schema, schema.contains("\"item\":"));
    }

    @Test
    public void testNestedPayloadFlatArgumentsBind() throws NoSuchMethodException {
        FakeItemModule module = new FakeItemModule();
        ToolInvoker invoker = createInvoker(module);
        AgentContext<FakeMemory> context = createContext(1L);
        String arguments = "{\"name\":\"牛奶\",\"stock\":3,\"tags\":[1,2]}";

        String result = invoker.execute(context, "call_1", arguments).getText();

        Assert.assertTrue("工具结果缺失:" + result, result.contains("created"));
        FakeItemPayload captured = module.getCaptured();
        Assert.assertNotNull("载荷未绑定", captured);
        Assert.assertEquals("name未绑定", "牛奶", captured.name);
        Assert.assertEquals("stock未绑定", Integer.valueOf(3), captured.stock);
        Assert.assertEquals("tags未绑定", 2, captured.tags.size());
    }

    @Test
    public void testArgumentName() throws NoSuchMethodException {
        ToolInvoker invoker = createInvoker(new FakeItemModule());

        Assert.assertEquals("载荷参数名应取首 LLM 变量", "item", invoker.getArgumentName());
    }

    @Test
    public void testOutputSchema() throws NoSuchMethodException {
        ToolInvoker invoker = createInvoker(new FakeItemModule());

        String outputSchema = invoker.getOutputSchema().replace(" ", "");

        Assert.assertTrue("outputSchema应为string型:" + outputSchema, outputSchema.contains("\"type\":\"string\""));
    }

}
