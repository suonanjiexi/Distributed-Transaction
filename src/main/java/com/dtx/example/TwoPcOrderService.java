package com.dtx.example;

/**
 * 两阶段提交协议订单服务接口
 */
public interface TwoPcOrderService {

    /**
     * 创建订单并处理支付和库存
     * 使用两阶段提交协议的分布式事务
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    boolean createOrder(Order order);
    
    /**
     * 创建订单并模拟准备阶段失败场景
     * 用于演示两阶段提交协议的回滚机制
     * 
     * @param order 订单信息
     * @return 是否成功
     */
    boolean createOrderWithPrepareFailure(Order order);
}