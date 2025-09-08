package com.dtx.example;

import com.dtx.core.*;
import com.dtx.annotation.DistributedTransaction;
import com.dtx.monitor.TransactionMonitor;
import com.dtx.participant.DatabaseTransactionParticipant;
import com.dtx.datasource.MySqlDatabaseAdapter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 分布式事务框架完整示例应用
 * 演示电商订单处理场景中的分布式事务使用
 */
@SpringBootApplication
public class DistributedTransactionDemoApplication implements CommandLineRunner {
    
    @Autowired
    private OrderService orderService;
    
    @Autowired
    private TransactionManager transactionManager;
    
    public static void main(String[] args) {
        SpringApplication.run(DistributedTransactionDemoApplication.class, args);
    }
    
    @Override
    public void run(String... args) throws Exception {
        System.out.println("========================================");
        System.out.println("分布式事务框架演示开始");
        System.out.println("========================================");
        
        // 演示不同的事务协议
        demonstrateTwoPhaseCommit();
        demonstrateThreePhaseCommit();
        demonstrateTccPattern();
        demonstrateConcurrentTransactions();
        demonstrateTransactionRollback();
        
        // 输出监控统计
        printMonitoringStats();
        
        System.out.println("========================================");
        System.out.println("分布式事务框架演示结束");
        System.out.println("========================================");
    }
    
    /**
     * 演示两阶段提交协议
     */
    private void demonstrateTwoPhaseCommit() {
        System.out.println("\n=== 两阶段提交协议演示 ===");
        
        try {
            Order order = new Order("ORD001", "用户001", new BigDecimal("199.99"));
            boolean result = orderService.createOrderWith2PC(order);
            System.out.println("2PC事务结果: " + (result ? "成功" : "失败"));
        } catch (Exception e) {
            System.out.println("2PC事务异常: " + e.getMessage());
        }
    }
    
    /**
     * 演示三阶段提交协议
     */
    private void demonstrateThreePhaseCommit() {
        System.out.println("\n=== 三阶段提交协议演示 ===");
        
        try {
            Order order = new Order("ORD002", "用户002", new BigDecimal("299.99"));
            boolean result = orderService.createOrderWith3PC(order);
            System.out.println("3PC事务结果: " + (result ? "成功" : "失败"));
        } catch (Exception e) {
            System.out.println("3PC事务异常: " + e.getMessage());
        }
    }
    
    /**
     * 演示TCC模式
     */
    private void demonstrateTccPattern() {
        System.out.println("\n=== TCC模式演示 ===");
        
        try {
            Order order = new Order("ORD003", "用户003", new BigDecimal("399.99"));
            boolean result = orderService.createOrderWithTCC(order);
            System.out.println("TCC事务结果: " + (result ? "成功" : "失败"));
        } catch (Exception e) {
            System.out.println("TCC事务异常: " + e.getMessage());
        }
    }
    
    /**
     * 演示并发事务处理
     */
    private void demonstrateConcurrentTransactions() {
        System.out.println("\n=== 并发事务演示 ===");
        
        ExecutorService executor = Executors.newFixedThreadPool(5);
        CompletableFuture<Void>[] futures = new CompletableFuture[10];
        
        for (int i = 0; i < 10; i++) {
            final int orderId = i + 1;
            futures[i] = CompletableFuture.runAsync(() -> {
                try {
                    Order order = new Order("ORD_CONCURRENT_" + orderId, 
                                          "用户" + orderId, 
                                          new BigDecimal("99.99"));
                    orderService.createOrderWith2PC(order);
                    System.out.println("并发订单 " + orderId + " 处理完成");
                } catch (Exception e) {
                    System.out.println("并发订单 " + orderId + " 处理失败: " + e.getMessage());
                }
            }, executor);
        }
        
        try {
            CompletableFuture.allOf(futures).get();
            System.out.println("所有并发事务处理完成");
        } catch (Exception e) {
            System.out.println("并发事务处理异常: " + e.getMessage());
        }
        
        executor.shutdown();
    }
    
    /**
     * 演示事务回滚
     */
    private void demonstrateTransactionRollback() {
        System.out.println("\n=== 事务回滚演示 ===");
        
        try {
            // 创建一个会导致回滚的订单（库存不足）
            Order order = new Order("ORD_ROLLBACK", "用户回滚", new BigDecimal("999999.99"));
            boolean result = orderService.createOrderWithRollback(order);
            System.out.println("回滚事务结果: " + (result ? "成功" : "失败"));
        } catch (Exception e) {
            System.out.println("回滚事务预期异常: " + e.getMessage());
        }
    }
    
    /**
     * 输出监控统计信息
     */
    private void printMonitoringStats() {
        System.out.println("\n=== 事务监控统计 ===");
        TransactionMonitor.TransactionStats stats = TransactionMonitor.getInstance().getTransactionStats();
        System.out.println(stats);
    }
}

/**
 * 订单服务示例
 */
@Service
class OrderService {
    
    @Autowired
    private TransactionManager transactionManager;
    
    @Autowired
    private DataSource dataSource;
    
    /**
     * 使用两阶段提交创建订单
     */
    @DistributedTransaction(protocol = TransactionProtocol.TWO_PHASE_COMMIT)
    public boolean createOrderWith2PC(Order order) throws Exception {
        System.out.println("开始2PC订单创建: " + order.getOrderId());
        
        TransactionContext context = transactionManager.getCurrentTransaction();
        if (context == null) {
            context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 30000);
        }
        
