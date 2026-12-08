/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.jstarcraft.core.common.conversion.ConversionUtility
 *  com.jstarcraft.core.common.conversion.json.JsonUtility
 *  com.jstarcraft.core.common.reflection.TypeUtility
 *  com.jstarcraft.core.utility.ClassUtility
 *  com.jstarcraft.core.utility.StringUtility
 *  org.springframework.core.annotation.AnnotationUtils
 */
package com.jstarcraft.ai.agent.tool;

import com.jstarcraft.ai.agent.api.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.ConversionUtility;
import com.jstarcraft.core.common.conversion.json.JsonUtility;
import com.jstarcraft.core.common.reflection.TypeUtility;
import com.jstarcraft.core.utility.ClassUtility;
import com.jstarcraft.core.utility.StringUtility;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.core.annotation.AnnotationUtils;

public class ToolInvoker {
    private final String name;
    private final String description;
    private final String inputSchema;
    private final Type type;
    private final String outputSchema;
    private final Function<Map<String, Object>, String> handler;
    private final List<ToolParameter> parameters;
    private static final int MAX_SCHEMA_DEPTH = 2;

    private ToolInvoker(String name, String description, String inputSchema, Type type, String outputSchema, Function<Map<String, Object>, String> handler, List<ToolParameter> parameters) {
        this.name = name;
        this.description = description;
        this.inputSchema = inputSchema;
        this.type = type;
        this.outputSchema = outputSchema;
        this.handler = handler;
        this.parameters = parameters;
    }

    public static ToolInvoker valueOf(Object target, Method method) {
        Object type;
        ToolCommand command = (ToolCommand)AnnotationUtils.findAnnotation((Method)method, ToolCommand.class);
        if (command == null) {
            throw new IllegalStateException(StringUtility.format((String)"\u65b9\u6cd5{}\u672a\u6807\u6ce8@ToolCommand,\u6784\u5efa\u5931\u8d25\u3002", (Object[])new Object[]{method.getName()}));
        }
        String name = StringUtility.isBlank((CharSequence)command.name()) ? method.getName() : command.name();
        ArrayList<ToolParameter> parameters = new ArrayList<ToolParameter>();
        Parameter[] methodParameters = method.getParameters();
        Type[] genericTypes = method.getGenericParameterTypes();
        for (int index = 0; index < methodParameters.length; ++index) {
            parameters.add(ToolParameter.of(index, methodParameters[index], genericTypes[index]));
        }
        ArrayList<ToolParameter> llmVariables = ToolInvoker.llmVariables(parameters);
        if (llmVariables.isEmpty()) {
            throw new IllegalStateException(StringUtility.format((String)"\u5de5\u5177{}\u65e0@ToolVariable\u53c2\u6570,\u4e0d\u7b26\u5408\u6241\u5e73/\u5d4c\u5957\u6a21\u5f0f,\u6784\u5efa\u5931\u8d25\u3002", (Object[])new Object[]{name}));
        }
        if (llmVariables.size() == 1 && !llmVariables.get(0).isSimpleType()) {
            ToolParameter payload = llmVariables.get(0);
            type = payload.getGenericType();
            String payloadName = payload.getName();
            Class<?> payloadRaw = ToolParameter.rawClass((Type)type);
            if ((Map.class.isAssignableFrom(payloadRaw) || Collection.class.isAssignableFrom(payloadRaw)) && !(type instanceof ParameterizedType)) {
                throw new IllegalStateException(StringUtility.format((String)"\u5de5\u5177{}\u7684\u8f7d\u8377\u7c7b\u578b{}\u5fc5\u987b\u5e26\u6cdb\u578b\u4fe1\u606f(\u5982 Map<String,Object>/List<String>)\u3002", (Object[])new Object[]{name, payloadRaw.getSimpleName()}));
            }
        } else if (llmVariables.stream().allMatch(ToolParameter::isSimpleType)) {
            type = HashMap.class;
            Object payloadName = null;
        } else {
            throw new IllegalStateException(StringUtility.format((String)"\u5de5\u5177{}\u7684LLM\u53c2\u6570\u6df7\u5408\u590d\u6742\u4e0e\u7b80\u5355\u7c7b\u578b,\u4e0d\u7b26\u5408\u6241\u5e73/\u5d4c\u5957\u6a21\u5f0f,\u6784\u5efa\u5931\u8d25\u3002", (Object[])new Object[]{name}));
        }
        String inputSchema = ToolInvoker.inputSchema(llmVariables, type);
        String outputSchema = ToolInvoker.outputSchema(method.getGenericReturnType());
        Function<Map<String, Object>, String> executor = args -> {
            try {
                Object[] methodArgs = ToolInvoker.bind(parameters, args);
                Object result = method.invoke(target, methodArgs);
                return JsonUtility.object2String((Object)result);
            }
            catch (Exception exception) {
                String reason = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
                throw new IllegalStateException(StringUtility.format((String)"\u5de5\u5177\u8c03\u7528\u5931\u8d25:{}({})", (Object[])new Object[]{name, reason}), exception);
            }
        };
        return new ToolInvoker(name, command.description(), inputSchema, (Type)type, outputSchema, executor, parameters);
    }

