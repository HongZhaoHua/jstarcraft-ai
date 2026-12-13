package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.hamcrest.CoreMatchers;
import org.junit.Assert;
import org.junit.Test;
import org.springframework.asm.AnnotationVisitor;
import org.springframework.asm.ClassWriter;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.cglib.proxy.Enhancer;
import org.springframework.cglib.proxy.MethodInterceptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.json.JsonUtility;

/**
 * {@link ToolInvoker} 单元测试(Schema 推导、参数绑定、缺席字面量归一、构建期校验、没有模型变量的工具与扫描)
 *
 * @author Birdy
 *
 */
public class ToolInvokerTestCase {

    private ToolInvoker createItemInvoker(MockToolModule module) throws NoSuchMethodException {
        Method method = MockToolModule.class.getDeclaredMethod("createItem", MockToolModule.Payload.class);
        return ToolInvoker.valueOf(module, method);
    }

    private ToolInvoker createQueryInvoker() throws NoSuchMethodException {
        Method method = MockToolModule.class.getDeclaredMethod("findThings", AgentMemory.class, String.class, Long.class, String.class, MockToolModule.Order.class);
        return ToolInvoker.valueOf(new MockToolModule(), method);
    }

    /**
     * 生成上下文(记忆文本取自 prompt,工具可以从注入的记忆里读到它)
     */
    private AgentContext<AgentMemory> createContext(String prompt) {
        AgentMemory memory = () -> prompt;
        return new AgentContext<>(null, memory, Collections.emptyList(), Collections.emptyList());
    }

    /**
     * 生成 CGLIB 代理(覆写方法不带原注解,等价 Spring proxyTargetClass=true 的产物)
     */
    private MockToolModule createCglibProxy(MockToolModule target, AtomicInteger counter) {
        Enhancer enhancer = new Enhancer();
        enhancer.setSuperclass(MockToolModule.class);
        enhancer.setCallback((MethodInterceptor) (obj, method, args, proxy) -> {
            counter.incrementAndGet();
            return proxy.invoke(target, args);
        });
        return (MockToolModule) enhancer.create();
    }

    @Test
    public void testSchema() throws NoSuchMethodException {
        ToolInvoker item = createItemInvoker(new MockToolModule());
        JsonNode schema = JsonUtility.string2Json(item.getInputSchema());
        JsonNode properties = schema.get("properties");
        ArrayList<String> fields = new ArrayList<>();
        Iterator<String> names = properties.fieldNames();
        while (names.hasNext()) {
            fields.add(names.next());
        }
        Assert.assertThat("嵌套模式:字段级 @ToolVariable 应递归进入 Schema", fields, CoreMatchers.equalTo(Arrays.asList("name", "stock", "tags", "aliases")));
        Assert.assertThat("嵌套模式:集合字段应推导成数组", properties.get("tags").get("type").asText(), CoreMatchers.equalTo("array"));
        Assert.assertThat("嵌套模式:集合字段应推导出元素类型", properties.get("tags").get("items").get("type").asText(), CoreMatchers.equalTo("integer"));
        Assert.assertFalse("嵌套模式的载荷 Schema 直接作为 inputSchema,不应包载荷参数名外壳", schema.has("item") || properties.has("item"));
        Assert.assertThat("载荷参数名应取首 LLM 变量", item.getArgumentName(), CoreMatchers.equalTo("item"));
        Assert.assertThat("outputSchema 应按方法返回类型推导", JsonUtility.string2Json(item.getOutputSchema()).get("type").asText(), CoreMatchers.equalTo("string"));

        JsonNode query = JsonUtility.string2Json(createQueryInvoker().getInputSchema());
        Assert.assertThat("扁平模式:参数缺省应为可选,只有显式标 required 的参数才必填", query.get("required"), CoreMatchers.equalTo(JsonUtility.string2Json("[\"spaceId\"]")));
        Assert.assertThat("扁平模式:枚举入参应推导成 string 并列出可选值", query.get("properties").get("order"), CoreMatchers.equalTo(JsonUtility.string2Json("{\"type\":\"string\",\"description\":\"排序方向\",\"enum\":[\"ASC\",\"DESC\"]}")));
    }

