package com.dtx.participant;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionStatus;
import com.dtx.datasource.DatabaseAdapter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数据库事务参与者实现
 * 支持数据库事务的两阶段提交、三阶段提交和TCC模式
 */
public class DatabaseTransactionParticipant implements TransactionParticipant {
    
    private static final Logger logger = LoggerFactory.getLogger(DatabaseTransactionParticipant.class);
    
    /**
     * 参与者ID
     */
    private final String participantId;
    
    /**
     * 数据源
     */
    private final DataSource dataSource;
    
    /**
     * 数据库适配器
     */
    private final DatabaseAdapter databaseAdapter;
    
    /**
     * 事务连接映射
     */
    private final Map<String, Connection> transactionConnections = new ConcurrentHashMap<>();
    
    /**
     * 保存点映射（用于部分回滚）
     */
    private final Map<String, Savepoint> savepoints = new ConcurrentHashMap<>();
    
    /**
     * 构造函数
     * 
     * @param participantId 参与者ID
     * @param dataSource 数据源
     * @param databaseAdapter 数据库适配器
     */
    public DatabaseTransactionParticipant(String participantId, 
                                        DataSource dataSource, 
                                        DatabaseAdapter databaseAdapter) {
        this.participantId = participantId;
        this.dataSource = dataSource;
        this.databaseAdapter = databaseAdapter;
    }
    
    @Override
    public String getParticipantId() {
        return participantId;
    }
    
    @Override
    public String getResourceUrl() {
        return "jdbc://" + participantId;
    }
    
