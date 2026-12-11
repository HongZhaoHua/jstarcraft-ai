package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Map.Entry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.util.ClassUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jstarcraft.ai.agent.api.AgentContext;
import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.message.LlmMessage;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.json.JsonUtility;
import com.jstarcraft.core.common.reflection.TypeUtility;
import com.jstarcraft.core.utility.ClassUtility;
import com.jstarcraft.core.utility.StringUtility;

/**
 * 工具调用器（具体类）：元数据 + 执行 handler
 *
 * <pre>
 * 自持构建（§9-追记十二，SMELL-012/018）：valueOf(target, method) 反射 @ToolCommand 方法,
 * 契约知识内聚于 ToolParameter(参数绑定元数据+自身行为:简单类型判定/Schema property/值转换)与
 * 宿主方法(绑定分析/inputSchema 递归推导/扁平嵌套模式判定/运行时绑定),宿主只编排;
 * 构造器私有，构建工厂唯一出口。
 * 参数契约双件套：inputSchema 给 LLM 广播参数契约（递归推导:标量→类型;枚举→string+值;
 *   POJO→properties 按字段 @ToolVariable;集合→items;Map→object+additionalProperties;深度上限 2）,
 *   type 给 JsonUtility 解析 LLM 参数——
 *   扁平模式（原始多参） type=HashMap<String,Object>，LLM参数即键值对，parse 再按键名对应的变量把值转成声明类型；
 *   嵌套模式（复杂单参） type=载荷泛型Type（数组/POJO/带泛型Map/带泛型Collection/Set/List，
 *   原始 Map/Collection/Set/List 必须带泛型信息否则构建失败），LLM参数整体反序列化为载荷；
 *   参数名重复或不符合任意模式的,在构建期抛异常 fast-fail。
 * outputSchema 给 MCP 面预留广播（方法返回类型反射推导:返回载荷递归,泛型实参绑定；
 *   chat 协议无承载位,暂不广播）。
 * execute(toolId, arguments, context)：Type解析LLM参数 + 上下文按类型注入(AgentContext→本尊,AgentMemory→记忆) → 反射调用收口 LlmMessage；
 * parse(arguments)：同源解析为统一Map形态（扁平=键值对且值已是声明类型；嵌套=载荷；历史回放用）。
 * execute永不抛出：内部catch Throwable转为工具消息。
 * </pre>
 *
 * @author Birdy
 *
 */
public class ToolInvoker {

    private static final Logger logger = LoggerFactory.getLogger(ToolInvoker.class);

    /** 工具名称 */
    private final String name;

    /** 工具描述 */
    private final String description;

    /** 输入 Schema（JSON 文本，给LLM广播） */
    private final String inputSchema;

    /** LLM 参数 Type（扁平=HashMap，嵌套=载荷泛型Type；给JsonUtility解析） */
    private final Type type;

    /** 嵌套模式的载荷参数名（扁平模式为null） */
    private final String argumentName;

    /** 输出 Schema（JSON 文本，方法返回类型反射推导；MCP 面预留——chat 协议无承载位） */
    private final String outputSchema;

    /** 目标实例(保留代理壳) */
    private final Object target;

    /** 目标方法 */
    private final Method method;

    /** 参数绑定集(LLM 变量 + 上下文注入参数,按参数名索引) */
    private final Map<String, ToolParameter> parameters;

    /** 嵌套对象推导深度上限(沿用追记三 Mode 2 决策,防自引用循环) */
    private static final int MAX_SCHEMA_DEPTH = 2;

    private ToolInvoker(String name, String description, String inputSchema, Type type, String argumentName, String outputSchema, Object target, Method method, Map<String, ToolParameter> parameters) {
        this.name = name;
        this.description = description;
        this.inputSchema = inputSchema;
        this.type = type;
        this.argumentName = argumentName;
        this.outputSchema = outputSchema;
        this.target = target;
        this.method = method;
        this.parameters = parameters;
    }

