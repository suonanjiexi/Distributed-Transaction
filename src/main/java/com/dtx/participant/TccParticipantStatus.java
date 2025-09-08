package com.dtx.participant;

/**
 * TCC参与者状态枚举
 * 定义TCC模式中参与者的状态
 */
public enum TccParticipantStatus {
    /**
     * 初始状态
     */
    INIT,
    
    /**
     * Try阶段执行中
     */
    TRYING,
    
    /**
     * Try阶段成功
     */
    TRIED,
    
    /**
     * Try阶段失败
     */
    TRY_FAILED,
    
    /**
     * Confirm阶段执行中
     */
    CONFIRMING,
    
    /**
     * Confirm阶段成功
     */
    CONFIRMED,
    
    /**
     * Confirm阶段失败
     */
    CONFIRM_FAILED,
    
    /**
     * Cancel阶段执行中
     */
    CANCELLING,
    
    /**
     * Cancel阶段成功
     */
    CANCELLED,
    
    /**
     * Cancel阶段失败
     */
    CANCEL_FAILED
}