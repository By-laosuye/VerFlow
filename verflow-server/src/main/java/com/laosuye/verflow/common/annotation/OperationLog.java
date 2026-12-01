package com.laosuye.verflow.common.annotation;

import com.laosuye.verflow.common.enums.OperationType;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 操作日志注解：标记一个会产生状态变化的接口，由切面统一拦截并记录。
 *
 * <p>targetId / targetName 支持 SpEL：{@code #id}、{@code #request.configName}、
 * {@code #result.id}（{@code #result} 为接口返回值）。解析失败时留空，不影响业务。</p>
 *
 * @author laosuye
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OperationLog {

    /** 业务模块，如「发布管理」。 */
    String module();

    /** 动作类型。 */
    OperationType type();

    /** 动作描述，如「新建发布申请」。 */
    String desc();

    /** 目标对象类型；无明确对象时留空。 */
    String targetType() default "";

    /** 目标主键 SpEL 表达式。 */
    String targetId() default "";

    /** 目标名称 SpEL 表达式。 */
    String targetName() default "";

    /** 是否记录请求体摘要；含敏感或超大内容时可关闭。 */
    boolean includeRequest() default true;
}