    public String getName() {
        return this.name;
    }

    public String getDescription() {
        return this.description;
    }

    public String getInputSchema() {
        return this.inputSchema;
    }

    public Type getType() {
        return this.type;
    }

    public String getOutputSchema() {
        return this.outputSchema;
    }

    public String getArgumentName() {
        return this.payloadName();
    }

    public HashMap<String, Object> parse(String arguments) {
        Object model = JsonUtility.string2Object((String)(arguments == null || arguments.isEmpty() ? "{}" : arguments), (Type)this.type);
        HashMap<String, Object> map = new HashMap<String, Object>();
        if (model instanceof Map) {
            map.putAll((Map)model);
            if (HashMap.class != this.type) {
                map.put(this.payloadName(), model);
            }
        } else {
            map.put(this.payloadName(), model);
        }
        return map;
    }

    public String execute(String arguments, Map<String, Object> contextValues) {
        try {
            HashMap<String, Object> args = this.parse(arguments);
            if (contextValues != null) {
                args.putAll(contextValues);
            }
            return this.handler.apply(args);
        }
        catch (Throwable throwable) {
            LinkedHashMap<String, Object> failure = new LinkedHashMap<String, Object>();
            failure.put("status", -3);
            failure.put("description", StringUtility.isNotBlank((CharSequence)throwable.getMessage()) ? "\u5de5\u5177\u6267\u884c\u5f02\u5e38:" + throwable.getMessage() : "\u5de5\u5177\u6267\u884c\u5f02\u5e38");
            failure.put("data", null);
            return JsonUtility.object2String(failure);
        }
    }

    private String payloadName() {
        return ToolInvoker.llmVariables(this.parameters).get(0).getName();
    }

    private static ArrayList<ToolParameter> llmVariables(List<ToolParameter> parameters) {
        ArrayList<ToolParameter> llmVariables = new ArrayList<ToolParameter>();
        for (ToolParameter parameter : parameters) {
            if (!parameter.isLLMVariable()) continue;
            llmVariables.add(parameter);
        }
        return llmVariables;
    }

    private static String inputSchema(ArrayList<ToolParameter> llmVariables, Type type) {
        if (HashMap.class != type) {
            ToolParameter payload = llmVariables.get(0);
            return JsonUtility.object2String(ToolInvoker.deriveSchema(payload.getDescription(), payload.getGenericType(), 0, Collections.emptyMap()));
        }
        LinkedHashMap<String, Object> schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        LinkedHashMap<String, Map<String, Object>> properties = new LinkedHashMap<String, Map<String, Object>>();
        ArrayList<String> required = new ArrayList<String>();
        for (ToolParameter parameter : llmVariables) {
            properties.put(parameter.getName(), ToolInvoker.deriveSchema(parameter.getDescription(), parameter.getGenericType(), 0, Collections.emptyMap()));
            if (!parameter.isRequired()) continue;
            required.add(parameter.getName());
        }
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return JsonUtility.object2String(schema);
    }

    private static String outputSchema(Type returnType) {
        return JsonUtility.object2String(ToolInvoker.deriveSchema("", returnType, 0, Collections.emptyMap()));
    }

    private static Object[] bind(List<ToolParameter> parameters, Map<String, Object> args) {
        Object[] methodArgs = new Object[parameters.size()];
        for (ToolParameter parameter : parameters) {
            methodArgs[parameter.getIndex()] = parameter.convert(args.get(parameter.getName()));
        }
        return methodArgs;
    }

