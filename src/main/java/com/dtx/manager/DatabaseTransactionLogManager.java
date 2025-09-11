package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.datasource.DatabaseAdapter;
import com.dtx.datasource.DatabaseAdapterFactory;
import com.dtx.monitor.TransactionMonitor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.locks.ReentrantReadWriteLock;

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
     * 统计信息
     */
    private final AtomicLong totalLogCount = new AtomicLong(0);
    private final AtomicLong successLogCount = new AtomicLong(0);
    private final AtomicLong failedLogCount = new AtomicLong(0);
    private final AtomicLong recoveriesPerformed = new AtomicLong(0);
    
    /**
     * 读写锁，保护缓存操作
     */
    private final ReentrantReadWriteLock cacheLock = new ReentrantReadWriteLock();
    
    /**
     * 事务监控器引用
     */
    private TransactionMonitor monitor;
    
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
        "  error_message TEXT," +
        "  retry_count INT DEFAULT 0," +
        "  recovery_attempts INT DEFAULT 0," +
        "  execution_time_ms BIGINT DEFAULT 0," +
        "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
        "  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP" +
        ")";;
    
    private static final String INSERT_SQL = 
        "INSERT INTO dtx_transaction_log (transaction_id, protocol, status, start_time, timeout_ms, participants, attributes, error_message, retry_count) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";;
    
    private static final String UPDATE_STATUS_SQL = 
        "UPDATE dtx_transaction_log SET status = ?, execution_time_ms = ?, error_message = ?, update_time = CURRENT_TIMESTAMP WHERE transaction_id = ?";
    
    private static final String UPDATE_RETRY_COUNT_SQL = 
        "UPDATE dtx_transaction_log SET retry_count = retry_count + 1, update_time = CURRENT_TIMESTAMP WHERE transaction_id = ?";
    
    private static final String UPDATE_RECOVERY_ATTEMPTS_SQL = 
        "UPDATE dtx_transaction_log SET recovery_attempts = recovery_attempts + 1, update_time = CURRENT_TIMESTAMP WHERE transaction_id = ?";;
    
    private static final String SELECT_BY_ID_SQL = 
        "SELECT * FROM dtx_transaction_log WHERE transaction_id = ?";
    
    private static final String SELECT_INCOMPLETE_SQL = 
        "SELECT * FROM dtx_transaction_log WHERE status NOT IN ('COMMITTED', 'ROLLED_BACK') ORDER BY create_time ASC";
    
    private static final String SELECT_BY_STATUS_SQL = 
        "SELECT * FROM dtx_transaction_log WHERE status = ? ORDER BY create_time DESC LIMIT ?";
    
    private static final String SELECT_STATS_SQL = 
        "SELECT status, COUNT(*) as count, AVG(execution_time_ms) as avg_time FROM dtx_transaction_log GROUP BY status";;
    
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
        this.monitor = TransactionMonitor.getInstance();
        initialize();
    }
    
    /**
     * 构造函数
     * 
     * @param dataSource 数据源
     * @param monitor 事务监控器
     */
    public DatabaseTransactionLogManager(DataSource dataSource, TransactionMonitor monitor) {
        this.dataSource = dataSource;
        this.monitor = monitor != null ? monitor : TransactionMonitor.getInstance();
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
        
        cacheLock.writeLock().lock();
        try {
            // 更新内存缓存
            memoryCache.put(context.getTransactionId(), context);
        } finally {
            cacheLock.writeLock().unlock();
        }
        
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
            stmt.setString(8, null); // error_message
            stmt.setInt(9, 0); // retry_count
            
            stmt.executeUpdate();
            totalLogCount.incrementAndGet();
            successLogCount.incrementAndGet();
            
            logger.debug("事务开始日志已记录: {}", context.getTransactionId());
        } catch (SQLException e) {
            failedLogCount.incrementAndGet();
            logger.error("记录事务开始日志失败: {}", context.getTransactionId(), e);
            
            // 通知监控器
            if (monitor != null) {
                monitor.recordTransactionError(context.getTransactionId(), e);
            }
        }
    }

    @Override
    public void logTransactionPrepare(TransactionContext context) {
        logTransactionStatusChange(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.PREPARED);
    }

    @Override
    public void logTransactionCommit(TransactionContext context) {
        long executionTime = System.currentTimeMillis() - context.getStartTime().getTime();
        logTransactionStatusChangeWithDetails(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.COMMITTED, executionTime, null);
        
        cacheLock.writeLock().lock();
        try {
            // 从内存缓存中移除
            memoryCache.remove(context.getTransactionId());
        } finally {
            cacheLock.writeLock().unlock();
        }
    }

    @Override
    public void logTransactionRollback(TransactionContext context) {
        long executionTime = System.currentTimeMillis() - context.getStartTime().getTime();
        String errorMessage = context.getAttribute("errorMessage") != null ? 
                context.getAttribute("errorMessage").toString() : null;
        logTransactionStatusChangeWithDetails(context.getTransactionId(), 
                context.getStatus(), TransactionStatus.ROLLED_BACK, executionTime, errorMessage);
        
        cacheLock.writeLock().lock();
        try {
            // 从内存缓存中移除
            memoryCache.remove(context.getTransactionId());
        } finally {
            cacheLock.writeLock().unlock();
        }
    }

    @Override
    public void logTransactionStatusChange(String transactionId, 
                                         TransactionStatus oldStatus, 
                                         TransactionStatus newStatus) {
        logTransactionStatusChangeWithDetails(transactionId, oldStatus, newStatus, 0, null);
    }
    
    /**
     * 记录事务状态变更（带详细信息）
     */
    public void logTransactionStatusChangeWithDetails(String transactionId, 
                                                     TransactionStatus oldStatus, 
                                                     TransactionStatus newStatus,
                                                     long executionTime,
                                                     String errorMessage) {
        ensureInitialized();
        
        cacheLock.writeLock().lock();
        try {
            // 更新内存缓存
            TransactionContext context = memoryCache.get(transactionId);
            if (context != null) {
                context.setStatus(newStatus);
                if (errorMessage != null) {
                    context.setAttribute("errorMessage", errorMessage);
                }
            }
        } finally {
            cacheLock.writeLock().unlock();
        }
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_STATUS_SQL)) {
            
            stmt.setString(1, newStatus.name());
            stmt.setLong(2, executionTime);
            stmt.setString(3, errorMessage);
            stmt.setString(4, transactionId);
            
            stmt.executeUpdate();
            successLogCount.incrementAndGet();
            
            logger.debug("事务状态已更新: {} {} -> {}", transactionId, oldStatus, newStatus);
        } catch (SQLException e) {
            failedLogCount.incrementAndGet();
            logger.error("更新事务状态失败: {}", transactionId, e);
            
            // 通知监控器
            if (monitor != null) {
                monitor.recordTransactionError(transactionId, e);
            }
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
            cacheLock.writeLock().lock();
            try {
                memoryCache.entrySet().removeIf(entry -> {
                    TransactionContext context = entry.getValue();
                    return isCompleteStatus(context.getStatus()) && 
                           context.getStartTime().getTime() < expiredTime;
                });
            } finally {
                cacheLock.writeLock().unlock();
            }
            return;
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(CLEANUP_SQL)) {
            
            long expiredTime = System.currentTimeMillis() - (expiredHours * 60 * 60 * 1000L);
            stmt.setTimestamp(1, new Timestamp(expiredTime));
            
            int rows = stmt.executeUpdate();
            logger.info("清理了 {} 条过期事务日志", rows);
        } catch (SQLException e) {
            failedLogCount.incrementAndGet();
            logger.error("清理过期事务日志失败", e);
        }
    }

    /**
     * 记录事务重试
     */
    public void recordTransactionRetry(String transactionId) {
        ensureInitialized();
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_RETRY_COUNT_SQL)) {
            
            stmt.setString(1, transactionId);
            stmt.executeUpdate();
            
            logger.debug("事务重试记录已更新: {}", transactionId);
        } catch (SQLException e) {
            logger.error("更新事务重试记录失败: {}", transactionId, e);
        }
    }
    
    /**
     * 记录事务恢复尝试
     */
    public void recordRecoveryAttempt(String transactionId) {
        ensureInitialized();
        recoveriesPerformed.incrementAndGet();
        
        if (dataSource == null) {
            return; // 仅内存模式
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPDATE_RECOVERY_ATTEMPTS_SQL)) {
            
            stmt.setString(1, transactionId);
            stmt.executeUpdate();
            
            logger.debug("事务恢复尝试记录已更新: {}", transactionId);
        } catch (SQLException e) {
            logger.error("更新事务恢复尝试记录失败: {}", transactionId, e);
        }
    }
    
    /**
     * 获取指定状态的事务日志
     */
    public List<TransactionContext> getTransactionsByStatus(TransactionStatus status, int limit) {
        ensureInitialized();
        
        List<TransactionContext> transactions = new ArrayList<>();
        
        if (dataSource == null) {
            // 从内存缓存获取
            cacheLock.readLock().lock();
            try {
                for (TransactionContext context : memoryCache.values()) {
                    if (context.getStatus() == status) {
                        transactions.add(context);
                        if (transactions.size() >= limit) {
                            break;
                        }
                    }
                }
            } finally {
                cacheLock.readLock().unlock();
            }
            return transactions;
        }
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_BY_STATUS_SQL)) {
            
            stmt.setString(1, status.name());
            stmt.setInt(2, limit);
            
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    TransactionContext context = buildContextFromResultSet(rs);
                    if (context != null) {
                        transactions.add(context);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("获取指定状态事务失败: {}", status, e);
        }
        
        return transactions;
    }
    
    /**
     * 获取日志统计信息
     */
    public LogStatistics getLogStatistics() {
        LogStatistics stats = new LogStatistics();
        stats.totalLogCount = totalLogCount.get();
        stats.successLogCount = successLogCount.get();
        stats.failedLogCount = failedLogCount.get();
        stats.recoveriesPerformed = recoveriesPerformed.get();
        stats.cacheSize = memoryCache.size();
        
        if (dataSource != null) {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(SELECT_STATS_SQL);
                 ResultSet rs = stmt.executeQuery()) {
                
                while (rs.next()) {
                    String status = rs.getString("status");
                    long count = rs.getLong("count");
                    double avgTime = rs.getDouble("avg_time");
                    
                    stats.statusCounts.put(status, count);
                    stats.averageExecutionTimes.put(status, avgTime);
                }
            } catch (SQLException e) {
                logger.error("获取日志统计信息失败", e);
            }
        }
        
        return stats;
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
    
    /**
     * 日志统计信息类
     */
    public static class LogStatistics {
        public long totalLogCount = 0;
        public long successLogCount = 0;
        public long failedLogCount = 0;
        public long recoveriesPerformed = 0;
        public int cacheSize = 0;
        public Map<String, Long> statusCounts = new ConcurrentHashMap<>();
        public Map<String, Double> averageExecutionTimes = new ConcurrentHashMap<>();
        
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("LogStatistics{");
            sb.append("total=").append(totalLogCount);
            sb.append(", success=").append(successLogCount);
            sb.append(", failed=").append(failedLogCount);
            sb.append(", recoveries=").append(recoveriesPerformed);
            sb.append(", cacheSize=").append(cacheSize);
            
            // 状态分布
            sb.append(", status={");
            boolean first = true;
            for (Map.Entry<String, Long> entry : statusCounts.entrySet()) {
                if (!first) sb.append(", ");
                sb.append(entry.getKey()).append("=").append(entry.getValue());
                first = false;
            }
            sb.append("}");
            
            // 成功率
            if (totalLogCount > 0) {
                double successRate = (double) successLogCount / totalLogCount * 100;
                sb.append(", successRate=").append(String.format("%.2f%%", successRate));
            }
            
            sb.append("}");
            return sb.toString();
        }
    }
}

