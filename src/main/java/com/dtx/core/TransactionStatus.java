package com.dtx.core;

/**
 * 分布式事务状态枚举
 */
public enum TransactionStatus {
    /**
     * 事务初始化
     */
    INIT,
    
    /**
     * 事务准备中（用于2PC和3PC的准备阶段）
     */
    PREPARING,
    
    /**
     * 事务已准备（用于2PC和3PC的准备完成状态）
     */
    PREPARED,
    
    /**
     * 事务预提交（用于3PC的预提交阶段）
     */
    PRE_COMMIT,
    
    /**
     * 事务尝试阶段（用于TCC的Try阶段）
     */
    TRYING,
    
    /**
     * 事务确认阶段（用于TCC的Confirm阶段）
     */
    CONFIRMING,
    
    /**
     * 事务取消阶段（用于TCC的Cancel阶段）
     */
    CANCELLING,
    
    /**
     * 事务提交中
     */
    COMMITTING,
    
    /**
     * 事务回滚中
     */
    ROLLING_BACK,
    
    /**
     * 事务已提交
     */
    COMMITTED,
    
    /**
     * 事务已回滚
     */
    ROLLED_BACK,
    
    /**
     * 事务准备失败
     */
    PREPARE_FAILED,
    
    /**
     * 事务提交失败
     */
    COMMIT_FAILED,
    
    /**
     * 事务回滚失败
     */
    ROLLBACK_FAILED,
    
    /**
     * 事务超时
     */
    TIMEOUT,
    
    /**
     * 事务未知状态（可能由于网络问题等导致状态未知）
     */
    UNKNOWN
}