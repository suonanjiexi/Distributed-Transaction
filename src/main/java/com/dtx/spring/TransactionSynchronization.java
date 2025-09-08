package com.dtx.spring;

import com.dtx.core.TransactionContext;

/**
 * 事务同步器接口
 * 定义事务同步操作的回调方法
 */
public interface TransactionSynchronization {

    /**
     * 事务提交前回调
     *
     * @param context 事务上下文
     */
    default void beforeCommit(TransactionContext context) {
    }

    /**
     * 事务提交后回调
     *
     * @param context 事务上下文
     * @param status 提交状态（成功为true，失败为false）
     */
    default void afterCommit(TransactionContext context, boolean status) {
    }

    /**
     * 事务回滚前回调
     *
     * @param context 事务上下文
     */
    default void beforeRollback(TransactionContext context) {
    }

    /**
     * 事务回滚后回调
     *
     * @param context 事务上下文
     */
    default void afterRollback(TransactionContext context) {
    }

    /**
     * 事务完成后回调（无论提交或回滚）
     *
     * @param context 事务上下文
     */
    default void afterCompletion(TransactionContext context) {
    }
}