    private static Map<String, Object> deriveSchema(String description, Type type, int depth, Map<TypeVariable<?>, Type> bindings) {
        Class<?> raw = ToolParameter.rawClass(type);
        LinkedHashMap<String, Object> schema = new LinkedHashMap<String, Object>();
        if (depth > 2) {
            schema.put("type", "object");
            return schema;
        }
        if (Map.class.isAssignableFrom(raw)) {
            schema.put("type", "object");
            if (StringUtility.isNotBlank((CharSequence)description)) {
                schema.put("description", description);
            }
            if (type instanceof ParameterizedType) {
                Type valueType = ToolInvoker.elementType(type, bindings);
                schema.put("additionalProperties", ToolInvoker.deriveSchema("", valueType, depth + 1, bindings));
            }
            return schema;
        }
        if (raw.isArray() || Collection.class.isAssignableFrom(raw)) {
            schema.put("type", "array");
            Type element = ToolInvoker.elementType(type, bindings);
            schema.put("items", ToolInvoker.deriveSchema("", element, depth + 1, bindings));
            return schema;
        }
        schema.put("type", ToolInvoker.jsonSchemaType(raw));
        if (StringUtility.isNotBlank((CharSequence)description)) {
            schema.put("description", description);
        }
        if (raw.isEnum()) {
            ArrayList<String> values = new ArrayList<String>();
            for (Object constant : raw.getEnumConstants()) {
                values.add(((Enum)constant).name());
            }
            schema.put("enum", values);
        }
        if ("object".equals(schema.get("type"))) {
            HashMap genericBindings = new HashMap(bindings);
            if (type instanceof ParameterizedType) {
                TypeVariable<Class<?>>[] variables = raw.getTypeParameters();
                Type[] arguments = ((ParameterizedType)type).getActualTypeArguments();
                for (int index = 0; index < variables.length && index < arguments.length; ++index) {
                    genericBindings.put(variables[index], arguments[index]);
                }
            }
            LinkedHashMap<String, Map<String, Object>> properties = new LinkedHashMap<String, Map<String, Object>>();
            ArrayList<String> required = new ArrayList<String>();
            for (Field field : raw.getDeclaredFields()) {
                ToolVariable variable;
                if (Modifier.isStatic(field.getModifiers()) || (variable = field.getAnnotation(ToolVariable.class)) == null) continue;
                ToolParameter property = ToolParameter.ofField(field);
                Type fieldType = property.getGenericType();
                if (fieldType instanceof TypeVariable && genericBindings.containsKey(fieldType)) {
                    fieldType = (Type)genericBindings.get(fieldType);
                }
                properties.put(property.getName(), ToolInvoker.deriveSchema(property.getDescription(), fieldType, depth + 1, genericBindings));
                if (!property.isRequired()) continue;
                required.add(property.getName());
            }
            schema.put("properties", properties);
            if (!required.isEmpty()) {
                schema.put("required", required);
            }
        }
        return schema;
    }

    private static Type elementType(Type type, Map<TypeVariable<?>, Type> bindings) {
        if (type instanceof Class && ((Class)type).isArray()) {
            Class<?> component = ((Class)type).getComponentType();
            if (component instanceof TypeVariable) {
                Type resolved = bindings.get(component);
                return resolved != null ? resolved : Object.class;
            }
            return component;
        }
        if (type instanceof ParameterizedType) {
            Type[] arguments = ((ParameterizedType)type).getActualTypeArguments();
            Type last = arguments[arguments.length - 1];
            if (last instanceof TypeVariable) {
                Type resolved = bindings.get(last);
                return resolved != null ? resolved : Object.class;
            }
            return last;
        }
        return Object.class;
    }

    private static String jsonSchemaType(Class<?> type) {
        if (type == Integer.TYPE || type == Integer.class || type == Long.TYPE || type == Long.class) {
            return "integer";
        }
        if (type == Float.TYPE || type == Float.class || type == Double.TYPE || type == Double.class) {
            return "number";
        }
        if (type == Boolean.TYPE || type == Boolean.class) {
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

    static class ToolParameter {
        private final int index;
        private final String name;
        private final Type genericType;
        private final ToolVariable variable;

        private ToolParameter(int index, String name, Type genericType, ToolVariable variable) {
            this.index = index;
            this.name = name;
            this.genericType = genericType;
            this.variable = variable;
        }

        static ToolParameter of(int index, Parameter parameter, Type genericType) {
            ToolVariable variable = (ToolVariable)AnnotationUtils.findAnnotation((AnnotatedElement)parameter, ToolVariable.class);
            String name = variable == null || variable.name().isEmpty() ? parameter.getName() : variable.name();
            return new ToolParameter(index, name, genericType, variable);
        }

        static ToolParameter ofField(Field field) {
            ToolVariable variable = field.getAnnotation(ToolVariable.class);
            String name = variable == null || variable.name().isEmpty() ? field.getName() : variable.name();
            return new ToolParameter(-1, name, field.getGenericType(), variable);
        }

        int getIndex() {
            return this.index;
        }

        String getName() {
            return this.name;
        }

        Type getGenericType() {
            return this.genericType;
        }

        String getDescription() {
            return this.variable == null ? "" : this.variable.description();
        }

        boolean isRequired() {
            return this.variable != null && this.variable.required();
        }

        boolean isLLMVariable() {
            return this.variable != null;
        }

        boolean isSimpleType() {
            return ClassUtility.isPrimitiveOrWrapper(this.rawType()) || Number.class.isAssignableFrom(this.rawType()) || String.class == this.rawType() || this.rawType().isEnum();
        }

        Object convert(Object value) {
            return ConversionUtility.convert((Object)value, (Type)this.genericType);
        }

        Class<?> rawType() {
            return TypeUtility.getRawType((Type)this.genericType, Object.class);
        }

        static Class<?> rawClass(Type type) {
            return TypeUtility.getRawType((Type)type, Object.class);
        }
    }
}

