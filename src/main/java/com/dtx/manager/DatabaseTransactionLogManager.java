package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.datasource.DatabaseAdapter;
import com.dtx.datasource.DatabaseAdapterFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 数据库事务日志管理器实现
 * 使用数据库持久化事务日志，支持事务恢复
 */
public class DatabaseTransactionLogManager implements TransactionLogManager {
    
    private static final Logger logger = LoggerFactory.getLogger(DatabaseTransactionLogManager.class);
    
    /**
     * 数据库适配器
     */
    private DatabaseAdapter databaseAdapter;
    
    /**
     * 数据源
     */
    private DataSource dataSource;
    
    /**
     * 内存缓存，提高性能
     */
    private final Map<String, TransactionContext> memoryCache = new ConcurrentHashMap<>();
    
    /**
     * 是否已初始化
     */
    private volatile boolean initialized = false;
    
    // SQL语句
    private static final String CREATE_TABLE_SQL = 
        "CREATE TABLE IF NOT EXISTS dtx_transaction_log (" +
        "  transaction_id VARCHAR(64) PRIMARY KEY," +
        "  protocol VARCHAR(20) NOT NULL," +
        "  status VARCHAR(20) NOT NULL," +
        "  start_time TIMESTAMP NOT NULL," +
        "  timeout_ms BIGINT NOT NULL," +
        "  participants TEXT," +
        "  attributes TEXT," +
        "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
        "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP" +
        ")";
    
    private static final String INSERT_SQL = 
        "INSERT INTO dtx_transaction_log (transaction_id, protocol, status, start_time, timeout_ms, participants, attributes) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?)";
    
    private static final String UPDATE_STATUS_SQL = 
        "UPDATE dtx_transaction_log SET status = ?, update_time = CURRENT_TIMESTAMP WHERE transaction_id = ?";
    
    private static final String SELECT_BY_ID_SQL = 
        "SELECT * FROM dtx_transaction_log WHERE transaction_id = ?";
    
    private static final String SELECT_INCOMPLETE_SQL = 
        "SELECT * FROM dtx_transaction_log WHERE status NOT IN ('COMMITTED', 'ROLLED_BACK')";
    
    private static final String DELETE_SQL = 
        "DELETE FROM dtx_transaction_log WHERE transaction_id = ?";
    
    private static final String CLEANUP_SQL = 
        "DELETE FROM dtx_transaction_log WHERE status IN ('COMMITTED', 'ROLLED_BACK') AND update_time < ?";
    
    /**
     * 默认构造函数
     */
    public DatabaseTransactionLogManager() {
        // 延迟初始化，等待数据源配置
    }
    
    /**
     * 构造函数
     * 
     * @param dataSource 数据源
     */
    public DatabaseTransactionLogManager(DataSource dataSource) {
        this.dataSource = dataSource;
        initialize();
    }
    
    /**
     * 初始化日志管理器
     */
    private synchronized void initialize() {
        if (initialized) {
            return;
        }
        
        try {
            if (dataSource == null) {
                logger.warn("数据源未配置，使用内存模式");
                initialized = true;
                return;
            }
            
            // 获取数据库适配器
            this.databaseAdapter = DatabaseAdapterFactory.getAdapter(dataSource);
            
            // 创建表
            createTableIfNotExists();
            
            initialized = true;
            logger.info("数据库事务日志管理器初始化完成");
        } catch (Exception e) {
            logger.error("初始化数据库事务日志管理器失败", e);
            // 降级到内存模式
            this.dataSource = null;
            this.databaseAdapter = null;
            initialized = true;
        }
    }

