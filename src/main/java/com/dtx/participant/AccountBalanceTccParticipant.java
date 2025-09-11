package com.dtx.participant;

import com.dtx.core.TransactionContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;

/**
 * 账户余额TCC参与者示例
 * 实现账户余额扣减的TCC模式操作
 */
public class AccountBalanceTccParticipant extends AbstractTccParticipant {
    
    private static final Logger logger = LoggerFactory.getLogger(AccountBalanceTccParticipant.class);
    
    private final DataSource dataSource;
    private final String accountId;
    private final BigDecimal amount;
    
    // SQL语句
    private static final String FREEZE_BALANCE_SQL = 
        "UPDATE account SET frozen_balance = frozen_balance + ?, available_balance = available_balance - ? WHERE account_id = ? AND available_balance >= ?";
    
    private static final String CONFIRM_BALANCE_SQL = 
        "UPDATE account SET frozen_balance = frozen_balance - ? WHERE account_id = ? AND frozen_balance >= ?";
    
    private static final String CANCEL_BALANCE_SQL = 
        "UPDATE account SET frozen_balance = frozen_balance - ?, available_balance = available_balance + ? WHERE account_id = ? AND frozen_balance >= ?";
    
    private static final String CHECK_BALANCE_SQL = 
        "SELECT available_balance, frozen_balance FROM account WHERE account_id = ?";
    
    /**
     * 构造函数
     */
    public AccountBalanceTccParticipant(String participantId, String accountId, 
                                       BigDecimal amount, DataSource dataSource) {
        super(participantId, "account://" + accountId);
        this.accountId = accountId;
        this.amount = amount;
        this.dataSource = dataSource;
    }
    
    @Override
    public String getBusinessAction() {
        return "ACCOUNT_BALANCE_DEDUCT:" + accountId + ":" + amount;
    }
    
    @Override
    protected boolean doTry(TransactionContext context) throws Exception {
        logger.info("Try阶段：冻结账户余额 账户ID: {} 金额: {}", accountId, amount);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(FREEZE_BALANCE_SQL)) {
            
            stmt.setBigDecimal(1, amount);  // 增加冻结余额
            stmt.setBigDecimal(2, amount);  // 减少可用余额
            stmt.setString(3, accountId);
            stmt.setBigDecimal(4, amount);  // 检查可用余额是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Try阶段成功：冻结余额 账户ID: {} 金额: {}", accountId, amount);
                return true;
            } else {
                logger.warn("Try阶段失败：余额不足 账户ID: {} 金额: {}", accountId, amount);
                return false;
            }
        } catch (SQLException e) {
            logger.error("Try阶段SQL异常 账户ID: {} 金额: {}", accountId, amount, e);
            throw e;
        }
    }
    
    @Override
    protected boolean doConfirm(TransactionContext context) throws Exception {
        logger.info("Confirm阶段：确认消费冻结余额 账户ID: {} 金额: {}", accountId, amount);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CONFIRM_BALANCE_SQL)) {
            
            stmt.setBigDecimal(1, amount);  // 减少冻结余额
            stmt.setString(2, accountId);
            stmt.setBigDecimal(3, amount);  // 检查冻结余额是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Confirm阶段成功：消费冻结余额 账户ID: {} 金额: {}", accountId, amount);
                return true;
            } else {
                logger.error("Confirm阶段失败：冻结余额不足 账户ID: {} 金额: {}", accountId, amount);
                return false;
            }
        } catch (SQLException e) {
            logger.error("Confirm阶段SQL异常 账户ID: {} 金额: {}", accountId, amount, e);
            throw e;
        }
    }
    
    @Override
    protected boolean doCancel(TransactionContext context) throws Exception {
        logger.info("Cancel阶段：释放冻结余额 账户ID: {} 金额: {}", accountId, amount);
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CANCEL_BALANCE_SQL)) {
            
            stmt.setBigDecimal(1, amount);  // 减少冻结余额
            stmt.setBigDecimal(2, amount);  // 增加可用余额
            stmt.setString(3, accountId);
            stmt.setBigDecimal(4, amount);  // 检查冻结余额是否足够
            
            int rows = stmt.executeUpdate();
            if (rows > 0) {
                logger.info("Cancel阶段成功：释放冻结余额 账户ID: {} 金额: {}", accountId, amount);
                return true;
            } else {
                // 对于Cancel操作，即使数据库操作失败，也应该返回true，避免无限重试
                logger.warn("Cancel阶段数据库操作失败，但返回成功 账户ID: {} 金额: {}", accountId, amount);
                return true;
            }
        } catch (SQLException e) {
            logger.error("Cancel阶段SQL异常 账户ID: {} 金额: {}", accountId, amount, e);
            // 对于Cancel操作，记录异常但返回true，避免阻塞事务回滚
            return true;
        }
    }
    
    /**
     * 检查账户余额
     */
    public AccountBalance checkBalance() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CHECK_BALANCE_SQL)) {
            
            stmt.setString(1, accountId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    BigDecimal availableBalance = rs.getBigDecimal("available_balance");
                    BigDecimal frozenBalance = rs.getBigDecimal("frozen_balance");
                    return new AccountBalance(availableBalance, frozenBalance);
                } else {
                    throw new SQLException("账户不存在：" + accountId);
                }
            }
        }
    }
    
    /**
     * 账户余额信息
     */
    public static class AccountBalance {
        private final BigDecimal availableBalance;
        private final BigDecimal frozenBalance;
        
        public AccountBalance(BigDecimal availableBalance, BigDecimal frozenBalance) {
            this.availableBalance = availableBalance;
            this.frozenBalance = frozenBalance;
        }
        
        public BigDecimal getAvailableBalance() {
            return availableBalance;
        }
        
        public BigDecimal getFrozenBalance() {
            return frozenBalance;
        }
        
        public BigDecimal getTotalBalance() {
            return availableBalance.add(frozenBalance);
        }
        
        @Override
        public String toString() {
            return String.format("AccountBalance{available=%s, frozen=%s, total=%s}", 
                    availableBalance, frozenBalance, getTotalBalance());
        }
    }
}