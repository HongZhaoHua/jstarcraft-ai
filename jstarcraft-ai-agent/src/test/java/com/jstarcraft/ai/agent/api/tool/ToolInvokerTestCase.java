package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;
import org.springframework.asm.AnnotationVisitor;
import org.springframework.asm.ClassWriter;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolModule;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.json.JsonUtility;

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

        @ToolVariable(description = "物品别名列表")
        public List<String> aliases;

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

        @ToolCommand(description = "按别名查找物品")
        public List<String> findItemByAliases(@ToolVariable(description = "物品别名列表") List<String> aliases) {
            return aliases;
        }

        public FakeItemPayload getCaptured() {
            return this.captured;
        }

    }

    /** 假枚举 */
    public enum FakeOrder {

        Asc,

        Desc

    }

    /** 假查询模块(扁平模式:可选筛选条件不标必填,含枚举入参) */
    @ToolModule
    public static class FakeQueryModule {

        @ToolCommand(name = "find_things", description = "查找物品")
        public String findThings(FakeMemory memory, @ToolVariable(description = "名称关键词") String query, @ToolVariable(description = "空间标识", required = true) Long spaceId, @ToolVariable(description = "位置标识") String positionId, @ToolVariable(description = "排序方向") FakeOrder order) {
            return "query=" + query + ",spaceId=" + spaceId + ",positionId=" + positionId + ",order=" + order;
        }

    }

    private ToolInvoker createInvoker(FakeItemModule module) throws NoSuchMethodException {
        Method method = FakeItemModule.class.getDeclaredMethod("createItem", FakeMemory.class, FakeItemPayload.class);
        return ToolInvoker.valueOf(module, method);
    }

    private ToolInvoker createQueryInvoker() throws NoSuchMethodException {
        Method method = FakeQueryModule.class.getDeclaredMethod("findThings", FakeMemory.class, String.class, Long.class, String.class, FakeOrder.class);
        return ToolInvoker.valueOf(new FakeQueryModule(), method);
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

    @Test
    public void testOnlyExplicitRequiredEntersSchema() throws NoSuchMethodException {
        JsonNode required = JsonUtility.string2Json(createQueryInvoker().getInputSchema()).get("required");

        Assert.assertNotNull("显式必填参数未进Schema", required);
        Assert.assertEquals("参数缺省应为可选,只有显式标required的参数才必填", 1, required.size());
        Assert.assertEquals("spaceId", required.get(0).asText());
    }

    @Test
    public void testAbsentLiteralBindsNull() throws NoSuchMethodException {
        ToolInvoker invoker = createQueryInvoker();
        AgentContext<FakeMemory> context = createContext(1L);

        Assert.assertEquals("字符串型参数的缺席字面量未归一", "query=null,spaceId=2341871806232675921,positionId=null,order=null", invoker.execute(context, "call_1", "{\"spaceId\":\"2341871806232675921\",\"query\":\"null\",\"positionId\":\" NULL \",\"order\":\"undefined\"}").getText());
        Assert.assertEquals("未提及的可选参数应绑定为null", "query=null,spaceId=1,positionId=null,order=null", invoker.execute(context, "call_2", "{\"spaceId\":1}").getText());
        Assert.assertEquals("正常取值不得被归一", "query=nullable,spaceId=1,positionId=1_25_25,order=Desc", invoker.execute(context, "call_3", "{\"spaceId\":1,\"query\":\"nullable\",\"positionId\":\"1_25_25\",\"order\":\"Desc\"}").getText());
    }

    @Test
    public void testNestedPayloadAbsentLiteralsBindNull() throws NoSuchMethodException {
        FakeItemModule module = new FakeItemModule();
        ToolInvoker invoker = createInvoker(module);
        AgentContext<FakeMemory> context = createContext(1L);

        String result = invoker.execute(context, "call_1", "{\"name\":\"null\",\"stock\":\"undefined\",\"tags\":\" NULL \"}").getText();

        Assert.assertEquals("created", result);
        FakeItemPayload captured = module.getCaptured();
        Assert.assertNotNull("载荷未绑定", captured);
        Assert.assertNull("嵌套字符串字段的null字面量未归一", captured.name);
        Assert.assertNull("嵌套数值字段的undefined字面量未归一", captured.stock);
        Assert.assertNull("嵌套集合字段的null字面量未归一", captured.tags);
    }

    @Test
    public void testAbsentLiteralsInsideArrayBindNull() throws NoSuchMethodException {
        FakeItemModule module = new FakeItemModule();
        AgentContext<FakeMemory> context = createContext(1L);

        String result = createInvoker(module).execute(context, "call_1", "{\"tags\":[1,\"null\",\" NULL \",\"undefined\"],\"aliases\":[\"Null\",\"牛奶\",\"nullable\"]}").getText();

        Assert.assertEquals("created", result);
        FakeItemPayload captured = module.getCaptured();
        Assert.assertEquals("数值数组的缺席字面量元素未归一", Arrays.asList(1L, null, null, null), captured.tags);
        Assert.assertEquals("字符串数组的缺席字面量元素未归一", Arrays.asList(null, "牛奶", "nullable"), captured.aliases);

        ToolInvoker invoker = ToolInvoker.valueOf(module, FakeItemModule.class.getDeclaredMethod("findItemByAliases", List.class));
        JsonNode aliases = JsonUtility.string2Json(invoker.execute(context, "call_2", "[\"undefined\",\"牛奶\"]").getText());

        Assert.assertTrue("根级数组载荷的缺席字面量元素未归一", aliases.get(0).isNull());
        Assert.assertEquals("牛奶", aliases.get(1).asText());
    }

    @Test
    public void testEnumSchemaAndBinding() throws NoSuchMethodException {
        ToolInvoker invoker = createQueryInvoker();
        JsonNode orderSchema = JsonUtility.string2Json(invoker.getInputSchema()).get("properties").get("order");
        Assert.assertEquals("string", orderSchema.get("type").asText());
        Assert.assertEquals(2, orderSchema.get("enum").size());
        Assert.assertEquals("Asc", orderSchema.get("enum").get(0).asText());
        Assert.assertEquals("Desc", orderSchema.get("enum").get(1).asText());

        AgentContext<FakeMemory> context = createContext(1L);
        Assert.assertEquals("空白枚举入参应视同缺席", "query=null,spaceId=1,positionId=null,order=null", invoker.execute(context, "call_1", "{\"spaceId\":1,\"order\":\"  \"}").getText());
        Assert.assertEquals("有效枚举入参未正确绑定", "query=null,spaceId=1,positionId=null,order=Asc", invoker.execute(context, "call_2", "{\"spaceId\":1,\"order\":\"Asc\"}").getText());

        String invalid = invoker.execute(context, "call_3", "{\"spaceId\":1,\"order\":\"by_time\"}").getText();
        Assert.assertTrue("非法枚举应返回含参数名与合法值的纠正指引:" + invalid, invalid.contains("order") && invalid.contains("by_time") && invalid.contains("Asc/Desc"));
        Assert.assertFalse("错误提示不应泄漏Java类名:" + invalid, invalid.contains("com.jstarcraft"));
    }

    @Test
    public void testMissingParameterNameFailsFast() throws Exception {
        BytecodeClassLoader loader = new BytecodeClassLoader(ToolInvokerTestCase.class.getClassLoader());
        Class<?> clazz = loader.load(unnamedToolBytecode());
        Object target = clazz.getDeclaredConstructor().newInstance();

        Method implicit = clazz.getMethod("echo", String.class);
        Assert.assertFalse("测试前提失效:字节码带参数名元数据", implicit.getParameters()[0].isNamePresent());
        Assert.assertEquals("测试前提失效:入参名未退化为argN", "arg0", implicit.getParameters()[0].getName());
        try {
            ToolInvoker.valueOf(target, implicit);
            Assert.fail("缺参数名元数据时应构建期失败,而不是静默生成argN入参");
        } catch (IllegalStateException exception) {
            Assert.assertTrue("失败提示应指明修法:" + exception.getMessage(), exception.getMessage().contains("-parameters") && exception.getMessage().contains("echo"));
        }

        // 显式命名是逃逸口:同一份缺参数名元数据的字节码仍可构建
        ToolInvoker explicit = ToolInvoker.valueOf(target, clazz.getMethod("shout", String.class));
        Assert.assertTrue("显式命名的入参未进Schema:" + explicit.getInputSchema(), explicit.getInputSchema().contains("\"message\""));
        Assert.assertEquals("你好", explicit.execute(createContext(1L), "call_1", "{\"message\":\"你好\"}").getText());
    }

    /**
     * 生成缺参数名元数据(无 MethodParameters 属性)的工具类字节码,等价于未开 -parameters 的编译产物:echo 靠参数名、shout 显式命名
     */
    private static byte[] unnamedToolBytecode() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "fixture/UnnamedTool", null, "java/lang/Object", null);
        MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        unnamedCommand(writer, "echo", null);
        unnamedCommand(writer, "shout", "message");
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void unnamedCommand(ClassWriter writer, String methodName, String variableName) {
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, methodName, "(Ljava/lang/String;)Ljava/lang/String;", null, null);
        method.visitAnnotation(Type.getDescriptor(ToolCommand.class), true).visit("description", "回声");
        AnnotationVisitor variable = method.visitParameterAnnotation(0, Type.getDescriptor(ToolVariable.class), true);
        variable.visit("description", "内容");
        if (variableName != null) {
            variable.visit("name", variableName);
        }
        variable.visitEnd();
        method.visitCode();
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitInsn(Opcodes.ARETURN);
        method.visitMaxs(1, 2);
        method.visitEnd();
    }

    /** 加载动态生成的字节码(注解类经本用例的类加载器解析,与框架所见同一份) */
    private static class BytecodeClassLoader extends ClassLoader {

        BytecodeClassLoader(ClassLoader parent) {
            super(parent);
        }

        Class<?> load(byte[] bytecode) {
            return defineClass(null, bytecode, 0, bytecode.length);
        }

    }

}
