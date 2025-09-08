package com.dtx.datasource;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.DistributedTransactionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PostgreSQL数据库适配器实现
 */
public class PostgreSqlDatabaseAdapter implements DatabaseAdapter {

    private static final Logger log = LoggerFactory.getLogger(PostgreSqlDatabaseAdapter.class);

    private DataSource dataSource;
    private final Map<String, Connection> transactionConnections = new HashMap<>();
    private String tablePrefix = "dtx_";

    @Override
    public void init(DataSource dataSource) {
        this.dataSource = dataSource;
        createTransactionTableIfNotExists();
    }

    /**
     * 设置表名前缀
     */
    public void setTablePrefix(String tablePrefix) {
        this.tablePrefix = tablePrefix;
    }

    @Override
    public Connection getConnection(String transactionId) {
        try {
            // 检查是否已有连接
            Connection existingConn = transactionConnections.get(transactionId);
            if (existingConn != null && !existingConn.isClosed()) {
                return existingConn;
            }

            // 创建新连接
            Connection conn = dataSource.getConnection();
            conn.setAutoCommit(false);
            transactionConnections.put(transactionId, conn);
            return conn;
        } catch (SQLException e) {
            log.error("Error getting connection for transaction: {}", transactionId, e);
            throw new DistributedTransactionException(
                    "Error getting database connection",
                    e,
                    transactionId,
                    "DB_CONNECTION_ERROR");
        }
    }

    @Override
    public boolean prepare(TransactionContext context) {
        String transactionId = context.getTransactionId();
        try {
            // 保存事务日志
            saveTransactionLog(context, TransactionStatus.PREPARING);
            return true;
        } catch (Exception e) {
            log.error("Error preparing transaction: {}", transactionId, e);
            return false;
        }
    }

    @Override
    public boolean commit(TransactionContext context) {
        String transactionId = context.getTransactionId();
        Connection conn = transactionConnections.get(transactionId);
        if (conn == null) {
            log.warn("No connection found for transaction: {}", transactionId);
            return false;
        }

        try {
            // 更新事务日志状态
            saveTransactionLog(context, TransactionStatus.COMMITTING);
            
            // 提交事务
            conn.commit();
            
            // 更新事务日志状态为已提交
            saveTransactionLog(context, TransactionStatus.COMMITTED);
            
            return true;
        } catch (SQLException e) {
            log.error("Error committing transaction: {}", transactionId, e);
            try {
                conn.rollback();
            } catch (SQLException ex) {
                log.error("Error rolling back transaction after commit failure: {}", transactionId, ex);
            }
            return false;
        } finally {
            closeConnection(transactionId);
        }
    }

    @Override
    public boolean rollback(TransactionContext context) {
        String transactionId = context.getTransactionId();
        Connection conn = transactionConnections.get(transactionId);
        if (conn == null) {
            log.warn("No connection found for transaction: {}", transactionId);
            return false;
        }

        try {
            // 更新事务日志状态
            saveTransactionLog(context, TransactionStatus.ROLLING_BACK);
            
            // 回滚事务
            conn.rollback();
            
            // 更新事务日志状态为已回滚
            saveTransactionLog(context, TransactionStatus.ROLLED_BACK);
            
            return true;
        } catch (SQLException e) {
            log.error("Error rolling back transaction: {}", transactionId, e);
            return false;
        } finally {
            closeConnection(transactionId);
        }
    }