    @Override
    public boolean prepare(TransactionContext context) {
        if (context == null) {
            logger.error("事务上下文不能为空");
            return false;
        }
        
        String txId = context.getTransactionId();
        logger.debug("准备事务参与者 [{}] 事务 [{}]", participantId, txId);
        
        if (txId == null || txId.trim().isEmpty()) {
            logger.error("事务ID不能为空 [{}]", participantId);
            return false;
        }
        
        try {
            Connection conn = getOrCreateConnection(txId);
            
            // 对于2PC和3PC，准备阶段需要锁定资源但不提交
            // 这里可以执行一些验证逻辑，比如检查数据完整性
            if (!validateTransactionData(conn, context)) {
                logger.warn("事务数据验证失败 [{}] 参与者 [{}]", txId, participantId);
                context.setAttribute("prepareFailureReason", "数据验证失败");
                cleanup(txId);
                return false;
            }
            
            // 创建保存点
            if (databaseAdapter.supportsSavepoints()) {
                try {
                    Savepoint savepoint = conn.setSavepoint("tx_" + txId);
                    savepoints.put(txId, savepoint);
                    logger.debug("创建保存点 [{}] 参与者 [{}]", txId, participantId);
                } catch (SQLException e) {
                    logger.warn("创建保存点失败 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage());
                    // 保存点创建失败不影响事务，继续执行
                }
            }
            
            // 记录准备成功状态
            context.setAttribute("participant_" + participantId + "_prepared", true);
            
            logger.debug("事务参与者准备成功 [{}] 参与者 [{}]", txId, participantId);
            return true;
            
        } catch (SQLException e) {
            logger.error("事务参与者准备失败 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("prepareFailureReason", "SQL异常: " + e.getMessage());
            // 清理资源
            cleanup(txId);
            return false;
        } catch (Exception e) {
            logger.error("事务参与者准备发生未知异常 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("prepareFailureReason", "未知异常: " + e.getMessage());
            cleanup(txId);
            return false;
        }
    }
    
    @Override
    public boolean commit(TransactionContext context) {
        if (context == null) {
            logger.error("事务上下文不能为空");
            return false;
        }
        
        String txId = context.getTransactionId();
        logger.debug("提交事务参与者 [{}] 事务 [{}]", participantId, txId);
        
        if (txId == null || txId.trim().isEmpty()) {
            logger.error("事务ID不能为空 [{}]", participantId);
            return false;
        }
        
        try {
            Connection conn = transactionConnections.get(txId);
            if (conn == null) {
                logger.warn("未找到事务连接 [{}] 参与者 [{}]，可能已经提交过了", txId, participantId);
                // 检查是否已经标记为已提交
                Boolean alreadyCommitted = (Boolean) context.getAttribute("participant_" + participantId + "_committed");
                return alreadyCommitted != null ? alreadyCommitted : true;
            }
            
            if (conn.isClosed()) {
                logger.warn("事务连接已关闭 [{}] 参与者 [{}]", txId, participantId);
                return false;
            }
            
            // 提交事务
            conn.commit();
            
            // 记录提交成功状态
            context.setAttribute("participant_" + participantId + "_committed", true);
            
            logger.debug("事务参与者提交成功 [{}] 参与者 [{}]", txId, participantId);
            return true;
            
        } catch (SQLException e) {
            logger.error("事务参与者提交失败 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("commitFailureReason_" + participantId, "SQL异常: " + e.getMessage());
            return false;
        } catch (Exception e) {
            logger.error("事务参与者提交发生未知异常 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("commitFailureReason_" + participantId, "未知异常: " + e.getMessage());
            return false;
        } finally {
            // 清理资源
            cleanup(txId);
        }
    }
    
    @Override
    public boolean rollback(TransactionContext context) {
        if (context == null) {
            logger.error("事务上下文不能为空");
            return false;
        }
        
        String txId = context.getTransactionId();
        logger.debug("回滚事务参与者 [{}] 事务 [{}]", participantId, txId);
        
        if (txId == null || txId.trim().isEmpty()) {
            logger.error("事务ID不能为空 [{}]", participantId);
            return false;
        }
        
        try {
            Connection conn = transactionConnections.get(txId);
            if (conn == null) {
                logger.warn("未找到事务连接 [{}] 参与者 [{}]，可能已经回滚过了", txId, participantId);
                // 检查是否已经标记为已回滚
                Boolean alreadyRolledBack = (Boolean) context.getAttribute("participant_" + participantId + "_rolledBack");
                return alreadyRolledBack != null ? alreadyRolledBack : true;
            }
            
            if (conn.isClosed()) {
                logger.warn("事务连接已关闭 [{}] 参与者 [{}]", txId, participantId);
                // 连接已关闭，认为回滚成功
                return true;
            }
            
            // 检查是否有保存点
            Savepoint savepoint = savepoints.get(txId);
            if (savepoint != null) {
                try {
                    // 回滚到保存点
                    conn.rollback(savepoint);
                    logger.debug("回滚到保存点 [{}] 参与者 [{}]", txId, participantId);
                } catch (SQLException e) {
                    logger.warn("回滚到保存点失败，执行完整回滚 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage());
                    conn.rollback();
                }
            } else {
                // 全部回滚
                conn.rollback();
                logger.debug("全部回滚 [{}] 参与者 [{}]", txId, participantId);
            }
            
            // 记录回滚成功状态
            context.setAttribute("participant_" + participantId + "_rolledBack", true);
            
            return true;
            
        } catch (SQLException e) {
            logger.error("事务参与者回滚失败 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("rollbackFailureReason_" + participantId, "SQL异常: " + e.getMessage());
            return false;
        } catch (Exception e) {
            logger.error("事务参与者回滚发生未知异常 [{}] 参与者 [{}]: {}", txId, participantId, e.getMessage(), e);
            context.setAttribute("rollbackFailureReason_" + participantId, "未知异常: " + e.getMessage());
            return false;
        } finally {
            // 清理资源
            cleanup(txId);
        }
    }
    
    @Override
    public boolean preCommit(TransactionContext context) {
        String txId = context.getTransactionId();
        logger.debug("预提交事务参与者 [{}] 事务 [{}]", participantId, txId);
        
        // 对于三阶段提交，预提交阶段可以做一些额外的准备工作
        // 例如：预写日志、预分配资源等
        try {
            Connection conn = transactionConnections.get(txId);
            if (conn == null) {
                logger.warn("未找到事务连接 [{}] 参与者 [{}]", txId, participantId);
                return false;
            }
            
            // 执行预提交逻辑
            if (!performPreCommitOperations(conn, context)) {
                logger.warn("预提交操作失败 [{}] 参与者 [{}]", txId, participantId);
                return false;
            }
            
            logger.debug("事务参与者预提交成功 [{}] 参与者 [{}]", txId, participantId);
            return true;
            
        } catch (Exception e) {
            logger.error("事务参与者预提交失败 [{}] 参与者 [{}]", txId, participantId, e);
            return false;
        }
    }
    
    @Override
    public TransactionStatus getStatus(String transactionId) {
        try {
            Connection conn = transactionConnections.get(transactionId);
            if (conn == null) {
                return TransactionStatus.UNKNOWN;
            }
            
            if (conn.isClosed()) {
                return TransactionStatus.UNKNOWN;
            }
            
            // 根据连接状态判断事务状态
            if (conn.getAutoCommit()) {
                return TransactionStatus.COMMITTED;
            } else {
                return TransactionStatus.PREPARED;
            }
            
        } catch (SQLException e) {
            logger.error("获取事务状态失败 [{}] 参与者 [{}]", transactionId, participantId, e);
            return TransactionStatus.UNKNOWN;
        }
    }
    
    @Override
    public void onTimeout(TransactionContext context) {
        String txId = context.getTransactionId();
        logger.warn("事务超时处理 [{}] 参与者 [{}]", txId, participantId);
        
        // 超时时自动回滚
        rollback(context);
    }
    
    /**
     * 获取或创建事务连接
     */
    private Connection getOrCreateConnection(String transactionId) throws SQLException {
        Connection conn = transactionConnections.get(transactionId);
        if (conn == null || conn.isClosed()) {
            conn = dataSource.getConnection();
            conn.setAutoCommit(false); // 开启事务
            transactionConnections.put(transactionId, conn);
            logger.debug("创建事务连接 [{}] 参与者 [{}]", transactionId, participantId);
        }
        return conn;
    }
    
    /**
     * 清理事务资源
     */
    private void cleanup(String transactionId) {
        try {
            // 清理保存点
            savepoints.remove(transactionId);
            
            // 关闭连接
            Connection conn = transactionConnections.remove(transactionId);
            if (conn != null && !conn.isClosed()) {
                conn.close();
                logger.debug("关闭事务连接 [{}] 参与者 [{}]", transactionId, participantId);
            }
        } catch (SQLException e) {
            logger.error("清理事务资源失败 [{}] 参与者 [{}]", transactionId, participantId, e);
        }
    }
    
    /**
     * 验证事务数据
     */
    private boolean validateTransactionData(Connection conn, TransactionContext context) {
        // 子类可以重写此方法实现具体的数据验证逻辑
        return true;
    }
    
    /**
     * 执行预提交操作
     */
    private boolean performPreCommitOperations(Connection conn, TransactionContext context) {
        // 子类可以重写此方法实现具体的预提交逻辑
        return true;
    }
    
    /**
     * 获取事务连接（供子类使用）
     */
    protected Connection getTransactionConnection(String transactionId) {
        return transactionConnections.get(transactionId);
    }
    
    /**
     * 执行SQL语句（供子类使用）
     */
    protected boolean executeSql(String transactionId, String sql, Object... params) {
        try {
            Connection conn = getTransactionConnection(transactionId);
            if (conn == null) {
                logger.error("未找到事务连接 [{}]", transactionId);
                return false;
            }
            
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    stmt.setObject(i + 1, params[i]);
                }
                stmt.executeUpdate();
                return true;
            }
        } catch (SQLException e) {
            logger.error("执行SQL失败 [{}]: {}", transactionId, sql, e);
            return false;
        }
    }
}