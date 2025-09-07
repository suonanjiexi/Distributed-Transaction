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
 * 示例应用程序，展示分布式事务框架的使用
 */
@SpringBootApplication
@Slf4j
public class ExampleApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExampleApplication.class, args);
    }
    
    @Bean
    public CommandLineRunner commandLineRunner(OrderService orderService) {
        return args -> {
            log.info("Starting distributed transaction example application");
            
            // 创建一个成功的订单
            createSuccessfulOrder(orderService);
            
            // 创建一个失败的订单（库存不足）
            createFailedOrder(orderService);
            
            log.info("Example application completed");
        };
    }
    
    /**
     * 创建一个成功的订单示例
     */
    private void createSuccessfulOrder(OrderService orderService) {
        log.info("Creating a successful order...");
        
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
    private void createFailedOrder(OrderService orderService) {
        log.info("Creating an order that will fail due to insufficient stock...");
        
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
}