    @Test
    public void testExecute() throws NoSuchMethodException {
        ToolInvoker query = createQueryInvoker();
        AgentContext<AgentMemory> context = createContext("1");

        HashMap<String, Object> arguments = query.parse("{\"spaceId\":\"2341871806232675921\",\"order\":\"ASC\",\"extra\":5}");
        Assert.assertThat("扁平数值参数应在 parse 阶段转成声明类型", arguments.get("spaceId"), CoreMatchers.equalTo(Long.valueOf(2341871806232675921L)));
        Assert.assertThat("扁平枚举参数应在 parse 阶段转成枚举", arguments.get("order"), CoreMatchers.equalTo(MockToolModule.Order.ASC));
        Assert.assertFalse("未提供的可选参数不应出现在解析结果里", arguments.containsKey("query"));
        Assert.assertThat("没有对应变量的键应原样保留", arguments.get("extra"), CoreMatchers.equalTo(5));

        Assert.assertThat("未提及的可选参数应绑定为 null", query.execute(context, "call_1", "{\"spaceId\":1}").getText(), CoreMatchers.equalTo("query=null,spaceId=1,positionId=null,order=null"));
        Assert.assertThat("与上下文注入参数同名的键不应参与转换", query.execute(context, "call_2", "{\"spaceId\":1,\"memory\":\"x\"}").getText(), CoreMatchers.equalTo("query=null,spaceId=1,positionId=null,order=null"));
        Assert.assertThat("正常取值不得被归一", query.execute(context, "call_3", "{\"spaceId\":1,\"query\":\"nullable\",\"positionId\":\"1_25_25\",\"order\":\"DESC\"}").getText(), CoreMatchers.equalTo("query=nullable,spaceId=1,positionId=1_25_25,order=DESC"));

        String rejected = query.execute(context, "call_4", "{\"spaceId\":\"abc\"}").getText();
        Assert.assertTrue("非法取值应回给模型而不是向外抛出:" + rejected, rejected.contains("abc"));

        MockToolModule module = new MockToolModule();
        ToolInvoker item = createItemInvoker(module);
        Assert.assertThat("嵌套载荷绑定后工具的返回", item.execute(context, "call_5", "{\"name\":\"牛奶\",\"stock\":3,\"tags\":[1,2]}").getText(), CoreMatchers.equalTo("created"));
        MockToolModule.Payload captured = module.getCaptured();
        Assert.assertNotNull("载荷未绑定", captured);
        Assert.assertThat("name 未绑定", captured.name, CoreMatchers.equalTo("牛奶"));
        Assert.assertThat("stock 未绑定", captured.stock, CoreMatchers.equalTo(3));
        Assert.assertThat("tags 未绑定", captured.tags, CoreMatchers.equalTo(Arrays.asList(1L, 2L)));

        // 枚举入参不做特殊处理:空白不当成缺席,非法取值也不给纠正指引,一律让工具调用失败(工具方法不执行,也就不会回显入参)
        String blank = query.execute(context, "call_6", "{\"spaceId\":1,\"order\":\"  \"}").getText();
        String invalid = query.execute(context, "call_7", "{\"spaceId\":1,\"order\":\"by_time\"}").getText();
        Assert.assertFalse("空白枚举入参应让工具调用失败:" + blank, blank.contains("spaceId="));
        Assert.assertFalse("非法枚举取值应让工具调用失败:" + invalid, invalid.contains("spaceId="));
    }

    @Test
    public void testAbsentLiteral() throws NoSuchMethodException {
        ToolInvoker query = createQueryInvoker();
        AgentContext<AgentMemory> context = createContext("1");

        Assert.assertThat("扁平字符串型参数的缺席字面量未归一", query.execute(context, "call_1", "{\"spaceId\":\"2341871806232675921\",\"query\":\"null\",\"positionId\":\" NULL \",\"order\":\"undefined\"}").getText(), CoreMatchers.equalTo("query=null,spaceId=2341871806232675921,positionId=null,order=null"));

        MockToolModule module = new MockToolModule();
        ToolInvoker item = createItemInvoker(module);
        Assert.assertThat("嵌套字符串字段的缺席字面量未归一", item.execute(context, "call_2", "{\"name\":\"null\",\"stock\":\"undefined\",\"tags\":\" NULL \"}").getText(), CoreMatchers.equalTo("created"));
        MockToolModule.Payload captured = module.getCaptured();
        Assert.assertNotNull("载荷未绑定", captured);
        Assert.assertNull("嵌套字符串字段的 null 字面量未归一", captured.name);
        Assert.assertNull("嵌套数值字段的 undefined 字面量未归一", captured.stock);
        Assert.assertNull("嵌套集合字段的 null 字面量未归一", captured.tags);

        Assert.assertThat("嵌套集合字段的缺席字面量元素未归一", item.execute(context, "call_3", "{\"tags\":[1,\"null\",\" NULL \",\"undefined\"],\"aliases\":[\"Null\",\"牛奶\",\"nullable\"]}").getText(), CoreMatchers.equalTo("created"));
        captured = module.getCaptured();
        Assert.assertThat("数值数组的缺席字面量元素未归一", captured.tags, CoreMatchers.equalTo(Arrays.asList(1L, null, null, null)));
        Assert.assertThat("字符串数组的缺席字面量元素未归一", captured.aliases, CoreMatchers.equalTo(Arrays.asList(null, "牛奶", "nullable")));

        ToolInvoker aliases = ToolInvoker.valueOf(module, MockToolModule.class.getDeclaredMethod("findItemByAliases", List.class));
        JsonNode root = JsonUtility.string2Json(aliases.execute(context, "call_4", "[\"undefined\",\"牛奶\"]").getText());
        Assert.assertTrue("根级数组载荷的缺席字面量元素未归一", root.get(0).isNull());
        Assert.assertThat(root.get(1).asText(), CoreMatchers.equalTo("牛奶"));
    }

