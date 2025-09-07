package com.dtx.example;

/**
 * 库存服务接口
 */
public interface InventoryService {

    /**
     * 减少库存（Try阶段）
     * 
     * @param productId 产品ID
     * @param quantity 数量
     * @return 是否成功
     */
    boolean reduceStock(String productId, int quantity);
    
    /**
     * 确认减少库存（Confirm阶段）
     * 
     * @param productId 产品ID
     * @param quantity 数量
     * @return 是否成功
     */
    boolean confirmReduceStock(String productId, int quantity);
    
    /**
     * 取消减少库存（Cancel阶段）
     * 
     * @param productId 产品ID
     * @param quantity 数量
     * @return 是否成功
     */
    boolean cancelReduceStock(String productId, int quantity);
}