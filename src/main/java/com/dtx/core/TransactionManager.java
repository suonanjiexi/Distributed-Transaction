package com.dtx.core;

import com.dtx.exception.TransactionException;

/**
 * 分布式事务管理器接口
 * 提供简化的API，高性能，易用性强
 */
public interface TransactionManager {
    
    // ================================ 核心事务管理 ================================
    
    /**
     * 开始事务
     *
     * @param protocol 事务协议类型
     * @param timeout 超时时间（毫秒）
     * @return 事务上下文
     * @throws TransactionException 事务异常
     */
    TransactionContext begin(TransactionProtocol protocol, long timeout) throws TransactionException;
    
    /**
     * 开始事务（使用默认超时时间30秒）
     *
     * @param protocol 事务协议类型
     * @return 事务上下文
     * @throws TransactionException 事务异常
     */
    default TransactionContext begin(TransactionProtocol protocol) throws TransactionException {
        return begin(protocol, 30000L);
    }
    
    /**
     * 提交事务
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void commit(TransactionContext context) throws TransactionException;
    
    /**
     * 回滚事务
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void rollback(TransactionContext context) throws TransactionException;
    
    /**
     * 注册事务参与者
     *
     * @param context 事务上下文
     * @param participant 事务参与者
     * @throws TransactionException 事务异常
     */
    void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException;
    
    // ================================ 事务查询和状态 ================================
    
    /**
     * 获取当前线程的事务上下文
     *
     * @return 事务上下文，如果没有事务则返回null
     */
    TransactionContext getCurrentTransaction();
    
    /**
     * 根据事务ID获取事务上下文
     *
     * @param transactionId 事务ID
     * @return 事务上下文，如果不存在则返回null
     */
    TransactionContext getTransaction(String transactionId);
    
    /**
     * 获取当前线程的事务ID
     *
     * @return 当前事务ID，如果没有事务则返回null
     */
    default String getCurrentTransactionId() {
        TransactionContext context = getCurrentTransaction();
        return context != null ? context.getTransactionId() : null;
    }
    
    /**
     * 获取事务状态
     *
     * @param transactionId 事务ID
     * @return 事务状态
     */
    TransactionStatus getTransactionStatus(String transactionId);
    
    // ================================ 事务传播控制 ================================
    
    /**
     * 暂停当前线程的事务
     *
     * @return 被暂停的事务上下文
     */
    TransactionContext suspend();
    
    /**
     * 恢复事务到当前线程
     *
     * @param context 要恢复的事务上下文
     */
    void resume(TransactionContext context);
    
    // ================================ 扩展功能 ================================
    
    /**
     * 开始子事务
     *
     * @param parentTransactionId 父事务ID
     * @param protocol 事务协议
     * @param timeout 超时时间
     * @return 子事务上下文
     * @throws TransactionException 事务异常
     */
    TransactionContext beginChildTransaction(String parentTransactionId, TransactionProtocol protocol, long timeout) throws TransactionException;
    
    /**
     * 通过事务ID提交事务
     *
     * @param transactionId 事务ID
     * @throws TransactionException 事务异常
     */
    void commit(String transactionId) throws TransactionException;
    
    /**
     * 通过事务ID回滚事务
     *
     * @param transactionId 事务ID
     * @throws TransactionException 事务异常
     */
    void rollback(String transactionId) throws TransactionException;
    
    // ================================ 生命周期管理 ================================
    
    /**
     * 关闭事务管理器，清理所有资源
     */
    void shutdown();
    
    /**
     * 检查事务管理器是否已关闭
     *
     * @return true如果已关闭，false如果正在运行
     */
    default boolean isShutdown() {
        return false;
    }
}