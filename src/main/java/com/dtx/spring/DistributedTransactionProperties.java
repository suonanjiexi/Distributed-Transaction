package com.dtx.spring;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分布式事务配置属性
 */
@Data
@ConfigurationProperties(prefix = "dtx")
public class DistributedTransactionProperties {

    /**
     * 是否启用分布式事务
     */
    private boolean enabled = true;

    /**
     * 默认事务超时时间（毫秒）
     */
    private long defaultTimeout = 30000;

    /**
     * 超时检查间隔（毫秒）
     */
    private long timeoutCheckInterval = 10000;

    /**
     * 事务恢复间隔（毫秒）
     */
    private long recoveryInterval = 30000;

    /**
     * 最大重试次数
     */
    private int maxRetries = 3;

    /**
     * 重试间隔（毫秒）
     */
    private long retryInterval = 1000;

    /**
     * 是否启用异步提交
     */
    private boolean asyncCommit = false;

    /**
     * 是否启用异步回滚
     */
    private boolean asyncRollback = false;

    /**
     * 是否启用事务日志
     */
    private boolean enableTransactionLog = true;
    
    /**
     * 是否启用增强监控
     */
    private boolean enableEnhancedMonitor = true;
    
    /**
     * 是否启用事务恢复
     */
    private boolean enableRecovery = true;
    
    /**
     * 是否启用审计日志
     */
    private boolean enableAudit = false;
    
    /**
     * 性能监控配置
     */
    private MonitoringProperties monitoring = new MonitoringProperties();
    
    /**
     * 恢复配置
     */
    private RecoveryProperties recovery = new RecoveryProperties();

    /**
     * 数据库适配器配置
     */
    private DatabaseAdapterProperties database = new DatabaseAdapterProperties();

    // Getter methods
    public boolean isEnabled() {
        return enabled;
    }

    public long getDefaultTimeout() {
        return defaultTimeout;
    }

    public long getTimeoutCheckInterval() {
        return timeoutCheckInterval;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    public DatabaseAdapterProperties getDatabase() {
        return database;
    }
    
    public MonitoringProperties getMonitoring() {
        return monitoring;
    }
    
    public RecoveryProperties getRecovery() {
        return recovery;
    }
    
    public boolean isEnableEnhancedMonitor() {
        return enableEnhancedMonitor;
    }
    
    public boolean isEnableRecovery() {
        return enableRecovery;
    }
    
    public boolean isEnableAudit() {
        return enableAudit;
    }

    /**
     * 数据库适配器配置属性
     */
    @Data
    public static class DatabaseAdapterProperties {
        /**
         * 数据库类型（mysql, postgresql）
         */
        private String type = "mysql";

        /**
         * 是否启用XA事务
         */
        private boolean enableXa = false;

        /**
         * 是否自动创建事务表
         */
        private boolean autoCreateTable = true;

        /**
         * 事务表名前缀
         */
        private String tablePrefix = "dtx_";
        
        // Getter methods
        public String getType() {
            return type;
        }
        
        public String getTablePrefix() {
            return tablePrefix;
        }
        
        public boolean isAutoCreateTable() {
            return autoCreateTable;
        }
        
        public boolean isEnableXa() {
            return enableXa;
        }
    }
    
    /**
     * 监控配置属性
     */
    @Data
    public static class MonitoringProperties {
        /**
         * 是否启用详细日志
         */
        private boolean verboseLogging = false;
        
        /**
         * 性能快照间隔（分钟）
         */
        private int snapshotIntervalMinutes = 1;
        
        /**
         * 历史数据保留小时数
         */
        private int historyRetentionHours = 24;
        
        /**
         * 内存缓存最大大小
         */
        private int maxCacheSize = 10000;
        
        /**
         * 定时报告间隔（分钟）
         */
        private int reportIntervalMinutes = 60;
    }
    
    /**
     * 恢复配置属性
     */
    @Data
    public static class RecoveryProperties {
        /**
         * 事务超时阈值（毫秒）
         */
        private long transactionTimeoutThresholdMs = 300000; // 5分钟
        
        /**
         * 最大恢复重试次数
         */
        private int maxRecoveryRetries = 3;
        
        /**
         * 是否自动清理已完成的事务
         */
        private boolean autoCleanupCompleted = true;
        
        /**
         * 已完成事务清理延迟（小时）
         */
        private int completedTransactionCleanupDelayHours = 24;
    }
}