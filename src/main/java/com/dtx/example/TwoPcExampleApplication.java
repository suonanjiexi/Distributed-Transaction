package com.dtx.example;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 两阶段提交协议示例应用程序
 */
@SpringBootApplication
@Slf4j
public class TwoPcExampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(TwoPcExampleApplication.class, args);
    }
    
    @Bean
    public CommandLineRunner commandLineRunner(TwoPcOrderService orderService) {
        return args -> {
            log.info("Starting 2PC distributed transaction example application");
            
            // 创建一个成功的订单
            createSuccessfulOrder(orderService);
            
            // 创建一个失败的订单（库存不足）
            createFailedOrder(orderService);
            
            // 模拟准备阶段失败场景
            simulatePrepareFailureScenario(orderService);
            
            log.info("2PC example application completed");
        };
    }
    
    /**
     * 创建一个成功的订单示例
     */
    private void createSuccessfulOrder(TwoPcOrderService orderService) {
        log.info("Creating a successful order with 2PC protocol...");
        
        Order order = Order.builder()
                .orderId(UUID.randomUUID().toString())
                .userId("user-123")
                .productId("product-1")
                .paymentId(UUID.randomUUID().toString())
                .quantity(5)
                .amount(new BigDecimal("500.00"))
                .status(Order.OrderStatus.CREATED)
                .createTime(LocalDateTime.now())
                .build();
        
        boolean result = orderService.createOrder(order);
        
        log.info("Order creation result: {}", result ? "SUCCESS" : "FAILED");
    }
    
    /**
     * 创建一个失败的订单示例（库存不足）
     */
    private void createFailedOrder(TwoPcOrderService orderService) {
        log.info("Creating an order that will fail due to insufficient stock with 2PC protocol...");
        
        Order order = Order.builder()
                .orderId(UUID.randomUUID().toString())
                .userId("user-456")
                .productId("product-1") // 使用同一个产品
                .paymentId(UUID.randomUUID().toString())
                .quantity(1000) // 请求大量库存，超过可用数量
                .amount(new BigDecimal("100000.00"))
                .status(Order.OrderStatus.CREATED)
                .createTime(LocalDateTime.now())
                .build();
        
        boolean result = orderService.createOrder(order);
        
        log.info("Order creation result: {}", result ? "SUCCESS" : "FAILED");
    }
    
    /**
     * 模拟准备阶段失败场景
     */
    private void simulatePrepareFailureScenario(TwoPcOrderService orderService) {
        log.info("Simulating prepare phase failure scenario with 2PC protocol...");
        
        Order order = Order.builder()
                .orderId(UUID.randomUUID().toString())
                .userId("user-789")
                .productId("product-3")
                .paymentId(UUID.randomUUID().toString())
                .quantity(10)
                .amount(new BigDecimal("1000.00"))
                .status(Order.OrderStatus.CREATED)
                .createTime(LocalDateTime.now())
                .build();
        
        boolean result = orderService.createOrderWithPrepareFailure(order);
        
        log.info("Order creation with prepare failure result: {}", result ? "SUCCESS" : "FAILED");
    }
}