    /**
     * 从 @ToolCommand 注解方法构建工具调用器(反射提取参数契约:元数据/inputSchema/type/handler 自组装,§9-追记十二)
     *
     * <pre>
     * 代理兼容契约(与Spring AI同款方案,2026-11-26 核实生效机制):
     * - target 必须是Spring侧 @ToolModule Bean 原样传入(含CGLIB代理壳),扫描与调用分离:
     *   扫描走目标类——方法注解(@ToolCommand/@ToolVariable)与参数名只存在于目标类,CGLIB覆写方法
     *   不带注解、不带参数名元数据,归一化由 ToolScanner 经 getUserClass 完成(本处method即目标类方法);
     *   调用走代理壳——CGLIB代理是目标类的子类,目标类method在代理实例上invoke合法且虚分派进拦截器,
     *   工具方法/所在类上的@Transactional等Spring增强照常生效;
     * - 禁止装配侧剥壳后传入target:那会静默绕过代理,事务无声失效(而扫描反而能过,极具迷惑性);
     * - 边界:仅支持CGLIB(proxyTargetClass=true,Spring Boot 2.x默认);JDK动态代理的实例不是目标类
     *   子类,无法按目标类method调用,由 ToolScanner 的零方法fail-fast兜底报错。
     * </pre>
     */
    public static ToolInvoker valueOf(Object target, Method method) {
        ToolCommand command = AnnotationUtils.findAnnotation(method, ToolCommand.class);
        if (command == null) {
            throw new IllegalStateException(StringUtility.format("方法{}未标注@ToolCommand,构建失败。", method.getName()));
        }

        String name = StringUtility.isBlank(command.name()) ? method.getName() : command.name();

        // 绑定分析:参数级 @ToolVariable → LLM 变量(模型填);无注解 →
        // 上下文注入(按类型:AgentContext/AgentMemory)
        LinkedHashMap<String, ToolParameter> parameters = new LinkedHashMap<>();
        Parameter[] methodParameters = method.getParameters();
        Type[] genericTypes = method.getGenericParameterTypes();
        for (int index = 0; index < methodParameters.length; index++) {
            ToolParameter parameter = ToolParameter.of(index, methodParameters[index], genericTypes[index]);
            if (parameters.put(parameter.getName(), parameter) != null) {
                // 参数按名索引,重名会让后一个覆盖前一个,实参数组填不满
                throw new IllegalStateException(StringUtility.format("工具{}的参数名{}重复,构建失败。", name, parameter.getName()));
            }
            if (!parameter.isVariable()) {
                Class<?> raw = parameter.rawType();
                if (!AgentContext.class.isAssignableFrom(raw) && !AgentMemory.class.isAssignableFrom(raw)) {
                    throw new IllegalStateException(StringUtility.format("工具{}的上下文注入参数{}类型{}不受支持,须为AgentContext或AgentMemory。", name, parameter.getName(), raw.getSimpleName()));
                }
            }
        }

        // 模式判定:全部简单类型→扁平(HashMap);恰一复杂类型→嵌套(载荷泛型Type);其余 fail-fast
        ArrayList<ToolParameter> llmVariables = llmVariables(parameters);
        if (llmVariables.isEmpty()) {
            throw new IllegalStateException(StringUtility.format("工具{}无@ToolVariable参数,不符合扁平/嵌套模式,构建失败。", name));
        }
        Type type;
        String argumentName;
        if (llmVariables.size() == 1 && !llmVariables.get(0).isSimple()) {
            ToolParameter payload = llmVariables.get(0);
            type = payload.getType();
            argumentName = payload.getName();
            // 嵌套复合类型校验:数组/对象 POJO/带泛型 Map/带泛型 Collection/Set/List——原始
            // Map/Collection/Set/List 必须带泛型信息
            Class<?> payloadRaw = TypeUtility.getRawType(type, Object.class);
            if ((Map.class.isAssignableFrom(payloadRaw) || Collection.class.isAssignableFrom(payloadRaw)) && !(type instanceof ParameterizedType)) {
                throw new IllegalStateException(StringUtility.format("工具{}的载荷类型{}必须带泛型信息(如 Map<String,Object>/List<String>)。", name, payloadRaw.getSimpleName()));
            }
        } else if (llmVariables.stream().allMatch(ToolParameter::isSimple)) {
            type = HashMap.class;
            argumentName = null;
        } else {
            throw new IllegalStateException(StringUtility.format("工具{}的LLM参数混合复杂与简单类型,不符合扁平/嵌套模式,构建失败。", name));
        }

        // inputSchema:LLM 变量逐个递归推导;上下文注入参数对 LLM 隐身
        String inputSchema = inputSchema(llmVariables, type);

        // outputSchema:方法返回类型反射推导(MCP 面预留)
        String outputSchema = outputSchema(method.getGenericReturnType());

        return new ToolInvoker(name, command.description(), inputSchema, type, argumentName, outputSchema, target, method, parameters);
    }

