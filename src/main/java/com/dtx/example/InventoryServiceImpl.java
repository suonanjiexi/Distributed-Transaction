package com.dtx.example;

import com.dtx.annotation.TccTransaction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 库存服务实现类
 */
@Service
@Slf4j
public class InventoryServiceImpl implements InventoryService {

    /**
     * 模拟产品库存存储
     * 在实际应用中，这些数据应该存储在数据库中
     */
    private final Map<String, Integer> productInventory = new ConcurrentHashMap<>();
    
    /**
     * 模拟冻结的库存记录
     * 在实际应用中，这些数据应该存储在数据库中
     */
    private final Map<String, StockReservation> reservations = new ConcurrentHashMap<>();
    
    /**
     * 构造函数，初始化一些测试数据
     */
    public InventoryServiceImpl() {
        // 初始化一些测试数据
        productInventory.put("product-1", 100);
        productInventory.put("product-2", 200);
        productInventory.put("product-3", 300);
    }
    
    @TccTransaction(confirmMethod = "confirmReduceStock", cancelMethod = "cancelReduceStock")
    @Override
    public boolean reduceStock(String productId, int quantity) {
        log.info("Try phase - Reducing stock for product: {}, quantity: {}", productId, quantity);
        
        try {
            // 检查参数
            if (productId == null || productId.isEmpty()) {
                log.error("Invalid product ID");
                return false;
            }
            
            if (quantity <= 0) {
                log.error("Invalid quantity: {}", quantity);
                return false;
            }
            
            // 检查产品是否存在
            if (!productInventory.containsKey(productId)) {
                log.error("Product not found: {}", productId);
                return false;
            }
            
            // 检查库存是否足够
            int currentStock = productInventory.get(productId);
            if (currentStock < quantity) {
                log.error("Insufficient stock for product: {}, current: {}, requested: {}", 
                        productId, currentStock, quantity);
                return false;
            }
            
            // 创建库存预留记录
            String reservationId = generateReservationId(productId, quantity);
            StockReservation reservation = new StockReservation();
            reservation.setReservationId(reservationId);
            reservation.setProductId(productId);
            reservation.setQuantity(quantity);
            reservation.setStatus(ReservationStatus.RESERVED);
            reservation.setCreateTime(System.currentTimeMillis());
            
            // 保存预留记录
            reservations.put(reservationId, reservation);
            
            // 冻结库存（预留资源）
            productInventory.put(productId, currentStock - quantity);
            
            log.info("Try phase completed successfully for product: {}, reservation: {}", 
                    productId, reservationId);
            return true;
        } catch (Exception e) {
            log.error("Error in Try phase for product: {}", productId, e);
            return false;
        }
    }

    @Override
    public boolean confirmReduceStock(String productId, int quantity) {
        log.info("Confirm phase - Confirming stock reduction for product: {}, quantity: {}", 
                productId, quantity);
        
        try {
            // 获取预留记录
            String reservationId = generateReservationId(productId, quantity);
            StockReservation reservation = reservations.get(reservationId);
            
            if (reservation == null) {
                log.warn("Reservation not found for confirmation: {}", reservationId);
                return false;
            }
            
            // 检查预留状态
            if (reservation.getStatus() != ReservationStatus.RESERVED) {
                log.warn("Reservation is not in RESERVED state: {}, current state: {}", 
                        reservationId, reservation.getStatus());
                return false;
            }
            
            // 确认库存减少
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setUpdateTime(System.currentTimeMillis());
            reservations.put(reservationId, reservation);
            
            log.info("Confirm phase completed successfully for product: {}, reservation: {}", 
                    productId, reservationId);
            return true;
        } catch (Exception e) {
            log.error("Error in Confirm phase for product: {}", productId, e);
            return false;
        }
    }

    @Override
    public boolean cancelReduceStock(String productId, int quantity) {
        log.info("Cancel phase - Cancelling stock reduction for product: {}, quantity: {}", 
                productId, quantity);
        
        try {
            // 获取预留记录
            String reservationId = generateReservationId(productId, quantity);
            StockReservation reservation = reservations.get(reservationId);
            
            if (reservation == null) {
                log.warn("Reservation not found for cancellation: {}", reservationId);
                return true; // 幂等性处理，如果记录不存在，视为已取消
            }
            
            // 检查预留状态
            if (reservation.getStatus() == ReservationStatus.CANCELLED) {
                log.info("Reservation already cancelled: {}", reservationId);
                return true; // 幂等性处理，如果已取消，返回成功
            }
            
            // 恢复库存
            int currentStock = productInventory.get(productId);
            productInventory.put(productId, currentStock + quantity);
            
            // 取消预留
            reservation.setStatus(ReservationStatus.CANCELLED);
            reservation.setUpdateTime(System.currentTimeMillis());
            reservations.put(reservationId, reservation);
            
            log.info("Cancel phase completed successfully for product: {}, reservation: {}", 
                    productId, reservationId);
            return true;
        } catch (Exception e) {
            log.error("Error in Cancel phase for product: {}", productId, e);
            return false;
        }
    }
    
    /**
     * 生成预留ID
     * 
     * @param productId 产品ID
     * @param quantity 数量
     * @return 预留ID
     */
    private String generateReservationId(String productId, int quantity) {
        return productId + "-" + quantity + "-" + System.currentTimeMillis();
    }
    
    /**
     * 库存预留记录类
     */
    private static class StockReservation {
        private String reservationId;
        private String productId;
        private int quantity;
        private ReservationStatus status;
        private long createTime;
        private long updateTime;
        
        public String getReservationId() {
            return reservationId;
        }
        
        public void setReservationId(String reservationId) {
            this.reservationId = reservationId;
        }
        
        public String getProductId() {
            return productId;
        }
        
        public void setProductId(String productId) {
            this.productId = productId;
        }
        
        public int getQuantity() {
            return quantity;
        }
        
        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }
        
        public ReservationStatus getStatus() {
            return status;
        }
        
        public void setStatus(ReservationStatus status) {
            this.status = status;
        }
        
        public long getCreateTime() {
            return createTime;
        }
        
        public void setCreateTime(long createTime) {
            this.createTime = createTime;
        }
        
        public long getUpdateTime() {
            return updateTime;
        }
        
        public void setUpdateTime(long updateTime) {
            this.updateTime = updateTime;
        }
    }
    
    /**
     * 预留状态枚举
     */
    private enum ReservationStatus {
        /**
         * 已预留（Try阶段）
         */
        RESERVED,
        
        /**
         * 已确认（Confirm阶段）
         */
        CONFIRMED,
        
        /**
         * 已取消（Cancel阶段）
         */
        CANCELLED
    }
}