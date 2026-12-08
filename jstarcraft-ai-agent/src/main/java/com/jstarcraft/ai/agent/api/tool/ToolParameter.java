package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Field;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;

import org.springframework.core.annotation.AnnotationUtils;

import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;
import com.jstarcraft.core.common.conversion.ConversionUtility;
import com.jstarcraft.core.common.reflection.TypeUtility;
import com.jstarcraft.core.utility.ClassUtility;
import com.jstarcraft.core.utility.StringUtility;

/**
 * 工具参数绑定(参数/字段级 @ToolVariable 的元数据——SMELL-018 最小必要:
 * 仅持 index/name/genericType/variable 四项,类型解析与有效性判定由 rawType/variable 派生,不另存字段)
 *
 * @author Birdy
 *
 */
public class ToolParameter {

    /** 参数位(方法参数;字段侧恒 -1) */
    private final int index;

    /** 参数或字段名 */
    private final String name;

    /** 泛型类型(标量/POJO=Class;集合/Map=参数化类型,元素/值可解析) */
    private final Type type;

    /** 参数/字段级 @ToolVariable(null=上下文注入参数,对 LLM 隐身) */
    private final ToolVariable variable;

    private ToolParameter(int index, String name, Type type, ToolVariable variable) {
        this.index = index;
        this.name = name;
        this.type = type;
        this.variable = variable;
    }

    /**
     * 方法参数入口(内部读参数级 @ToolVariable:有→LLM 变量,无→上下文注入)
     */
    public static ToolParameter of(int index, Parameter parameter, Type type) {
        ToolVariable variable = AnnotationUtils.findAnnotation(parameter, ToolVariable.class);
        String name = variable == null || variable.name().isEmpty() ? parameter.getName() : variable.name();
        return new ToolParameter(index, name, type, variable);
    }

    /**
     * 载荷字段入口(嵌套 POJO 的 schema properties 推导;参数位恒 -1)
     */
    public static ToolParameter ofField(Field field) {
        ToolVariable variable = field.getAnnotation(ToolVariable.class);
        String name = variable == null || variable.name().isEmpty() ? field.getName() : variable.name();
        return new ToolParameter(-1, name, field.getGenericType(), variable);
    }

    public int getIndex() {
        return index;
    }

    public String getName() {
        return name;
    }

    public Type getType() {
        return type;
    }

    public String getDescription() {
        return variable == null ? StringUtility.EMPTY : variable.description();
    }

    public boolean isRequired() {
        return variable != null && variable.required();
    }

    /**
     * 是否 LLM 变量(variable 为 null 即上下文注入参数,对 LLM 隐身)
     */
    public boolean isVariable() {
        return variable != null;
    }

    /**
     * 简单类型判定(基础判定复用 ClassUtility;String/enum/Number 宽判为业务语义)
     */
    public boolean isSimpleType() {
        Class<?> raw = rawType();
        return ClassUtility.isPrimitiveOrWrapper(raw) || Number.class.isAssignableFrom(raw) || String.class == raw || raw.isEnum();
    }

    /**
     * LLM 值 → 参数类型转换(委托 ConversionUtility:数值互转/枚举/泛型感知 JSON 转换)
     */
    public Object convert(Object value) {
        return ConversionUtility.convert(value, type);
    }

    /**
     * 参数原始类型(复用 TypeUtility.getRawType)
     */
    public Class<?> rawType() {
        return TypeUtility.getRawType(type, Object.class);
    }

}
