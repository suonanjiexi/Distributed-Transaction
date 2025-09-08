package com.dtx.example;

import com.dtx.annotation.DistributedTransaction;
import com.dtx.core.TransactionProtocol;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 两阶段提交协议订单服务实现类
 */
@Service
@Slf4j
public class TwoPcOrderServiceImpl implements TwoPcOrderService {

    @Autowired
    private PaymentService paymentService;
    
    @Autowired
    private InventoryService inventoryService;
    
    /**
     * 创建订单并处理支付和库存
     * 使用两阶段提交协议的分布式事务
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    @DistributedTransaction(protocol = TransactionProtocol.TWO_PHASE_COMMIT, timeout = 10000)
    @Override
    public boolean createOrder(Order order) {
        log.info("Creating order with 2PC protocol: {}", order.getOrderId());
        
        // 1. 保存订单信息
        boolean orderCreated = saveOrder(order);
        if (!orderCreated) {
            log.error("Failed to create order: {}", order.getOrderId());
            return false;
        }
        
        // 2. 处理支付
        boolean paymentProcessed = paymentService.processPayment(order.getPaymentId(), order.getAmount());
        if (!paymentProcessed) {
            log.error("Failed to process payment for order: {}", order.getOrderId());
            return false;
        }
        
        // 3. 减少库存
        boolean stockReduced = inventoryService.reduceStock(order.getProductId(), order.getQuantity());
        if (!stockReduced) {
            log.error("Failed to reduce stock for order: {}", order.getOrderId());
            return false;
        }
        
        log.info("Order created successfully with 2PC protocol: {}", order.getOrderId());
        return true;
    }
    
    /**
     * 创建订单并模拟准备阶段失败场景
     * 用于演示两阶段提交协议的回滚机制
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    @DistributedTransaction(protocol = TransactionProtocol.TWO_PHASE_COMMIT, timeout = 10000)
    @Override
    public boolean createOrderWithPrepareFailure(Order order) {
        log.info("Creating order with 2PC protocol and simulating prepare failure: {}", order.getOrderId());
        
        // 1. 保存订单信息
        boolean orderCreated = saveOrder(order);
        if (!orderCreated) {
            log.error("Failed to create order: {}", order.getOrderId());
            return false;
        }
        
        // 2. 处理支付
        boolean paymentProcessed = paymentService.processPayment(order.getPaymentId(), order.getAmount());
        if (!paymentProcessed) {
            log.error("Failed to process payment for order: {}", order.getOrderId());
            return false;
        }
        
        // 3. 模拟准备阶段失败
        log.info("Simulating prepare phase failure...");
        throw new RuntimeException("Simulated prepare phase failure for order: " + order.getOrderId());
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