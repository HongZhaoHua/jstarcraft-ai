package com.jstarcraft.ai.agent.api.tool;

import java.lang.reflect.Executable;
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
 * 工具参数绑定(参数/字段级 @ToolVariable 的元数据——SMELL-018 最小必要: 仅持
 * index/name/genericType/variable 四项,类型解析与有效性判定由 rawType/variable 派生,不另存字段)
 *
 * @author Birdy
 *
 */
public class ToolParameter {

    /** 参数位(方法参数;字段侧恒 -1) */
    private final int index;

    /** 变量名(LLM 变量取 @ToolVariable 的 name;上下文注入参数取 Java 参数名,仅作索引) */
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
     * 方法参数入口(内部读参数级 @ToolVariable:有→LLM 变量,变量名只取注解的 name;无→上下文注入,不按名取值,
     * Java 参数名仅作索引——编译产物缺参数名元数据时退化为 argN,同样唯一,不影响绑定)
     */
    public static ToolParameter of(int index, Parameter parameter, Type type) {
        ToolVariable variable = AnnotationUtils.findAnnotation(parameter, ToolVariable.class);
        if (variable == null) {
            return new ToolParameter(index, parameter.getName(), type, null);
        }
        Executable method = parameter.getDeclaringExecutable();
        String origin = StringUtility.format("方法{}.{}的第{}个参数", method.getDeclaringClass().getSimpleName(), method.getName(), index + 1);
        return new ToolParameter(index, requireName(variable, origin), type, variable);
    }

    /**
     * 载荷字段入口(嵌套 POJO 的 schema properties 推导;参数位恒 -1)
     */
    public static ToolParameter ofField(Field field) {
        ToolVariable variable = field.getAnnotation(ToolVariable.class);
        String origin = StringUtility.format("类{}的字段{}", field.getDeclaringClass().getSimpleName(), field.getName());
        return new ToolParameter(-1, requireName(variable, origin), field.getGenericType(), variable);
    }

    /**
     * 取 @ToolVariable 的变量名(name 必填;注解元素必填只管到编译期,写成空白或字节码里缺这个元素时在构建期失败,
     * 不回退 Java 参数名/字段名。origin 说明标注所在的方法参数或字段,只用于失败提示)
     */
    private static String requireName(ToolVariable variable, String origin) {
        String name = variable.name();
        if (StringUtility.isBlank(name)) {
            throw new IllegalStateException(StringUtility.format("{}标注了@ToolVariable但未指定name,构建失败。", origin));
        }
        return name;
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
    public boolean isSimple() {
        Class<?> raw = rawType();
        return ClassUtility.isPrimitiveOrWrapper(raw) || Number.class.isAssignableFrom(raw) || String.class == raw || raw.isEnum();
    }

    /**
     * LLM 值 → 参数类型转换(缺席字面量先归一为 null,其余委托 ConversionUtility;转换不了的取值不做兜底,直接抛出,
     * 由 ToolInvoker.execute 转成工具消息回给模型。枚举入参的空白与非法取值同样如此,不视同缺席,也不另给纠正指引)
     */
    public Object convertValue(Object value) {
        value = isNull(value) ? null : value;
        return ConversionUtility.convert(value, type);
    }

    /**
     * 是否 LLM 表达"缺席"的字符串字面量(null/undefined,忽略大小写与首尾空白):字符串型参数收到 "null"
     * 时若原样透传会被当成真实取值
     */
    static boolean isNull(Object value) {
        if (!(value instanceof CharSequence)) {
            return false;
        }
        String text = value.toString().trim();
        return text.equalsIgnoreCase("null") || text.equalsIgnoreCase("undefined");
    }

    /**
     * 参数原始类型(复用 TypeUtility.getRawType)
     */
    public Class<?> rawType() {
        return TypeUtility.getRawType(type, Object.class);
    }

}
