package com.dtx.audit;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionStatus;
import com.dtx.core.TransactionProtocol;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 事务审计日志服务
 * 记录事务的完整生命周期和关键操作，用于合规性和问题追踪
 */
@Service
public class TransactionAuditLogger {
    
    private static final Logger logger = LoggerFactory.getLogger(TransactionAuditLogger.class);
    
    private final DataSource dataSource;
    
    /**
     * 内存缓存审计记录，提高查询性能
     */
    private final Map<String, List<AuditRecord>> auditCache = new ConcurrentHashMap<>();
    
    /**
     * 读写锁保护缓存操作
     */
    private final ReentrantReadWriteLock cacheLock = new ReentrantReadWriteLock();
    
    /**
     * 最大缓存大小
     */
    private static final int MAX_CACHE_SIZE = 10000;
    
    // SQL语句
    private static final String CREATE_AUDIT_TABLE_SQL = 
        "CREATE TABLE IF NOT EXISTS dtx_audit_log (" +
        "  id BIGINT PRIMARY KEY AUTO_INCREMENT," +
        "  transaction_id VARCHAR(64) NOT NULL," +
        "  event_type VARCHAR(50) NOT NULL," +
        "  event_description TEXT," +
        "  old_status VARCHAR(20)," +
        "  new_status VARCHAR(20)," +
        "  protocol VARCHAR(20)," +
        "  participant_id VARCHAR(64)," +
        "  participant_action VARCHAR(50)," +
        "  error_message TEXT," +
        "  additional_data TEXT," +
        "  user_id VARCHAR(64)," +
        "  source_ip VARCHAR(45)," +
        "  user_agent TEXT," +
        "  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
        "  INDEX idx_transaction_id (transaction_id)," +
        "  INDEX idx_event_type (event_type)," +
        "  INDEX idx_create_time (create_time)" +
        ")";
    
    private static final String INSERT_AUDIT_SQL = 
        "INSERT INTO dtx_audit_log (transaction_id, event_type, event_description, " +
        "old_status, new_status, protocol, participant_id, participant_action, " +
        "error_message, additional_data, user_id, source_ip, user_agent) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    
    /**
     * 构造函数
     */
    public TransactionAuditLogger(DataSource dataSource) {
        this.dataSource = dataSource;
        initializeAuditTable();
    }
    