    @Test
    public void testBuildFailure() throws Exception {
        // 参数重名:参数按名索引,重名会让后一个覆盖前一个
        Object duplicate = new Object() {

            @ToolCommand(description = "重名变量")
            public String duplicateNames(@ToolVariable(name = "keyword", description = "关键词") String first, @ToolVariable(name = "keyword", description = "关键词") String second) {
                return first + second;
            }

        };
        assertBuildFailure(duplicate, duplicate.getClass().getDeclaredMethod("duplicateNames", String.class, String.class), "参数重名时应构建期失败,而不是静默丢掉一个参数", "keyword");

        // name 必填只管到编译期:写成空白串的得在构建期拦下,不回退 Java 参数名
        Object blankParameter = new Object() {

            @ToolCommand(description = "空名变量")
            public String blankName(@ToolVariable(name = "", description = "内容") String message) {
                return message;
            }

        };
        assertBuildFailure(blankParameter, blankParameter.getClass().getDeclaredMethod("blankName", String.class), "name 为空时应构建期失败,而不是回退成 Java 参数名", "blankName");

        // 载荷字段同理:不回退成 Java 字段名
        class BlankPayload {

            @ToolVariable(name = "", description = "内容")
            public String message;

        }
        Object blankProperty = new Object() {

            @ToolCommand(description = "空名字段")
            public String blankField(@ToolVariable(name = "payload", description = "载荷") BlankPayload payload) {
                return "ok";
            }

        };
        assertBuildFailure(blankProperty, blankProperty.getClass().getDeclaredMethod("blankField", BlankPayload.class), "字段的 name 为空时应构建期失败,而不是回退成 Java 字段名", "字段message");
    }

    @Test
    public void testUnnamedParameters() throws Exception {
        // 字节码缺参数名元数据(等价于未开 -parameters 的编译产物):变量名只取 @ToolVariable 的 name,
        // 上下文注入按类型解析,构建与调用都不受影响
        BytecodeClassLoader loader = new BytecodeClassLoader(ToolInvokerTestCase.class.getClassLoader());
        Class<?> clazz = loader.define(unnamedToolBytecode());
        Method method = clazz.getMethod("echo", String.class, AgentMemory.class);
        Assert.assertFalse("测试前提失效:字节码带参数名元数据", method.getParameters()[0].isNamePresent());
        ToolInvoker invoker = ToolInvoker.valueOf(clazz.getDeclaredConstructor().newInstance(), method);
        Assert.assertTrue("变量未按显式名称进入 Schema:" + invoker.getInputSchema(), JsonUtility.string2Json(invoker.getInputSchema()).get("properties").has("message"));
        Assert.assertThat("变量应按显式名称绑定,记忆应按类型注入", invoker.execute(createContext("9527"), "call_1", "{\"message\":\"你好\"}").getText(), CoreMatchers.equalTo("echo:你好:9527"));
    }