    /**
     * 批量扫描 @ToolModule 对象列表构建全局工具索引(静态工厂;装配期一次性调用,结果跨请求复用)
     */
    public static Map<String, ToolInvoker> scan(Collection<Object> modules) {
        LinkedHashMap<String, ToolInvoker> tools = new LinkedHashMap<>();
        for (Object module : modules) {
            Class<?> scanClass = ClassUtils.getUserClass(module);
            for (Method method : scanClass.getDeclaredMethods()) {
                if (method.getAnnotation(ToolCommand.class) == null) {
                    continue;
                }
                ToolInvoker invoker = ToolInvoker.valueOf(module, method);
                ToolInvoker previous = tools.put(invoker.getName(), invoker);
                if (previous != null && logger.isWarnEnabled()) {
                    logger.warn(StringUtility.format("工具{}重名,后者覆盖前者", previous.getName()));
                }
            }
        }
        return tools;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getInputSchema() {
        return inputSchema;
    }

    public Type getType() {
        return type;
    }

    public String getArgumentName() {
        return argumentName;
    }

    /** 输出 Schema(JSON 文本;MCP 面预留——chat 协议无承载位) */
    public String getOutputSchema() {
        return outputSchema;
    }

    /**
     * 按Type解析LLM参数为统一Map形态（扁平=键值对，值经同名ToolParameter转成声明类型；嵌套=载荷POJO/Map挂到载荷参数名；解析前先清洗对象字段与数组元素中的缺席字面量）
     */
    public HashMap<String, Object> parse(String json) {
        JsonNode node = JsonUtility.string2Json(StringUtility.isBlank(json) ? "{}" : json);
        normalizeAbsentLiterals(node);
        Object model = JsonUtility.convert(node, type);
        HashMap<String, Object> arguments = new HashMap<>();
        if (model instanceof Map) {
            if (HashMap.class != type) {
                // 带泛型 Map 载荷:整表同时挂到载荷参数名,供绑定按名取用
                arguments.put(argumentName, model);
            } else {
                // Map 载荷(带泛型 Map/扁平 HashMap):键值并入
                arguments.putAll((Map<String, Object>) model);
            }
        } else {
            // POJO 载荷:整体挂到载荷参数名
            arguments.put(argumentName, model);
        }
        if (HashMap.class == type) {
            // 扁平模式:Type 只有 HashMap,解析不出各参数的声明类型(100 是 Integer 而参数要 Long,枚举名是 String),
            // 按键名查出变量再转换;没有对应变量的键原样保留,绑定不会取用
            for (Entry<String, Object> entry : arguments.entrySet()) {
                ToolParameter parameter = parameters.get(entry.getKey());
                if (parameter != null && parameter.isVariable()) {
                    entry.setValue(parameter.convertValue(entry.getValue()));
                }
            }
        }
        return arguments;
    }

    /**
     * 递归清洗 LLM 在对象字段值与数组元素里给出的缺席字面量("null"/"undefined"),让扁平参数与嵌套载荷同源归一
     */
    private static void normalizeAbsentLiterals(JsonNode node) {
        if (node instanceof ObjectNode) {
            Iterator<Entry<String, JsonNode>> fields = ((ObjectNode) node).fields();
            while (fields.hasNext()) {
                Entry<String, JsonNode> entry = fields.next();
                JsonNode value = entry.getValue();
                if (value.isTextual() && ToolParameter.isNull(value.asText())) {
                    entry.setValue(NullNode.getInstance());
                } else if (value.isContainerNode()) {
                    normalizeAbsentLiterals(value);
                }
            }
        } else if (node instanceof ArrayNode) {
            ArrayNode array = (ArrayNode) node;
            for (int index = 0; index < array.size(); index++) {
                JsonNode element = array.get(index);
                if (element.isTextual() && ToolParameter.isNull(element.asText())) {
                    array.set(index, NullNode.getInstance());
                } else if (element.isContainerNode()) {
                    normalizeAbsentLiterals(element);
                }
            }
        }
    }

    /**
     * 执行工具（Type解析LLM参数 → 按类型注入上下文 → 反射调用 → 统一收口为 LlmMessage）
     */
    public LlmMessage execute(AgentContext<?> context, String id, String json) {
        try {
            Map<String, Object> arguments = parse(json);
            Object[] methodArgs = bind(parameters, arguments, context);
            // invoke走代理壳:目标类method在代理实例上虚分派进拦截器,@Transactional等增强不失效(契约见valueOf,禁止剥壳传入)
            Object result = method.invoke(target, methodArgs);
            if (result == null) {
                return LlmMessage.ofTool(StringUtility.EMPTY, id);
            }
            if (isSimple(result)) {
                return LlmMessage.ofTool(result.toString(), id);
            }
            return LlmMessage.ofTool(JsonUtility.object2String(result), id);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getTargetException() == null ? exception : exception.getTargetException();
            return LlmMessage.ofTool(cause, id);
        } catch (Throwable throwable) {
            return LlmMessage.ofTool(throwable, id);
        }
    }

    /**
     * 判断返回值是否为字符串/简单类型(直接转文本,无需 JSON 序列化)
     */
    private static boolean isSimple(Object result) {
        Class<?> clazz = result.getClass();
        return result instanceof CharSequence || ClassUtility.isPrimitiveOrWrapper(clazz) || result instanceof Number || clazz.isEnum();
    }

    /** LLM 变量过滤(上下文注入参数对 LLM 隐身) */
    private static ArrayList<ToolParameter> llmVariables(Map<String, ToolParameter> parameters) {
        ArrayList<ToolParameter> llmVariables = new ArrayList<>();
        for (ToolParameter parameter : parameters.values()) {
            if (parameter.isVariable()) {
                llmVariables.add(parameter);
            }
        }
        return llmVariables;
    }

    /**
     * 工具入参 Schema(与 parse 的反序列化对齐——LLM 参数顶层结构 = 载荷 Type 顶层结构): 嵌套模式 = 载荷 Schema
     * 直接作为 inputSchema(LLM 参数即载荷字段平铺,不包载荷参数名外壳); 扁平模式 = {type:object,
     * properties:简单参数键值对}。
     */
    private static String inputSchema(ArrayList<ToolParameter> variables, Type type) {
        if (HashMap.class != type) {
            // 嵌套模式:载荷 Schema 直接作为 inputSchema
            ToolParameter payload = variables.get(0);
            return JsonUtility.object2String(deriveSchema(payload.getDescription(), payload.getType(), 0, Collections.emptyMap()));
        }
        // 扁平模式:简单参数键值对
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        Map<String, Object> properties = new LinkedHashMap<>();
        ArrayList<String> required = new ArrayList<>();
        for (ToolParameter parameter : variables) {
            properties.put(parameter.getName(), deriveSchema(parameter.getDescription(), parameter.getType(), 0, Collections.emptyMap()));
            if (parameter.isRequired()) {
                required.add(parameter.getName());
            }
        }
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return JsonUtility.object2String(schema);
    }

    /**
     * 工具出参 Schema(方法返回类型反射推导:AgentData 信封→status/description/data 载荷递归,泛型实参绑定;MCP
     * 面预留——chat 协议无承载位)
     */
    private static String outputSchema(Type returnType) {
        return JsonUtility.object2String(deriveSchema(StringUtility.EMPTY, returnType, 0, Collections.emptyMap()));
    }

    /** 运行时绑定:LLM参数按名取值,上下文注入参数按类型解析(AgentContext→本尊,AgentMemory→记忆) */
    private static Object[] bind(Map<String, ToolParameter> parameters, Map<String, Object> arguments, AgentContext<?> context) {
        Object[] methodArgs = new Object[parameters.size()];
        for (ToolParameter parameter : parameters.values()) {
            if (parameter.isVariable()) {
                methodArgs[parameter.getIndex()] = arguments.get(parameter.getName());
                continue;
            }
            Class<?> raw = parameter.rawType();
            if (AgentContext.class.isAssignableFrom(raw)) {
                methodArgs[parameter.getIndex()] = context;
                continue;
            }
            methodArgs[parameter.getIndex()] = context == null ? null : context.getMemory();
        }
        return methodArgs;
    }

    /**
     * 递归推导单个参数或字段的 JSON Schema(深度超限退化为 opaque 对象,防自引用循环)
     */
    private static Map<String, Object> deriveSchema(String description, Type type, int depth, Map<TypeVariable<?>, Type> bindings) {
        if (depth > MAX_SCHEMA_DEPTH) {
            return Collections.singletonMap("type", "object");
        }
        Class<?> raw = TypeUtility.getRawType(type, Object.class);
        if (Map.class.isAssignableFrom(raw)) {
            return deriveMapSchema(description, type, depth, bindings);
        }
        if (raw.isArray() || Collection.class.isAssignableFrom(raw)) {
            return deriveArraySchema(description, type, depth, bindings);
        }
        if (raw.isEnum()) {
            return deriveEnumSchema(description, raw);
        }
        String schemaType = jsonSchemaType(raw);
        if ("object".equals(schemaType)) {
            return deriveObjectSchema(description, type, raw, depth, bindings);
        }
        return deriveScalarSchema(schemaType, description);
    }

    /**
     * 推导标量 Schema(integer / number / boolean / string)
     */
    private static Map<String, Object> deriveScalarSchema(String schemaType, String description) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", schemaType);
        if (StringUtility.isNotBlank(description)) {
            schema.put("description", description);
        }
        return schema;
    }

