package com.dtx.core;

/**
 * 分布式事务协议类型枚举
 */
public enum TransactionProtocol {
    /**
     * 两阶段提交协议
     */
    TWO_PHASE_COMMIT,
    
    /**
     * 三阶段提交协议
     */
    THREE_PHASE_COMMIT,
    
    /**
     * Try-Confirm-Cancel模式
     */
    TCC,
    
    /**
     * 本地事务（非分布式）
     */
    LOCAL
}