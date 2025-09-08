package com.dtx.example;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单实体类
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order {
    
    /**
     * 用于简单创建的构造函数
     */
    public Order(String orderId, String userId, BigDecimal amount) {
        this.orderId = orderId;
        this.userId = userId;
        this.amount = amount;
        this.status = OrderStatus.CREATED;
        this.createTime = LocalDateTime.now();
    }

    /**
     * 订单ID
     */
    private String orderId;
    
    /**
     * 用户ID
     */
    private String userId;
    
    /**
     * 产品ID
     */
    private String productId;
    
    /**
     * 支付ID
     */
    private String paymentId;
    
    /**
     * 订单数量
     */
    private int quantity;
    
    /**
     * 订单金额
     */
    private BigDecimal amount;
    
    /**
     * 订单状态
     */
    private OrderStatus status;
    
    /**
     * 创建时间
     */
    private LocalDateTime createTime;
    
    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
    
    /**
     * 订单状态枚举
     */
    public enum OrderStatus {
        /**
         * 已创建
         */
        CREATED,
        
        /**
         * 已支付
         */
        PAID,
        
        /**
         * 已发货
         */
        SHIPPED,
        
        /**
         * 已完成
         */
        COMPLETED,
        
        /**
         * 已取消
         */
        CANCELLED
    }
}