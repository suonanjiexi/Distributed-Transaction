package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionStatus;

import java.util.List;

/**
 * 事务日志管理器接口
 * 负责记录和管理分布式事务的日志，支持事务恢复
 */
public interface TransactionLogManager {
    
    /**
     * 记录事务开始日志
     *
     * @param context 事务上下文
     */
    void logTransactionBegin(TransactionContext context);
    
    /**
     * 记录事务准备日志
     *
     * @param context 事务上下文
     */
    void logTransactionPrepare(TransactionContext context);
    
    /**
     * 记录事务提交日志
     *
     * @param context 事务上下文
     */
    void logTransactionCommit(TransactionContext context);
    
    /**
     * 记录事务回滚日志
     *
     * @param context 事务上下文
     */
    void logTransactionRollback(TransactionContext context);
    
    /**
     * 记录事务状态变更
     *
     * @param transactionId 事务ID
     * @param oldStatus 旧状态
     * @param newStatus 新状态
     */
    void logTransactionStatusChange(String transactionId, TransactionStatus oldStatus, TransactionStatus newStatus);
    
    /**
     * 获取未完成的事务列表
     * 用于事务恢复
     *
     * @return 未完成的事务列表
     */
    List<TransactionContext> getIncompleteTransactions();
    
    /**
     * 获取指定事务的日志
     *
     * @param transactionId 事务ID
     * @return 事务上下文，如果不存在则返回null
     */
    TransactionContext getTransactionLog(String transactionId);
    
    /**
     * 移除事务日志
     * 在事务完成后清理日志
     *
     * @param transactionId 事务ID
     */
    void removeTransactionLog(String transactionId);
    
    /**
     * 清理过期的事务日志
     * 定期清理已完成或超时的事务日志
     *
     * @param expiredHours 过期时间（小时）
     */
    void cleanExpiredLogs(int expiredHours);
    
    /**
     * 关闭日志管理器
     * 清理资源和关闭连接
     */
    void close();
}