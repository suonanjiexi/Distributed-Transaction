package com.dtx.spring;

import com.dtx.core.TransactionProtocol;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分布式事务配置属性
 */
@ConfigurationProperties(prefix = "dtx")
public class DtxProperties {

    /**
     * 是否启用分布式事务
     */
    private boolean enabled = true;

    /**
     * 默认事务协议
     */
    private TransactionProtocol defaultProtocol = TransactionProtocol.TCC;

    /**
     * 默认事务超时时间（毫秒）
     */
    private long defaultTimeout = 30000;

    /**
     * 是否启用事务日志
     */
    private boolean enableTransactionLog = true;

    /**
     * 事务日志存储类型：memory, file, database
     */
    private String transactionLogStorage = "memory";

    /**
     * 事务日志文件路径（当存储类型为file时有效）
     */
    private String transactionLogFilePath = "./transaction-logs";

    /**
     * 是否启用事务恢复
     */
    private boolean enableRecovery = true;

    /**
     * 事务恢复间隔（毫秒）
     */
    private long recoveryInterval = 60000;

    /**
     * 最大恢复尝试次数
     */
    private int maxRecoveryAttempts = 5;

    /**
     * 是否启用异步提交
     */
    private boolean enableAsyncCommit = false;

    /**
     * 异步提交线程池大小
     */
    private int asyncCommitThreadPoolSize = 5;

    /**
     * 是否启用事务超时检测
     */
    private boolean enableTimeoutCheck = true;

    /**
     * 事务超时检测间隔（毫秒）
     */
    private long timeoutCheckInterval = 1000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public TransactionProtocol getDefaultProtocol() {
        return defaultProtocol;
    }

    public void setDefaultProtocol(TransactionProtocol defaultProtocol) {
        this.defaultProtocol = defaultProtocol;
    }

    public long getDefaultTimeout() {
        return defaultTimeout;
    }

    public void setDefaultTimeout(long defaultTimeout) {
        this.defaultTimeout = defaultTimeout;
    }

    public boolean isEnableTransactionLog() {
        return enableTransactionLog;
    }

    public void setEnableTransactionLog(boolean enableTransactionLog) {
        this.enableTransactionLog = enableTransactionLog;
    }

    public String getTransactionLogStorage() {
        return transactionLogStorage;
    }

    public void setTransactionLogStorage(String transactionLogStorage) {
        this.transactionLogStorage = transactionLogStorage;
    }

    public String getTransactionLogFilePath() {
        return transactionLogFilePath;
    }

    public void setTransactionLogFilePath(String transactionLogFilePath) {
        this.transactionLogFilePath = transactionLogFilePath;
    }

    public boolean isEnableRecovery() {
        return enableRecovery;
    }

    public void setEnableRecovery(boolean enableRecovery) {
        this.enableRecovery = enableRecovery;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    public void setRecoveryInterval(long recoveryInterval) {
        this.recoveryInterval = recoveryInterval;
    }

    public int getMaxRecoveryAttempts() {
        return maxRecoveryAttempts;
    }

    public void setMaxRecoveryAttempts(int maxRecoveryAttempts) {
        this.maxRecoveryAttempts = maxRecoveryAttempts;
    }

    public boolean isEnableAsyncCommit() {
        return enableAsyncCommit;
    }

    public void setEnableAsyncCommit(boolean enableAsyncCommit) {
        this.enableAsyncCommit = enableAsyncCommit;
    }

    public int getAsyncCommitThreadPoolSize() {
        return asyncCommitThreadPoolSize;
    }

    public void setAsyncCommitThreadPoolSize(int asyncCommitThreadPoolSize) {
        this.asyncCommitThreadPoolSize = asyncCommitThreadPoolSize;
    }

    public boolean isEnableTimeoutCheck() {
        return enableTimeoutCheck;
    }

    public void setEnableTimeoutCheck(boolean enableTimeoutCheck) {
        this.enableTimeoutCheck = enableTimeoutCheck;
    }

    public long getTimeoutCheckInterval() {
        return timeoutCheckInterval;
    }

    public void setTimeoutCheckInterval(long timeoutCheckInterval) {
        this.timeoutCheckInterval = timeoutCheckInterval;
    }
}