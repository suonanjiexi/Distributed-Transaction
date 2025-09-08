package com.dtx.core;

import com.dtx.exception.TransactionException;

/**
 * 事务管理器接口
 * 负责管理分布式事务的生命周期
 */
public interface TransactionManager {
    
    /**
     * 开始事务
     * 根据指定的事务协议类型和超时时间开始一个新的分布式事务
     *
     * @param protocol 事务协议类型
     * @param timeout 超时时间（毫秒）
     * @return 事务上下文
     * @throws TransactionException 事务异常
     */
    TransactionContext begin(TransactionProtocol protocol, long timeout) throws TransactionException;
    
    /**
     * 开始事务（使用默认超时时间）
     *
     * @param protocol 事务协议类型
     * @return 事务上下文
     * @throws TransactionException 事务异常
     */
    default TransactionContext begin(TransactionProtocol protocol) throws TransactionException {
        return begin(protocol, 30000L); // 默认30秒超时
    }
    
    /**
     * 提交事务
     * 提交指定的事务
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void commit(TransactionContext context) throws TransactionException;
    
    /**
     * 回滚事务
     * 回滚指定的事务
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void rollback(TransactionContext context) throws TransactionException;
    
    /**
     * 注册事务参与者
     * 将指定的参与者注册到事务中
     *
     * @param context 事务上下文
     * @param participant 事务参与者
     * @throws TransactionException 事务异常
     */
    void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException;
    
    /**
     * 获取当前事务
     * 获取当前线程关联的事务上下文
     *
     * @return 事务上下文，如果没有事务则返回null
     */
    TransactionContext getCurrentTransaction();
    
    /**
     * 根据事务ID获取事务
     * 
     * @param transactionId 事务ID
     * @return 事务上下文，如果不存在则返回null
     */
    TransactionContext getTransaction(String transactionId);
    
    /**
     * 暂停事务
     * 暂停当前线程的事务，并返回事务上下文
     *
     * @return 被暂停的事务上下文
     */
    TransactionContext suspend();
    
    /**
     * 恢复事务
     * 恢复指定的事务到当前线程
     *
     * @param context 要恢复的事务上下文
     */
    void resume(TransactionContext context);
    
    /**
     * 获取事务状态
     * 
     * @param transactionId 事务ID
     * @return 事务状态
     */
    TransactionStatus getTransactionStatus(String transactionId);
    
    /**
     * 关闭事务管理器
     * 清理资源和关闭连接池等
     */
    void shutdown();
}