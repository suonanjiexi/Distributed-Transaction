package com.dtx.example;

/**
 * 三阶段提交协议订单服务接口
 */
public interface ThreePcOrderService {

    /**
     * 创建订单并处理支付和库存
     * 使用三阶段提交协议的分布式事务
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    boolean createOrder(Order order);
    
    /**
     * 创建订单并模拟超时场景
     * 用于演示三阶段提交协议的超时处理机制
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    boolean createOrderWithTimeout(Order order);
}