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
}