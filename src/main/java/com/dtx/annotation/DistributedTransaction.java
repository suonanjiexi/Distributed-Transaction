package com.dtx.annotation;

import com.dtx.core.TransactionProtocol;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 分布式事务注解
 * 用于标记需要在分布式事务中执行的方法
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface DistributedTransaction {

    /**
     * 事务协议类型
     *
     * @return 事务协议类型
     */
    TransactionProtocol protocol() default TransactionProtocol.TCC;

    /**
     * 事务超时时间（毫秒）
     * 默认30秒
     *
     * @return 超时时间
     */
    long timeout() default 30000;

    /**
     * 事务名称
     *
     * @return 事务名称
     */
    String name() default "";

    /**
     * 事务传播行为
     *
     * @return 传播行为
     */
    Propagation propagation() default Propagation.REQUIRED;

    /**
     * 是否只读事务
     *
     * @return 是否只读
     */
    boolean readOnly() default false;

    /**
     * 事务回滚异常类列表
     *
     * @return 回滚异常类数组
     */
    Class<? extends Throwable>[] rollbackFor() default {};

    /**
     * 事务不回滚异常类列表
     *
     * @return 不回滚异常类数组
     */
    Class<? extends Throwable>[] noRollbackFor() default {};
}