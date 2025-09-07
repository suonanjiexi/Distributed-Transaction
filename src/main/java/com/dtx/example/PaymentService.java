package com.dtx.example;

/**
 * 支付服务接口
 */
public interface PaymentService {

    /**
     * 处理支付（Try阶段）
     * 
     * @param paymentId 支付ID
     * @param amount 支付金额
     * @return 是否成功
     */
    boolean processPayment(String paymentId, java.math.BigDecimal amount);
    
    /**
     * 确认支付（Confirm阶段）
     * 
     * @param paymentId 支付ID
     * @return 是否成功
     */
    boolean confirmPayment(String paymentId);
    
    /**
     * 取消支付（Cancel阶段）
     * 
     * @param paymentId 支付ID
     * @return 是否成功
     */
    boolean cancelPayment(String paymentId);
}