    /**
     * 推导枚举 Schema(string + enum 可选值)
     */
    private static Map<String, Object> deriveEnumSchema(String description, Class<?> raw) {
        Map<String, Object> schema = deriveScalarSchema("string", description);
        ArrayList<String> values = new ArrayList<>();
        for (Object constant : raw.getEnumConstants()) {
            values.add(((Enum<?>) constant).name());
        }
        schema.put("enum", values);
        return schema;
    }

    /**
     * 推导 Map Schema(object + additionalProperties 值类型递归)
     */
    private static Map<String, Object> deriveMapSchema(String description, Type type, int depth, Map<TypeVariable<?>, Type> bindings) {
        Map<String, Object> schema = deriveScalarSchema("object", description);
        if (type instanceof ParameterizedType) {
            Type valueType = elementType(type, bindings);
            schema.put("additionalProperties", deriveSchema(StringUtility.EMPTY, valueType, depth + 1, bindings));
        }
        return schema;
    }

    /**
     * 推导数组/集合 Schema(array + items 元素类型递归)
     */
    private static Map<String, Object> deriveArraySchema(String description, Type type, int depth, Map<TypeVariable<?>, Type> bindings) {
        Map<String, Object> schema = deriveScalarSchema("array", description);
        Type element = elementType(type, bindings);
        schema.put("items", deriveSchema(StringUtility.EMPTY, element, depth + 1, bindings));
        return schema;
    }

