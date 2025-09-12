package com.dtx.core;

/**
 * 分布式事务状态枚举
 * 支持2PC、3PC、TCC等协议的完整状态生命周期
 */
public enum TransactionStatus {
    
    // ================================ 通用状态 ================================
    
    /**
     * 事务初始化
     */
    INIT,
    
    /**
     * 事务活跃状态（正在执行中）
     */
    ACTIVE,
    
    /**
     * 事务已提交
     */
    COMMITTED,
    
    /**
     * 事务已回滚
     */
    ROLLED_BACK,
    
    /**
     * 事务超时
     */
    TIMEOUT,
    
    /**
     * 事务未知状态
     */
    UNKNOWN,
    
    // ================================ 2PC/3PC协议状态 ================================
    
    /**
     * 事务准备中（2PC和3PC的准备阶段）
     */
    PREPARING,
    
    /**
     * 事务已准备（2PC和3PC的准备完成状态）
     */
    PREPARED,
    
    /**
     * 事务预提交（3PC专用状态）
     */
    PRE_COMMIT,
    
    /**
     * 事务提交中
     */
    COMMITTING,
    
    /**
     * 事务回滚中
     */
    ROLLING_BACK,
    
    // ================================ TCC协议专用状态 ================================
    
    /**
     * TCC Try阶段执行中
     */
    TRYING,
    
    /**
     * TCC Try阶段成功完成
     */
    TRIED,
    
    /**
     * TCC Try阶段失败
     */
    TRY_FAILED,
    
    /**
     * TCC Confirm阶段执行中
     */
    CONFIRMING,
    
    /**
     * TCC Confirm阶段成功完成
     */
    CONFIRMED,
    
    /**
     * TCC Confirm阶段失败
     */
    CONFIRM_FAILED,
    
    /**
     * TCC Cancel阶段执行中
     */
    CANCELLING,
    
    /**
     * TCC Cancel阶段成功完成
     */
    CANCELLED,
    
    /**
     * TCC Cancel阶段失败
     */
    CANCEL_FAILED,
    
    // ================================ 失败状态 ================================
    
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
    ROLLBACK_FAILED;
    
    // ================================ 状态查询方法 ================================
    
    /**
     * 检查是否为终态（不可再变更的状态）
     *
     * @return true如果是终态
     */
    public boolean isTerminalState() {
        return this == COMMITTED || 
               this == ROLLED_BACK || 
               this == CONFIRMED || 
               this == CANCELLED ||
               this == COMMIT_FAILED ||
               this == ROLLBACK_FAILED ||
               this == CONFIRM_FAILED ||
               this == CANCEL_FAILED ||
               this == TIMEOUT;
    }
    
    /**
     * 检查是否为成功状态
     *
     * @return true如果事务成功
     */
    public boolean isSuccess() {
        return this == COMMITTED || this == CONFIRMED;
    }
    
    /**
     * 检查是否为失败状态
     *
     * @return true如果事务失败
     */
    public boolean isFailure() {
        return this == ROLLED_BACK || 
               this == CANCELLED ||
               this == COMMIT_FAILED ||
               this == ROLLBACK_FAILED ||
               this == CONFIRM_FAILED ||
               this == CANCEL_FAILED ||
               this == PREPARE_FAILED ||
               this == TRY_FAILED ||
               this == TIMEOUT;
    }
    
    /**
     * 检查是否为进行中状态
     *
     * @return true如果事务正在进行中
     */
    public boolean isActive() {
        return !isTerminalState() && this != UNKNOWN;
    }
    
    /**
     * 检查是否可以提交
     *
     * @return true如果可以提交
     */
    public boolean canCommit() {
        return this == PREPARED || this == TRIED;
    }
    
    /**
     * 检查是否可以回滚
     *
     * @return true如果可以回滚
     */
    public boolean canRollback() {
        return isActive() && this != COMMITTING && this != CONFIRMING;
    }
}