package com.jstarcraft.ai.agent.api.tool;

/**
 * 字节码类加载器(加载测试里动态生成的类;注解类经它的父加载器解析,与框架见到的是同一份)
 *
 * @author Birdy
 *
 */
public class BytecodeClassLoader extends ClassLoader {

    public BytecodeClassLoader(ClassLoader parent) {
        super(parent);
    }

    /**
     * 定义并加载一个类
     */
    public Class<?> define(byte[] bytecode) {
        return defineClass(null, bytecode, 0, bytecode.length);
    }

}
