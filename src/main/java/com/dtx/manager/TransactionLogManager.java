package com.dtx.manager;

import com.dtx.core.TransactionContext;

import java.util.List;

/**
 * 事务日志管理器接口
 * 负责记录和管理分布式事务的日志
 */
public interface TransactionLogManager {

    /**
     * 记录事务开始
     *
     * @param context 事务上下文
     * @return 是否记录成功
     */
    boolean logTransactionBegin(TransactionContext context);

    /**
     * 记录事务状态变更
     *
     * @param context 事务上下文
     * @return 是否记录成功
     */
    boolean logTransactionStatusChange(TransactionContext context);

    /**
     * 记录事务结束（提交或回滚）
     *
     * @param context 事务上下文
     * @return 是否记录成功
     */
    boolean logTransactionEnd(TransactionContext context);

    /**
     * 获取事务上下文
     *
     * @param transactionId 事务ID
     * @return 事务上下文，如果不存在则返回null
     */
    TransactionContext getTransactionContext(String transactionId);

    /**
     * 获取未完成的事务列表
     * 用于系统重启后恢复未完成的事务
     *
     * @return 未完成的事务上下文列表
     */
    List<TransactionContext> getUnfinishedTransactions();

    /**
     * 清理已完成的事务日志
     *
     * @param beforeTime 清理该时间点之前的事务日志
     * @return 清理的事务数量
     */
    int cleanupTransactionLogs(long beforeTime);
}