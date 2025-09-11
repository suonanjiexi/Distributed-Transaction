package com.dtx.participant;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.exception.TransactionException;

/**
 * TCC参与者接口
 * 定义TCC模式中参与者的行为
 */
public interface TccParticipant extends TransactionParticipant {
    
    /**
     * Try阶段
     * 尝试执行业务操作，预留资源
     *
     * @param context 事务上下文
     * @return 是否执行成功
     * @throws TransactionException 事务异常
     */
    boolean tryPhase(TransactionContext context) throws TransactionException;
    
    /**
     * Confirm阶段
     * 确认执行业务操作，实际使用资源
     *
     * @param context 事务上下文
     * @return 是否执行成功
     * @throws TransactionException 事务异常
     */
    boolean confirmPhase(TransactionContext context) throws TransactionException;
    
    /**
     * Cancel阶段
     * 取消执行业务操作，释放预留资源
     *
     * @param context 事务上下文
     * @return 是否执行成功
     * @throws TransactionException 事务异常
     */
    boolean cancelPhase(TransactionContext context) throws TransactionException;
    
    /**
     * 获取业务操作标识
     * 用于标识具体的业务操作，通常包含业务类型和业务ID
     *
     * @return 业务操作标识
     */
    String getBusinessAction();
    
    /**
     * 获取参与者状态
     *
     * @return 参与者状态
     */
    TccParticipantStatus getParticipantStatus();
    
    /**
     * 设置参与者状态
     *
     * @param status 参与者状态
     */
    void setParticipantStatus(TccParticipantStatus status);
    
    /**
     * 检查是否需要幂等性处理
     *
     * @return true表示需要幂等性处理
     */
    default boolean needsIdempotentHandling() {
        return true;
    }
    
    /**
     * 获取重试次数
     *
     * @return 重试次数，-1表示不重试
     */
    default int getRetryCount() {
        return 3;
    }
    
    /**
     * 获取重试间隔（毫秒）
     *
     * @return 重试间隔
     */
    default long getRetryInterval() {
        return 1000L;
    }
}