    /**
     * 推导 POJO 对象 Schema(泛型实参绑定 + 按声明字段级 @ToolVariable 递归)
     */
    private static Map<String, Object> deriveObjectSchema(String description, Type type, Class<?> raw, int depth, Map<TypeVariable<?>, Type> bindings) {
        Map<String, Object> schema = deriveScalarSchema("object", description);
        Map<TypeVariable<?>, Type> genericBindings = resolveTypeVariables(type, raw, bindings);
        Map<String, Object> properties = new LinkedHashMap<>();
        ArrayList<String> required = new ArrayList<>();
        for (Field field : raw.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getAnnotation(ToolVariable.class) == null) {
                continue;
            }
            ToolParameter property = ToolParameter.ofField(field);
            Type fieldType = resolveTypeVariable(property.getType(), genericBindings);
            properties.put(property.getName(), deriveSchema(property.getDescription(), fieldType, depth + 1, genericBindings));
            if (property.isRequired()) {
                required.add(property.getName());
            }
        }
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    /**
     * 解析参数化类型的类级类型变量映射
     */
    private static Map<TypeVariable<?>, Type> resolveTypeVariables(Type type, Class<?> raw, Map<TypeVariable<?>, Type> parentBindings) {
        Map<TypeVariable<?>, Type> bindings = new HashMap<>(parentBindings);
        if (type instanceof ParameterizedType) {
            TypeVariable<?>[] variables = raw.getTypeParameters();
            Type[] arguments = ((ParameterizedType) type).getActualTypeArguments();
            for (int index = 0; index < variables.length && index < arguments.length; index++) {
                bindings.put(variables[index], arguments[index]);
            }
        }
        return bindings;
    }

