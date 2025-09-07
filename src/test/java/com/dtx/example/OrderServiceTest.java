package com.dtx.example;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 订单服务单元测试
 */
public class OrderServiceTest {

    @Mock
    private PaymentService paymentService;
    
    @Mock
    private InventoryService inventoryService;
    
    @InjectMocks
    private OrderService orderService;
    
    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);
    }
    
    @Test
    public void testCreateOrderSuccess() {
        // 准备测试数据
        Order order = createTestOrder(5);
        
        // 模拟依赖服务的行为
        when(paymentService.processPayment(anyString(), any(BigDecimal.class))).thenReturn(true);
        when(inventoryService.reduceStock(anyString(), anyInt())).thenReturn(true);
        
        // 执行测试
        boolean result = orderService.createOrder(order);
        
        // 验证结果
        assertTrue(result, "Order creation should succeed");
    }
    
    @Test
    public void testCreateOrderFailedDueToPayment() {
        // 准备测试数据
        Order order = createTestOrder(5);
        
        // 模拟依赖服务的行为 - 支付失败
        when(paymentService.processPayment(anyString(), any(BigDecimal.class))).thenReturn(false);
        
        // 执行测试
        boolean result = orderService.createOrder(order);
        
        // 验证结果
        assertFalse(result, "Order creation should fail due to payment failure");
    }
    
    @Test
    public void testCreateOrderFailedDueToInventory() {
        // 准备测试数据
        Order order = createTestOrder(1000); // 大量库存
        
        // 模拟依赖服务的行为 - 支付成功但库存不足
        when(paymentService.processPayment(anyString(), any(BigDecimal.class))).thenReturn(true);
        when(inventoryService.reduceStock(anyString(), anyInt())).thenReturn(false);
        
        // 执行测试
        boolean result = orderService.createOrder(order);
        
        // 验证结果
        assertFalse(result, "Order creation should fail due to insufficient inventory");
    }
    
    /**
     * 创建测试订单
     */
    private Order createTestOrder(int quantity) {
        return Order.builder()
                .orderId(UUID.randomUUID().toString())
                .userId("test-user")
                .productId("test-product")
                .paymentId(UUID.randomUUID().toString())
                .quantity(quantity)
                .amount(new BigDecimal(quantity * 100))
                .status(Order.OrderStatus.CREATED)
                .createTime(LocalDateTime.now())
                .build();
    }
}