    @Test
    public void testNoVariable() throws Exception {
        // 没有模型变量的工具:按扁平模式构建,inputSchema 是没有属性的空对象,执行时只注入上下文
        Object module = new Object() {

            @ToolCommand(description = "清点物品")
            public String countThings(AgentMemory memory) {
                return "count:" + memory.toPrompt();
            }

        };
        Method method = module.getClass().getDeclaredMethod("countThings", AgentMemory.class);
        ToolInvoker invoker = ToolInvoker.valueOf(module, method);
        Assert.assertTrue("没有模型变量的工具应按扁平模式构建", HashMap.class == invoker.getType());
        Assert.assertNull("没有模型变量的工具没有载荷参数名", invoker.getArgumentName());
        Assert.assertThat("inputSchema 应是没有属性的空对象", JsonUtility.string2Json(invoker.getInputSchema()), CoreMatchers.equalTo(JsonUtility.string2Json("{\"type\":\"object\",\"properties\":{}}")));

        AgentContext<AgentMemory> context = createContext("9527");
        Assert.assertThat("空参数应能执行,记忆按类型注入", invoker.execute(context, "call_1", "{}").getText(), CoreMatchers.equalTo("count:9527"));
        Assert.assertThat("模型没给参数文本时也应能执行", invoker.execute(context, "call_2", "").getText(), CoreMatchers.equalTo("count:9527"));
        Assert.assertThat("模型多给的键不参与绑定", invoker.execute(context, "call_3", "{\"extra\":1}").getText(), CoreMatchers.equalTo("count:9527"));
        Assert.assertThat("扫描应收集到没有模型变量的工具", ToolInvoker.scan(Collections.singletonList(module)).size(), CoreMatchers.equalTo(1));
    }

    @Test
    public void testScan() throws NoSuchMethodException {
        Map<String, ToolInvoker> tools = ToolInvoker.scan(Collections.singletonList(new MockToolModule()));

        Assert.assertThat("只收集标注了 @ToolCommand 的方法", tools.size(), CoreMatchers.equalTo(4));
        Assert.assertTrue("工具名应取注解的 name,缺省取方法名", tools.keySet().containsAll(Arrays.asList("echo", "find_things", "createItem", "findItemByAliases")));
        Assert.assertTrue("没有工具命令的对象应返回空工具集", ToolInvoker.scan(Collections.singletonList(new Object())).isEmpty());

        AtomicInteger invokeCounter = new AtomicInteger();
        MockToolModule proxied = createCglibProxy(new MockToolModule(), invokeCounter);
        Assert.assertTrue("未生成 CGLIB 代理,测试前提失效", proxied.getClass().getName().contains("$$"));
        Assert.assertNull("CGLIB 覆写的方法带上了原注解,与前提不符", proxied.getClass().getDeclaredMethod("echo", String.class, AgentMemory.class).getAnnotation(ToolCommand.class));

        tools = ToolInvoker.scan(Collections.singletonList(proxied));
        Assert.assertThat("代理壳下扫描不到 @ToolCommand 方法——目标类归一化失效", tools.size(), CoreMatchers.equalTo(4));

        String result = tools.get("echo").execute(createContext("9527"), "call_1", "{\"message\":\"你好\"}").getText();

        Assert.assertThat("调用未经过代理拦截器——事务静默失效", invokeCounter.get(), CoreMatchers.equalTo(1));
        Assert.assertThat("上下文里的记忆应按类型注入给工具", result, CoreMatchers.equalTo("echo:你好:9527"));
    }

    /**
     * 断言构建失败,且失败提示里点名了预期的内容
     */
    private static void assertBuildFailure(Object target, Method method, String expectation, String fragment) {
        try {
            ToolInvoker.valueOf(target, method);
            Assert.fail(expectation);
        } catch (IllegalStateException exception) {
            Assert.assertTrue(expectation + ":" + exception.getMessage(), exception.getMessage().contains(fragment));
        }
    }

    /**
     * 生成缺参数名元数据(无 MethodParameters 属性)的工具类字节码,等价于未开 -parameters 的编译产物:
     * 只含一个 echo(String, AgentMemory),与 MockToolModule.echo 同构(入参一个显式命名、一个靠类型注入)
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
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, "echo", "(Ljava/lang/String;Lcom/jstarcraft/ai/agent/api/AgentMemory;)Ljava/lang/String;", null, null);
        method.visitAnnotation(Type.getDescriptor(ToolCommand.class), true).visit("description", "回声");
        AnnotationVisitor variable = method.visitParameterAnnotation(0, Type.getDescriptor(ToolVariable.class), true);
        variable.visit("name", "message");
        variable.visit("description", "内容");
        variable.visitEnd();
        // return "echo:" + message + ":" + memory.toPrompt();
        method.visitCode();
        method.visitLdcInsn("echo:");
        method.visitVarInsn(Opcodes.ALOAD, 1);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        method.visitLdcInsn(":");
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        method.visitVarInsn(Opcodes.ALOAD, 2);
        method.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/jstarcraft/ai/agent/api/AgentMemory", "toPrompt", "()Ljava/lang/String;", true);
        method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        method.visitInsn(Opcodes.ARETURN);
        method.visitMaxs(2, 3);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

}