    /**
     * 解析类型变量(命中映射返回实参类型,否则原样返回)
     */
    private static Type resolveTypeVariable(Type type, Map<TypeVariable<?>, Type> bindings) {
        if (type instanceof TypeVariable && bindings.containsKey(type)) {
            return bindings.get(type);
        }
        return type;
    }

    /** 集合/数组/Map 的元素或值类型(泛型实参绑定解析;无泛型信息返回 Object——items 缺省为 opaque) */
    private static Type elementType(Type type, Map<TypeVariable<?>, Type> bindings) {
        if (type instanceof Class && ((Class<?>) type).isArray()) {
            Type component = ((Class<?>) type).getComponentType();
            if (component instanceof TypeVariable) {
                Type resolved = bindings.get(component);
                return resolved != null ? resolved : Object.class;
            }
            return component;
        }
        if (type instanceof ParameterizedType) {
            Type[] arguments = ((ParameterizedType) type).getActualTypeArguments();
            Type last = arguments[arguments.length - 1];
            if (last instanceof TypeVariable) {
                Type resolved = bindings.get(last);
                return resolved != null ? resolved : Object.class;
            }
            return last;
        }
        return Object.class;
    }

    /** Java 类型 → JSON Schema 类型映射 */
    private static String jsonSchemaType(Class<?> type) {
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            return "integer";
        }
        if (type == float.class || type == Float.class || type == double.class || type == Double.class) {
            return "number";
        }
        if (type == boolean.class || type == Boolean.class) {
            return "boolean";
        }
        if (type == String.class || type.isEnum()) {
            return "string";
        }
        if (type.isArray() || Collection.class.isAssignableFrom(type)) {
            return "array";
        }
        return "object";
    }

}
