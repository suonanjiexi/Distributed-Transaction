package com.dtx.example;

import com.dtx.annotation.TccTransaction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 支付服务实现类
 */
@Service
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    /**
     * 模拟支付记录存储
     * 在实际应用中，这些数据应该存储在数据库中
     */
    private final Map<String, PaymentRecord> paymentRecords = new ConcurrentHashMap<>();
    
    @TccTransaction(confirmMethod = "confirmPayment", cancelMethod = "cancelPayment")
    @Override
    public boolean processPayment(String paymentId, BigDecimal amount) {
        log.info("Try phase - Processing payment: {}, amount: {}", paymentId, amount);
        
        try {
            // 检查支付ID是否有效
            if (paymentId == null || paymentId.isEmpty()) {
                log.error("Invalid payment ID");
                return false;
            }
            
            // 检查金额是否有效
            if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
                log.error("Invalid payment amount: {}", amount);
                return false;
            }
            
            // 模拟检查账户余额
            BigDecimal accountBalance = getAccountBalance("dummy-account");
            if (accountBalance.compareTo(amount) < 0) {
                log.error("Insufficient balance for payment: {}", paymentId);
                return false;
            }
            
            // 冻结资金（预留资源）
            PaymentRecord record = new PaymentRecord();
            record.setPaymentId(paymentId);
            record.setAmount(amount);
            record.setStatus(PaymentStatus.FROZEN);
            record.setCreateTime(System.currentTimeMillis());
            
            // 保存支付记录
            paymentRecords.put(paymentId, record);
            
            log.info("Try phase completed successfully for payment: {}", paymentId);
            return true;
        } catch (Exception e) {
            log.error("Error in Try phase for payment: {}", paymentId, e);
            return false;
        }
    }

    @Override
    public boolean confirmPayment(String paymentId) {
        log.info("Confirm phase - Confirming payment: {}", paymentId);
        
        try {
            // 获取支付记录
            PaymentRecord record = paymentRecords.get(paymentId);
            if (record == null) {
                log.warn("Payment record not found for confirmation: {}", paymentId);
                return false;
            }
            
            // 检查支付状态
            if (record.getStatus() != PaymentStatus.FROZEN) {
                log.warn("Payment is not in FROZEN state: {}, current state: {}", 
                        paymentId, record.getStatus());
                return false;
            }
            
            // 确认支付（实际扣款）
            record.setStatus(PaymentStatus.CONFIRMED);
            record.setUpdateTime(System.currentTimeMillis());
            paymentRecords.put(paymentId, record);
            
            // 模拟更新账户余额
            updateAccountBalance("dummy-account", record.getAmount().negate());
            
            log.info("Confirm phase completed successfully for payment: {}", paymentId);
            return true;
        } catch (Exception e) {
            log.error("Error in Confirm phase for payment: {}", paymentId, e);
            return false;
        }
    }

    @Override
    public boolean cancelPayment(String paymentId) {
        log.info("Cancel phase - Cancelling payment: {}", paymentId);
        
        try {
            // 获取支付记录
            PaymentRecord record = paymentRecords.get(paymentId);
            if (record == null) {
                log.warn("Payment record not found for cancellation: {}", paymentId);
                return true; // 幂等性处理，如果记录不存在，视为已取消
            }
            
            // 检查支付状态
            if (record.getStatus() == PaymentStatus.CANCELLED) {
                log.info("Payment already cancelled: {}", paymentId);
                return true; // 幂等性处理，如果已取消，返回成功
            }
            
            // 取消支付（解冻资金）
            record.setStatus(PaymentStatus.CANCELLED);
            record.setUpdateTime(System.currentTimeMillis());
            paymentRecords.put(paymentId, record);
            
            log.info("Cancel phase completed successfully for payment: {}", paymentId);
            return true;
        } catch (Exception e) {
            log.error("Error in Cancel phase for payment: {}", paymentId, e);
            return false;
        }
    }
    
    /**
     * 模拟获取账户余额
     * 
     * @param accountId 账户ID
     * @return 账户余额
     */
    private BigDecimal getAccountBalance(String accountId) {
        // 模拟账户余额，实际应用中应该从数据库获取
        return new BigDecimal("10000.00");
    }
    
    /**
     * 模拟更新账户余额
     * 
     * @param accountId 账户ID
     * @param amount 变动金额（正数为增加，负数为减少）
     */
    private void updateAccountBalance(String accountId, BigDecimal amount) {
        // 模拟更新账户余额，实际应用中应该更新数据库
        log.info("Updated account balance for {}: {}", accountId, amount);
    }
    
    /**
     * 支付记录类
     */
    private static class PaymentRecord {
        private String paymentId;
        private BigDecimal amount;
        private PaymentStatus status;
        private long createTime;
        private long updateTime;
        
        public String getPaymentId() {
            return paymentId;
        }
        
        public void setPaymentId(String paymentId) {
            this.paymentId = paymentId;
        }
        
        public BigDecimal getAmount() {
            return amount;
        }
        
        public void setAmount(BigDecimal amount) {
            this.amount = amount;
        }
        
        public PaymentStatus getStatus() {
            return status;
        }
        
        public void setStatus(PaymentStatus status) {
            this.status = status;
        }
        
        public long getCreateTime() {
            return createTime;
        }
        
        public void setCreateTime(long createTime) {
            this.createTime = createTime;
        }
        
        public long getUpdateTime() {
            return updateTime;
        }
        
        public void setUpdateTime(long updateTime) {
            this.updateTime = updateTime;
        }
    }
    
    /**
     * 支付状态枚举
     */
    private enum PaymentStatus {
        /**
         * 已冻结（Try阶段）
         */
        FROZEN,
        
        /**
         * 已确认（Confirm阶段）
         */
        CONFIRMED,
        
        /**
         * 已取消（Cancel阶段）
         */
        CANCELLED
    }
}