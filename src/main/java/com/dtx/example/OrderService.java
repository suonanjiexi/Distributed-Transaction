package com.dtx.example;

import com.dtx.annotation.DistributedTransaction;
import com.dtx.core.TransactionProtocol;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 订单服务示例，展示如何使用分布式事务框架
 */
@Service
@Slf4j
public class OrderService {

    @Autowired
    private PaymentService paymentService;
    
    @Autowired
    private InventoryService inventoryService;
    
    /**
     * 创建订单并处理支付和库存
     * 使用TCC模式的分布式事务
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    @DistributedTransaction(protocol = TransactionProtocol.TCC, timeout = 10000)
    public boolean createOrder(Order order) {
        log.info("Creating order: {}", order.getOrderId());
        
        // 1. 保存订单信息
        boolean orderCreated = saveOrder(order);
        if (!orderCreated) {
            log.error("Failed to create order: {}", order.getOrderId());
            return false;
        }
        
        // 2. 处理支付（TCC模式）
        boolean paymentProcessed = paymentService.processPayment(order.getPaymentId(), order.getAmount());
        if (!paymentProcessed) {
            log.error("Failed to process payment for order: {}", order.getOrderId());
            return false;
        }
        
        // 3. 减少库存（TCC模式）
        boolean stockReduced = inventoryService.reduceStock(order.getProductId(), order.getQuantity());
        if (!stockReduced) {
            log.error("Failed to reduce stock for order: {}", order.getOrderId());
            return false;
        }
        
        log.info("Order created successfully: {}", order.getOrderId());
        return true;
    }
    
    /**
     * 保存订单信息到数据库
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    private boolean saveOrder(Order order) {
        try {
            // 模拟保存订单到数据库
            log.info("Saving order to database: {}", order.getOrderId());
            return true;
        } catch (Exception e) {
            log.error("Error saving order: {}", order.getOrderId(), e);
            return false;
        }
    }
}