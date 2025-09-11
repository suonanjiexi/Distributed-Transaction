package com.dtx.participant;

import com.dtx.core.TransactionContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 库存TCC参与者示例
 * 实现商品库存扣减的TCC模式操作
 */
public class InventoryTccParticipant extends AbstractTccParticipant {
    
    private static final Logger logger = LoggerFactory.getLogger(InventoryTccParticipant.class);
    
    private final DataSource dataSource;
    private final String productId;
    private final int quantity;
    
    // SQL语句
    private static final String FREEZE_INVENTORY_SQL = 
        "UPDATE inventory SET frozen_quantity = frozen_quantity + ?, available_quantity = available_quantity - ? WHERE product_id = ? AND available_quantity >= ?";
    
    private static final String CONFIRM_INVENTORY_SQL = 
        "UPDATE inventory SET frozen_quantity = frozen_quantity - ? WHERE product_id = ? AND frozen_quantity >= ?";
    
    private static final String CANCEL_INVENTORY_SQL = 
        "UPDATE inventory SET frozen_quantity = frozen_quantity - ?, available_quantity = available_quantity + ? WHERE product_id = ? AND frozen_quantity >= ?";
    
    private static final String CHECK_INVENTORY_SQL = 
        "SELECT available_quantity, frozen_quantity FROM inventory WHERE product_id = ?";
    
    /**
     * 构造函数
     */
    public InventoryTccParticipant(String participantId, String productId, 
                                   int quantity, DataSource dataSource) {
        super(participantId, "inventory://" + productId);
        this.productId = productId;
        this.quantity = quantity;
        this.dataSource = dataSource;
    }
    
    @Override
    public String getBusinessAction() {
        return "INVENTORY_DEDUCT:" + productId + ":" + quantity;
    }
    
    @Override
    protected boolean doTry(TransactionContext context) throws Exception {
        logger.info("Try阶段：冻结库存 商品ID: {} 数量: {}", productId, quantity);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(FREEZE_INVENTORY_SQL)) {
            
            stmt.setInt(1, quantity);      // 增加冻结库存
            stmt.setInt(2, quantity);      // 减少可用库存
            stmt.setString(3, productId);
            stmt.setInt(4, quantity);      // 检查可用库存是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Try阶段成功：冻结库存 商品ID: {} 数量: {}", productId, quantity);
                return true;
            } else {
                logger.warn("Try阶段失败：库存不足 商品ID: {} 数量: {}", productId, quantity);
                return false;
            }
        } catch (SQLException e) {
            logger.error("Try阶段SQL异常 商品ID: {} 数量: {}", productId, quantity, e);
            throw e;
        }
    }
    
    @Override
    protected boolean doConfirm(TransactionContext context) throws Exception {
        logger.info("Confirm阶段：确认消费冻结库存 商品ID: {} 数量: {}", productId, quantity);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CONFIRM_INVENTORY_SQL)) {
            
            stmt.setInt(1, quantity);      // 减少冻结库存
            stmt.setString(2, productId);
            stmt.setInt(3, quantity);      // 检查冻结库存是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Confirm阶段成功：消费冻结库存 商品ID: {} 数量: {}", productId, quantity);
                return true;
            } else {
                logger.error("Confirm阶段失败：冻结库存不足 商品ID: {} 数量: {}", productId, quantity);
                return false;
            }
        } catch (SQLException e) {
            logger.error("Confirm阶段SQL异常 商品ID: {} 数量: {}", productId, quantity, e);
            throw e;
        }
    }
    
    @Override
    protected boolean doCancel(TransactionContext context) throws Exception {
        logger.info("Cancel阶段：释放冻结库存 商品ID: {} 数量: {}", productId, quantity);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CANCEL_INVENTORY_SQL)) {
            
            stmt.setInt(1, quantity);      // 减少冻结库存
            stmt.setInt(2, quantity);      // 增加可用库存
            stmt.setString(3, productId);
            stmt.setInt(4, quantity);      // 检查冻结库存是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Cancel阶段成功：释放冻结库存 商品ID: {} 数量: {}", productId, quantity);
                return true;
            } else {
                // 对于Cancel操作，即使数据库操作失败，也应该返回true，避免无限重试
                logger.warn("Cancel阶段数据库操作失败，但返回成功 商品ID: {} 数量: {}", productId, quantity);
                return true;
            }
        } catch (SQLException e) {
            logger.error("Cancel阶段SQL异常 商品ID: {} 数量: {}", productId, quantity, e);
            // 对于Cancel操作，记录异常但返回true，避免阻塞事务回滚
            return true;
        }
    }
    
    /**
     * 检查库存信息
     */
    public InventoryInfo checkInventory() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CHECK_INVENTORY_SQL)) {
            
            stmt.setString(1, productId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    int availableQuantity = rs.getInt("available_quantity");
                    int frozenQuantity = rs.getInt("frozen_quantity");
                    return new InventoryInfo(availableQuantity, frozenQuantity);
                } else {
                    throw new SQLException("商品不存在：" + productId);
                }
            }
        }
    }
    
    /**
     * 库存信息
     */
    public static class InventoryInfo {
        private final int availableQuantity;
        private final int frozenQuantity;
        
        public InventoryInfo(int availableQuantity, int frozenQuantity) {
            this.availableQuantity = availableQuantity;
            this.frozenQuantity = frozenQuantity;
        }
        
        public int getAvailableQuantity() {
            return availableQuantity;
        }
        
        public int getFrozenQuantity() {
            return frozenQuantity;
        }
        
        public int getTotalQuantity() {
            return availableQuantity + frozenQuantity;
        }
        
        @Override
        public String toString() {
            return String.format("InventoryInfo{available=%d, frozen=%d, total=%d}", 
                    availableQuantity, frozenQuantity, getTotalQuantity());
        }
    }
}