    @Override
    public TransactionStatus getTransactionStatus(String transactionId) {
        String sql = "SELECT status FROM " + tablePrefix + "transaction_log WHERE transaction_id = ? ORDER BY created_time DESC LIMIT 1";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, transactionId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String statusStr = rs.getString("status");
                    return TransactionStatus.valueOf(statusStr);
                }
            }
            
            return TransactionStatus.UNKNOWN;
        } catch (SQLException e) {
            log.error("Error getting transaction status: {}", transactionId, e);
            return TransactionStatus.UNKNOWN;
        }
    }

    @Override
    public boolean saveTransactionLog(TransactionContext context, TransactionStatus status) {
        String sql = "INSERT INTO " + tablePrefix + "transaction_log "
                + "(transaction_id, parent_id, protocol, status, start_time, timeout, created_time) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, context.getTransactionId());
            stmt.setString(2, context.getParentTransactionId());
            stmt.setString(3, context.getProtocol().name());
            stmt.setString(4, status.name());
            stmt.setLong(5, context.getStartTime().getTime());
            stmt.setLong(6, context.getTimeout());
            stmt.setLong(7, System.currentTimeMillis());
            
            int rows = stmt.executeUpdate();
            return rows > 0;
        } catch (SQLException e) {
            log.error("Error saving transaction log: {}", context.getTransactionId(), e);
            return false;
        }
    }

    @Override
    public List<String> getUnfinishedTransactions() {
        String sql = "SELECT DISTINCT transaction_id FROM " + tablePrefix + "transaction_log "
                + "WHERE status NOT IN ('COMMITTED', 'ROLLED_BACK') "
                + "AND created_time > ?";
        
        List<String> transactionIds = new ArrayList<>();
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            // 获取24小时内未完成的事务
            long oneDayAgo = System.currentTimeMillis() - (24 * 60 * 60 * 1000);
            stmt.setLong(1, oneDayAgo);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    transactionIds.add(rs.getString("transaction_id"));
                }
            }
        } catch (SQLException e) {
            log.error("Error getting unfinished transactions", e);
        }
        
        return transactionIds;
    }

    @Override
    public int cleanupTransactionLogs(long beforeTime) {
        String sql = "DELETE FROM " + tablePrefix + "transaction_log "
                + "WHERE created_time < ? "
                + "AND status IN ('COMMITTED', 'ROLLED_BACK')";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setLong(1, beforeTime);
            
            return stmt.executeUpdate();
        } catch (SQLException e) {
            log.error("Error cleaning up transaction logs", e);
            return 0;
        }
    }

    @Override
    public boolean createTransactionTableIfNotExists() {
        String sql = "CREATE TABLE IF NOT EXISTS " + tablePrefix + "transaction_log ("
                + "id BIGSERIAL PRIMARY KEY,"
                + "transaction_id VARCHAR(64) NOT NULL,"
                + "parent_id VARCHAR(64),"
                + "protocol VARCHAR(32) NOT NULL,"
                + "status VARCHAR(32) NOT NULL,"
                + "start_time BIGINT NOT NULL,"
                + "timeout BIGINT NOT NULL,"
                + "created_time BIGINT NOT NULL"
                + ")";
        
        String indexSql1 = "CREATE INDEX IF NOT EXISTS idx_" + tablePrefix + "txn_id ON " 
                + tablePrefix + "transaction_log (transaction_id)";
        String indexSql2 = "CREATE INDEX IF NOT EXISTS idx_" + tablePrefix + "status ON " 
                + tablePrefix + "transaction_log (status)";
        String indexSql3 = "CREATE INDEX IF NOT EXISTS idx_" + tablePrefix + "created_time ON " 
                + tablePrefix + "transaction_log (created_time)";
        
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            
            stmt.execute(sql);
            stmt.execute(indexSql1);
            stmt.execute(indexSql2);
            stmt.execute(indexSql3);
            
            log.info("Transaction log table created or already exists");
            return true;
        } catch (SQLException e) {
            log.error("Error creating transaction log table", e);
            return false;
        }
    }

    @Override
    public boolean supportsXA() {
        return true; // PostgreSQL支持XA事务
    }
    
    @Override
    public boolean supportsSavepoints() {
        return true; // PostgreSQL支持保存点
    }

    @Override
    public boolean supportsDistributedTransactions() {
        return true; // PostgreSQL支持分布式事务
    }

    @Override
    public String getDatabaseType() {
        return "postgresql";
    }
    
    /**
     * 关闭连接并从映射中移除
     */
    private void closeConnection(String transactionId) {
        Connection conn = transactionConnections.remove(transactionId);
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException e) {
                log.error("Error closing connection for transaction: {}", transactionId, e);
            }
        }
    }
}