    /**
     * 创建表
     */
    private void createTableIfNotExists() throws SQLException {
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(CREATE_TABLE_SQL);
            logger.debug("事务日志表检查完成");
        }
    }

    @Override
    public void logTransactionBegin(TransactionContext context) {
        ensureInitialized();
        
        // 更新内存缓存
        memoryCache.put(context.getTransactionId(), context);
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_SQL)) {
            
            stmt.setString(1, context.getTransactionId());
            stmt.setString(2, context.getProtocol().name());
            stmt.setString(3, context.getStatus().name());
            stmt.setTimestamp(4, new Timestamp(context.getStartTime().getTime()));
            stmt.setLong(5, context.getTimeout());
            stmt.setString(6, serializeParticipants(context.getParticipants()));
            stmt.setString(7, serializeMap(context.getAttributes()));
            
            stmt.executeUpdate();
            logger.debug("事务开始日志已记录: {}", context.getTransactionId());
        } catch (SQLException e) {
            logger.error("记录事务开始日志失败: {}", context.getTransactionId(), e);
        }
    }

    @Override
    public void logTransactionPrepare(TransactionContext context) {
        logTransactionStatusChange(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.PREPARED);
    }

    @Override
    public void logTransactionCommit(TransactionContext context) {
        logTransactionStatusChange(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.COMMITTED);
        
        // 从内存缓存中移除
        memoryCache.remove(context.getTransactionId());
    }

    @Override
    public void logTransactionRollback(TransactionContext context) {
        logTransactionStatusChange(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.ROLLED_BACK);
        
        // 从内存缓存中移除
        memoryCache.remove(context.getTransactionId());
    }

    @Override
    public void logTransactionStatusChange(String transactionId, 
                                         TransactionStatus oldStatus, 
                                         TransactionStatus newStatus) {
        ensureInitialized();
        
        // 更新内存缓存
        TransactionContext context = memoryCache.get(transactionId);
        if (context != null) {
            context.setStatus(newStatus);
        }
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_STATUS_SQL)) {
            
            stmt.setString(1, newStatus.name());
            stmt.setString(2, transactionId);
            
            stmt.executeUpdate();
            logger.debug("事务状态已更新: {} {} -> {}", transactionId, oldStatus, newStatus);
        } catch (SQLException e) {
            logger.error("更新事务状态失败: {}", transactionId, e);
        }
    }

    @Override
    public List<TransactionContext> getIncompleteTransactions() {
        ensureInitialized();
        
        List<TransactionContext> incompleteTransactions = new ArrayList<>();
        
        // 从内存缓存获取
        for (TransactionContext context : memoryCache.values()) {
            if (!isCompleteStatus(context.getStatus())) {
                incompleteTransactions.add(context);
            }
        }
        
        if (dataSource == null) {
            return incompleteTransactions; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_INCOMPLETE_SQL);
             ResultSet rs = stmt.executeQuery()) {
            
            while (rs.next()) {
                TransactionContext context = buildContextFromResultSet(rs);
                if (context != null && !memoryCache.containsKey(context.getTransactionId())) {
                    incompleteTransactions.add(context);
                }
            }
        } catch (SQLException e) {
            logger.error("获取未完成事务失败", e);
        }
        
        return incompleteTransactions;
    }

    @Override
    public TransactionContext getTransactionLog(String transactionId) {
        ensureInitialized();
        
        // 先从内存缓存查找
        TransactionContext context = memoryCache.get(transactionId);
        if (context != null) {
            return context;
        }
        
        if (dataSource == null) {
            return null; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_BY_ID_SQL)) {
            
            stmt.setString(1, transactionId);
            
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return buildContextFromResultSet(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("获取事务日志失败: {}", transactionId, e);
        }
        
        return null;
    }

    @Override
    public void removeTransactionLog(String transactionId) {
        ensureInitialized();
        
        // 从内存缓存移除
        memoryCache.remove(transactionId);
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(DELETE_SQL)) {
            
            stmt.setString(1, transactionId);
            stmt.executeUpdate();
            logger.debug("事务日志已删除: {}", transactionId);
        } catch (SQLException e) {
            logger.error("删除事务日志失败: {}", transactionId, e);
        }
    }

    @Override
    public void cleanExpiredLogs(int expiredHours) {
        ensureInitialized();
        
        if (dataSource == null) {
            // 内存模式下清理过期缓存
            long expiredTime = System.currentTimeMillis() - (expiredHours * 60 * 60 * 1000L);
            memoryCache.entrySet().removeIf(entry -> {
                TransactionContext context = entry.getValue();
                return isCompleteStatus(context.getStatus()) && 
                       context.getStartTime().getTime() < expiredTime;
            });
            return;
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CLEANUP_SQL)) {
            
            long expiredTime = System.currentTimeMillis() - (expiredHours * 60 * 60 * 1000L);
            stmt.setTimestamp(1, new Timestamp(expiredTime));
            
            int rows = stmt.executeUpdate();
            logger.info("清理了 {} 条过期事务日志", rows);
        } catch (SQLException e) {
            logger.error("清理过期事务日志失败", e);
        }
    }

    @Override
    public void close() {
        if (dataSource != null) {
            // 如果有需要，关闭数据源连接
            logger.info("事务日志管理器已关闭");
        }
        
        memoryCache.clear();
    }

    /**
     * 确保已初始化
     */
    private void ensureInitialized() {
        if (!initialized) {
            initialize();
        }
    }

    /**
     * 从ResultSet构建事务上下文
     */
    private TransactionContext buildContextFromResultSet(ResultSet rs) throws SQLException {
        String txId = rs.getString("transaction_id");
        String protocolName = rs.getString("protocol");
        String statusName = rs.getString("status");
        Timestamp startTime = rs.getTimestamp("start_time");
        long timeout = rs.getLong("timeout_ms");
        String participantsStr = rs.getString("participants");
        String attributesStr = rs.getString("attributes");
        
        TransactionContext context = new TransactionContext();
        context.setTransactionId(txId);
        context.setProtocol(TransactionProtocol.valueOf(protocolName));
        context.setStatus(TransactionStatus.valueOf(statusName));
        context.setStartTime(new Date(startTime.getTime()));
        context.setTimeout(timeout);
        
        // 设置基础的participants Map
        Map<String, String> participantsMap = deserializeParticipantsMap(participantsStr);
        for (Map.Entry<String, String> entry : participantsMap.entrySet()) {
            context.addParticipant(entry.getKey(), entry.getValue());
        }
        
        // 设置attributes
        Map<String, Object> attrs = deserializeMap(attributesStr);
        for (Map.Entry<String, Object> entry : attrs.entrySet()) {
            context.setAttribute(entry.getKey(), entry.getValue());
        }
        
        return context;
    }

    /**
     * 序列化Map为字符串
     */
    private String serializeMap(Map<String, ?> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, ?> entry : map.entrySet()) {
            if (!first) {
                sb.append(",");
            }
            sb.append("\"").append(entry.getKey()).append("\":\"")
              .append(entry.getValue()).append("\"");
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * 反序列化字符串为Map
     */
    private Map<String, Object> deserializeMap(String str) {
        Map<String, Object> map = new java.util.HashMap<>();
        if (str == null || str.trim().isEmpty() || "{}".equals(str.trim())) {
            return map;
        }
        
        // 简单的JSON解析（生产环境建议使用Jackson等库）
        try {
            str = str.trim();
            if (str.startsWith("{") && str.endsWith("}")) {
                str = str.substring(1, str.length() - 1);
                String[] pairs = str.split(",");
                for (String pair : pairs) {
                    String[] kv = pair.split(":");
                    if (kv.length == 2) {
                        String key = kv[0].trim().replaceAll("\"", "");
                        String value = kv[1].trim().replaceAll("\"", "");
                        map.put(key, value);
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("反序列化Map失败: {}", str, e);
        }
        
        return map;
    }

    /**
     * 序列化事务参与者列表为字符串
     */
    private String serializeParticipants(List<com.dtx.core.TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            return "[]";
        }
        
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (com.dtx.core.TransactionParticipant participant : participants) {
            if (!first) {
                sb.append(",");
            }
            sb.append("{\"id\":\"").append(participant.getParticipantId())
              .append("\",\"resourceUrl\":\"").append(participant.getResourceUrl())
              .append("\"}");
            first = false;
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * 反序列化字符串为参与者Map（用于构建TransactionContext）
     */
    private Map<String, String> deserializeParticipantsMap(String str) {
        Map<String, String> map = new java.util.HashMap<>();
        if (str == null || str.trim().isEmpty() || "[]".equals(str.trim())) {
            return map;
        }
        
        try {
            str = str.trim();
            if (str.startsWith("[") && str.endsWith("]")) {
                str = str.substring(1, str.length() - 1);
                if (!str.trim().isEmpty()) {
                    String[] items = str.split("(?<=}),(?={)");
                    for (String item : items) {
                        item = item.trim();
                        if (item.startsWith("{") && item.endsWith("}")) {
                            item = item.substring(1, item.length() - 1);
                            String[] pairs = item.split(",");
                            String id = null, resourceUrl = null;
                            for (String pair : pairs) {
                                String[] kv = pair.split(":");
                                if (kv.length == 2) {
                                    String key = kv[0].trim().replaceAll("\"", "");
                                    String value = kv[1].trim().replaceAll("\"", "");
                                    if ("id".equals(key)) {
                                        id = value;
                                    } else if ("resourceUrl".equals(key)) {
                                        resourceUrl = value;
                                    }
                                }
                            }
                            if (id != null && resourceUrl != null) {
                                map.put(id, resourceUrl);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("反序列化参与者Map失败: {}", str, e);
        }
        
        return map;
    }

    /**
     * 判断是否为完成状态
     */
    private boolean isCompleteStatus(TransactionStatus status) {
        return status == TransactionStatus.COMMITTED || 
               status == TransactionStatus.ROLLED_BACK;
    }
}