        try {
            // 注册订单服务参与者
            DatabaseTransactionParticipant orderParticipant = new DatabaseTransactionParticipant(
                    "order-service", dataSource, new MySqlDatabaseAdapter());
            transactionManager.registerParticipant(context, orderParticipant);
            
            // 注册库存服务参与者
            DatabaseTransactionParticipant inventoryParticipant = new DatabaseTransactionParticipant(
                    "inventory-service", dataSource, new MySqlDatabaseAdapter());
            transactionManager.registerParticipant(context, inventoryParticipant);
            
            // 注册支付服务参与者
            DatabaseTransactionParticipant paymentParticipant = new DatabaseTransactionParticipant(
                    "payment-service", dataSource, new MySqlDatabaseAdapter());
            transactionManager.registerParticipant(context, paymentParticipant);
            
            // 模拟业务逻辑
            createOrderRecord(order);
            updateInventory(order);
            processPayment(order);
            
            transactionManager.commit(context);
            System.out.println("2PC订单创建成功: " + order.getOrderId());
            return true;
            
        } catch (Exception e) {
            transactionManager.rollback(context);
            System.out.println("2PC订单创建失败: " + order.getOrderId() + " 原因: " + e.getMessage());
            throw e;
        }
    }
    
    /**
     * 使用三阶段提交创建订单
     */
    @DistributedTransaction(protocol = TransactionProtocol.THREE_PHASE_COMMIT)
    public boolean createOrderWith3PC(Order order) throws Exception {
        System.out.println("开始3PC订单创建: " + order.getOrderId());
        
        TransactionContext context = transactionManager.begin(TransactionProtocol.THREE_PHASE_COMMIT, 30000);
        
        try {
            // 类似2PC，但使用3PC协议
            DatabaseTransactionParticipant orderParticipant = new DatabaseTransactionParticipant(
                    "order-service-3pc", dataSource, new MySqlDatabaseAdapter());
            transactionManager.registerParticipant(context, orderParticipant);
            
            // 模拟业务逻辑
            createOrderRecord(order);
            updateInventory(order);
            processPayment(order);
            
            transactionManager.commit(context);
            System.out.println("3PC订单创建成功: " + order.getOrderId());
            return true;
            
        } catch (Exception e) {
            transactionManager.rollback(context);
            System.out.println("3PC订单创建失败: " + order.getOrderId() + " 原因: " + e.getMessage());
            throw e;
        }
    }
    
    /**
     * 使用TCC模式创建订单
     */
    @DistributedTransaction(protocol = TransactionProtocol.TCC)
    public boolean createOrderWithTCC(Order order) throws Exception {
        System.out.println("开始TCC订单创建: " + order.getOrderId());
        
        TransactionContext context = transactionManager.begin(TransactionProtocol.TCC, 30000);
        
        try {
            // TCC模式参与者
            TccOrderParticipant tccParticipant = new TccOrderParticipant(order);
            transactionManager.registerParticipant(context, tccParticipant);
            
            transactionManager.commit(context);
            System.out.println("TCC订单创建成功: " + order.getOrderId());
            return true;
            
        } catch (Exception e) {
            transactionManager.rollback(context);
            System.out.println("TCC订单创建失败: " + order.getOrderId() + " 原因: " + e.getMessage());
            throw e;
        }
    }
    
    /**
     * 创建会回滚的订单（演示回滚机制）
     */
    public boolean createOrderWithRollback(Order order) throws Exception {
        System.out.println("开始回滚示例订单创建: " + order.getOrderId());
        
        TransactionContext context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 30000);
        
        try {
            DatabaseTransactionParticipant participant = new DatabaseTransactionParticipant(
                    "rollback-test", dataSource, new MySqlDatabaseAdapter());
            transactionManager.registerParticipant(context, participant);
            
            // 模拟库存不足异常
            if (order.getAmount().compareTo(new BigDecimal("1000")) > 0) {
                throw new RuntimeException("库存不足，无法创建订单");
            }
            
            transactionManager.commit(context);
            return true;
            
        } catch (Exception e) {
            transactionManager.rollback(context);
            throw e;
        }
    }
    
    private void createOrderRecord(Order order) {
        System.out.println("创建订单记录: " + order.getOrderId());
        // 模拟订单创建逻辑
    }
    
    private void updateInventory(Order order) {
        System.out.println("更新库存: " + order.getOrderId());
        // 模拟库存更新逻辑
    }
    
    private void processPayment(Order order) {
        System.out.println("处理支付: " + order.getOrderId());
        // 模拟支付处理逻辑
    }
}

/**
 * TCC订单参与者示例
 */
class TccOrderParticipant implements TransactionParticipant {
    
    private final Order order;
    
    public TccOrderParticipant(Order order) {
        this.order = order;
    }
    
    @Override
    public String getParticipantId() {
        return "tcc-order-" + order.getOrderId();
    }
    
    @Override
    public String getResourceUrl() {
        return "tcc://order-service";
    }
    
    @Override
    public boolean prepare(TransactionContext context) {
        // Try阶段：预留资源
        System.out.println("TCC Try: 预留订单资源 " + order.getOrderId());
        return true;
    }
    
    @Override
    public boolean commit(TransactionContext context) {
        // Confirm阶段：确认执行
        System.out.println("TCC Confirm: 确认订单 " + order.getOrderId());
        return true;
    }
    
    @Override
    public boolean rollback(TransactionContext context) {
        // Cancel阶段：取消预留
        System.out.println("TCC Cancel: 取消订单 " + order.getOrderId());
        return true;
    }
}