    /**
     * 初始化审计表
     */
    private void initializeAuditTable() {
        if (dataSource == null) {
            logger.warn("数据源未配置，审计日志将仅在内存中保存");
            return;
        }
        
        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(CREATE_AUDIT_TABLE_SQL);
            logger.info("事务审计表初始化完成");
        } catch (SQLException e) {
            logger.error("初始化审计表失败", e);
        }
    }
    
    /**
     * 记录事务开始审计
     */
    public void auditTransactionStart(TransactionContext context, String userId, String sourceIp, String userAgent) {
        AuditRecord record = new AuditRecord();
        record.transactionId = context.getTransactionId();
        record.eventType = AuditEventType.TRANSACTION_START;
        record.eventDescription = "事务开始";
        record.newStatus = context.getStatus().name();
        record.protocol = context.getProtocol().name();
        record.userId = userId;
        record.sourceIp = sourceIp;
        record.userAgent = userAgent;
        record.additionalData = buildTransactionInfo(context);
        
        saveAuditRecord(record);
    }
    
    /**
     * 记录事务状态变更审计
     */
    public void auditStatusChange(String transactionId, TransactionStatus oldStatus, 
                                TransactionStatus newStatus, String reason) {
        AuditRecord record = new AuditRecord();
        record.transactionId = transactionId;
        record.eventType = AuditEventType.STATUS_CHANGE;
        record.eventDescription = "事务状态变更: " + reason;
        record.oldStatus = oldStatus != null ? oldStatus.name() : null;
        record.newStatus = newStatus.name();
        
        saveAuditRecord(record);
    }
    
    /**
     * 保存审计记录
     */
    private void saveAuditRecord(AuditRecord record) {
        record.createTime = LocalDateTime.now();
        
        // 保存到内存缓存
        cacheLock.writeLock().lock();
        try {
            auditCache.computeIfAbsent(record.transactionId, k -> new ArrayList<>()).add(record);
            
            // 控制缓存大小
            if (auditCache.size() > MAX_CACHE_SIZE) {
                // 移除最老的一些记录
                String oldestKey = auditCache.keySet().iterator().next();
                auditCache.remove(oldestKey);
            }
        } finally {
            cacheLock.writeLock().unlock();
        }
        
        // 保存到数据库
        if (dataSource != null) {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(INSERT_AUDIT_SQL)) {
                
                stmt.setString(1, record.transactionId);
                stmt.setString(2, record.eventType.name());
                stmt.setString(3, record.eventDescription);
                stmt.setString(4, record.oldStatus);
                stmt.setString(5, record.newStatus);
                stmt.setString(6, record.protocol);
                stmt.setString(7, record.participantId);
                stmt.setString(8, record.participantAction);
                stmt.setString(9, record.errorMessage);
                stmt.setString(10, record.additionalData);
                stmt.setString(11, record.userId);
                stmt.setString(12, record.sourceIp);
                stmt.setString(13, record.userAgent);
                
                stmt.executeUpdate();
                
                logger.debug("审计记录已保存: {} - {}", record.transactionId, record.eventType);
            } catch (SQLException e) {
                logger.error("保存审计记录失败: {}", record.transactionId, e);
            }
        }
    }
    
    /**
     * 获取指定事务的审计记录
     */
    public List<AuditRecord> getAuditRecords(String transactionId) {
        // 先从缓存获取
        cacheLock.readLock().lock();
        try {
            List<AuditRecord> cachedRecords = auditCache.get(transactionId);
            if (cachedRecords != null) {
                return new ArrayList<>(cachedRecords);
            }
        } finally {
            cacheLock.readLock().unlock();
        }
        
        return new ArrayList<>(); // 简化实现，仅返回缓存结果
    }
    
    /**
     * 生成审计报告
     */
    public AuditReport generateAuditReport(String transactionId) {
        List<AuditRecord> records = getAuditRecords(transactionId);
        
        AuditReport report = new AuditReport();
        report.transactionId = transactionId;
        report.auditRecords = records;
        
        if (!records.isEmpty()) {
            AuditRecord firstRecord = records.get(0);
            AuditRecord lastRecord = records.get(records.size() - 1);
            
            report.startTime = firstRecord.createTime;
            report.endTime = lastRecord.createTime;
            report.protocol = firstRecord.protocol;
            report.finalStatus = lastRecord.newStatus;
            
            // 统计各种事件
            for (AuditRecord record : records) {
                report.eventCounts.put(record.eventType, 
                    report.eventCounts.getOrDefault(record.eventType, 0) + 1);
            }
        }
        
        return report;
    }
    
    /**
     * 构建事务信息字符串
     */
    private String buildTransactionInfo(TransactionContext context) {
        StringBuilder sb = new StringBuilder();
        sb.append("protocol=").append(context.getProtocol());
        sb.append(", timeout=").append(context.getTimeout());
        sb.append(", participants=").append(context.getParticipants().size());
        
        if (context.getAttributes() != null && !context.getAttributes().isEmpty()) {
            sb.append(", attributes=").append(context.getAttributes().keySet());
        }
        
        return sb.toString();
    }
    
    /**
     * 审计事件类型枚举
     */
    public enum AuditEventType {
        TRANSACTION_START,
        STATUS_CHANGE,
        PARTICIPANT_SUCCESS,
        PARTICIPANT_FAILURE,
        COMMIT_SUCCESS,
        COMMIT_FAILURE,
        ROLLBACK_SUCCESS,
        ROLLBACK_FAILURE,
        RECOVERY_SUCCESS,
        RECOVERY_FAILURE,
        SYSTEM_ERROR
    }
    
    /**
     * 审计记录类
     */
    public static class AuditRecord {
        public Long id;
        public String transactionId;
        public AuditEventType eventType;
        public String eventDescription;
        public String oldStatus;
        public String newStatus;
        public String protocol;
        public String participantId;
        public String participantAction;
        public String errorMessage;
        public String additionalData;
        public String userId;
        public String sourceIp;
        public String userAgent;
        public LocalDateTime createTime;
        
        @Override
        public String toString() {
            return String.format("AuditRecord{txId=%s, type=%s, desc='%s', time=%s}",
                    transactionId, eventType, eventDescription, 
                    createTime != null ? createTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "null");
        }
    }
    
    /**
     * 审计报告类
     */
    public static class AuditReport {
        public String transactionId;
        public LocalDateTime startTime;
        public LocalDateTime endTime;
        public String protocol;
        public String finalStatus;
        public boolean hasErrors = false;
        public List<AuditRecord> auditRecords = new ArrayList<>();
        public Map<AuditEventType, Integer> eventCounts = new ConcurrentHashMap<>();
        public List<String> errorMessages = new ArrayList<>();
        
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== 事务审计报告 ===").append("\n");
            sb.append("事务ID: ").append(transactionId).append("\n");
            sb.append("协议: ").append(protocol).append("\n");
            sb.append("开始时间: ").append(startTime != null ? 
                startTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "N/A").append("\n");
            sb.append("结束时间: ").append(endTime != null ? 
                endTime.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : "N/A").append("\n");
            sb.append("最终状态: ").append(finalStatus).append("\n");
            sb.append("是否有错误: ").append(hasErrors ? "是" : "否").append("\n");
            
            if (!eventCounts.isEmpty()) {
                sb.append("事件统计: ");
                eventCounts.forEach((type, count) -> 
                    sb.append(type).append("=").append(count).append(" "));
                sb.append("\n");
            }
            
            sb.append("审计记录数: ").append(auditRecords.size()).append("\n");
            
            return sb.toString();
        }
    }
}