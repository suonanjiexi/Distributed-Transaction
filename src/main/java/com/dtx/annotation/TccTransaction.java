package com.dtx.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * TCC事务注解
 * 用于标记TCC模式的Try方法，并指定对应的Confirm和Cancel方法
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface TccTransaction {

    /**
     * Confirm方法名
     * 默认为当前方法名前缀为confirm
     *
     * @return Confirm方法名
     */
    String confirmMethod() default "";

    /**
     * Cancel方法名
     * 默认为当前方法名前缀为cancel
     *
     * @return Cancel方法名
     */
    String cancelMethod() default "";

    /**
     * 超时时间（毫秒）
     * 默认为30秒
     *
     * @return 超时时间
     */
    long timeout() default 30000;

    /**
     * 是否异步执行Confirm/Cancel
     *
     * @return 是否异步执行
     */
    boolean async() default false;

    /**
     * 最大重试次数
     * 当Confirm/Cancel执行失败时的重试次数
     *
     * @return 最大重试次数
     */
    int maxRetries() default 3;

    /**
     * 重试间隔（毫秒）
     *
     * @return 重试间隔
     */
    long retryInterval() default 1000;
}