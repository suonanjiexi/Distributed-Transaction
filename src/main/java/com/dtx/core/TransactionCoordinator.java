package com.dtx.core;

import com.dtx.exception.TransactionException;

/**
 * 事务协调器接口
 * 负责协调分布式事务的各个参与者，实现不同的事务协议
 */
public interface TransactionCoordinator {
    
    /**
     * 获取协调器支持的事务协议类型
     *
     * @return 事务协议类型
     */
    TransactionProtocol getProtocol();
    
    /**
     * 开始事务
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void begin(TransactionContext context) throws TransactionException;
    
    /**
     * 提交事务
     * 协调所有参与者完成事务提交
     *
     * @param context 事务上下文
     * @return 是否提交成功
     * @throws TransactionException 事务异常
     */
    boolean commit(TransactionContext context) throws TransactionException;
    
    /**
     * 回滚事务
     * 协调所有参与者完成事务回滚
     *
     * @param context 事务上下文
     * @return 是否回滚成功
     * @throws TransactionException 事务异常
     */
    boolean rollback(TransactionContext context) throws TransactionException;
    
    /**
     * 注册事务参与者
     *
     * @param context 事务上下文
     * @param participant 事务参与者
     * @throws TransactionException 事务异常
     */
    void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException;
    
    /**
     * 处理事务超时
     * 当事务超时时的处理逻辑
     *
     * @param context 事务上下文
     * @throws TransactionException 事务异常
     */
    void handleTimeout(TransactionContext context) throws TransactionException;
}