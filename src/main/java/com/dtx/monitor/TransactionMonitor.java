package com.dtx.monitor;

import com.dtx.core.TransactionStatus;
import com.dtx.core.TransactionProtocol;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 分布式事务监控器
 * 提供事务执行的性能监控和统计信息
 */
public class TransactionMonitor {
    
    private static final Logger logger = LoggerFactory.getLogger(TransactionMonitor.class);
    
    /**
     * 单例实例
     */
    private static volatile TransactionMonitor instance;
    
    /**
     * 事务计数器 - 按协议分类
     */
    private final Map<TransactionProtocol, LongAdder> transactionCountsByProtocol = new ConcurrentHashMap<>();
    
    /**
     * 事务计数器 - 按状态分类
     */
    private final Map<TransactionStatus, LongAdder> transactionCountsByStatus = new ConcurrentHashMap<>();
    
    /**
     * 事务执行时间统计
     */
    private final Map<String, Long> transactionStartTimes = new ConcurrentHashMap<>();
    
    /**
     * 平均执行时间（毫秒）
     */
    private final AtomicLong totalExecutionTime = new AtomicLong(0);
    private final AtomicLong completedTransactions = new AtomicLong(0);
    
    /**
     * 错误计数
     */
    private final LongAdder errorCount = new LongAdder();
    
    /**
     * 超时计数
     */
    private final LongAdder timeoutCount = new LongAdder();
    
    /**
     * 定时任务执行器
     */
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1, r -> {
        Thread t = new Thread(r, "transaction-monitor");
        t.setDaemon(true);
        return t;
    });
    
    /**
     * 是否启用详细日志
     */
    private boolean verboseLogging = false;
    
    /**
     * 受保护构造函数，允许子类继承
     */
    protected TransactionMonitor() {
        // 初始化计数器
        for (TransactionProtocol protocol : TransactionProtocol.values()) {
            transactionCountsByProtocol.put(protocol, new LongAdder());
        }
        
        for (TransactionStatus status : TransactionStatus.values()) {
            transactionCountsByStatus.put(status, new LongAdder());
        }
        
        // 启动定时报告任务
        startPeriodicReporting();
    }
    
    /**
     * 获取单例实例
     */
    public static TransactionMonitor getInstance() {
        if (instance == null) {
            synchronized (TransactionMonitor.class) {
                if (instance == null) {
                    instance = new TransactionMonitor();
                }
            }
        }
        return instance;
    }
    
    /**
     * 记录事务开始
     */
    public void recordTransactionStart(String transactionId, TransactionProtocol protocol) {
        transactionStartTimes.put(transactionId, System.currentTimeMillis());
        transactionCountsByProtocol.get(protocol).increment();
        
        if (verboseLogging) {
            logger.debug("事务开始监控: {} 协议: {}", transactionId, protocol);
        }
    }
    
    /**
     * 记录事务状态变更
     */
    public void recordTransactionStatusChange(String transactionId, 
                                            TransactionStatus oldStatus, 
                                            TransactionStatus newStatus) {
        transactionCountsByStatus.get(newStatus).increment();
        
        if (verboseLogging) {
            logger.debug("事务状态变更: {} {} -> {}", transactionId, oldStatus, newStatus);
        }
    }
    
    /**
     * 记录事务完成
     */
    public void recordTransactionComplete(String transactionId, TransactionStatus finalStatus) {
        Long startTime = transactionStartTimes.remove(transactionId);
        if (startTime != null) {
            long executionTime = System.currentTimeMillis() - startTime;
            totalExecutionTime.addAndGet(executionTime);
            completedTransactions.incrementAndGet();
            
            if (verboseLogging) {
                logger.debug("事务完成监控: {} 状态: {} 耗时: {}ms", 
                        transactionId, finalStatus, executionTime);
            }
        }
        
        // 记录特殊状态
        if (finalStatus == TransactionStatus.TIMEOUT) {
            timeoutCount.increment();
        } else if (finalStatus == TransactionStatus.ROLLBACK_FAILED || 
                  finalStatus == TransactionStatus.COMMIT_FAILED) {
            errorCount.increment();
        }
    }
    
    /**
     * 记录事务错误
     */
    public void recordTransactionError(String transactionId, Throwable error) {
        errorCount.increment();
        
        if (verboseLogging) {
            logger.debug("事务错误监控: {} 错误: {}", transactionId, error.getMessage());
        }
    }
    
    /**
     * 获取事务统计信息
     */
    public TransactionStats getTransactionStats() {
        TransactionStats stats = new TransactionStats();
        
        // 协议统计
        for (Map.Entry<TransactionProtocol, LongAdder> entry : transactionCountsByProtocol.entrySet()) {
            stats.protocolCounts.put(entry.getKey(), entry.getValue().longValue());
        }
        
        // 状态统计
        for (Map.Entry<TransactionStatus, LongAdder> entry : transactionCountsByStatus.entrySet()) {
            stats.statusCounts.put(entry.getKey(), entry.getValue().longValue());
        }
        
        // 性能统计
        long completed = completedTransactions.get();
        if (completed > 0) {
            stats.averageExecutionTime = totalExecutionTime.get() / completed;
        }
        
        stats.totalCompletedTransactions = completed;
        stats.totalErrorCount = errorCount.longValue();
        stats.totalTimeoutCount = timeoutCount.longValue();
        stats.activeTransactionCount = transactionStartTimes.size();
        
        return stats;
    }
    
    /**
     * 重置统计信息
     */
    public void resetStats() {
        transactionCountsByProtocol.values().forEach(LongAdder::reset);
        transactionCountsByStatus.values().forEach(LongAdder::reset);
        transactionStartTimes.clear();
        totalExecutionTime.set(0);
        completedTransactions.set(0);
        errorCount.reset();
        timeoutCount.reset();
        
        logger.info("事务监控统计信息已重置");
    }
    
    /**
     * 设置详细日志记录
     */
    public void setVerboseLogging(boolean verbose) {
        this.verboseLogging = verbose;
        logger.info("详细日志记录已{}", verbose ? "启用" : "禁用");
    }
    
    /**
     * 启动定时报告
     */
    private void startPeriodicReporting() {
        scheduler.scheduleAtFixedRate(() -> {
            try {
                TransactionStats stats = getTransactionStats();
                logger.info("事务监控报告: {}", stats);
            } catch (Exception e) {
                logger.error("生成监控报告失败", e);
            }
        }, 60, 60, TimeUnit.SECONDS); // 每分钟报告一次
    }
    
    /**
     * 关闭监控器
     */
    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            scheduler.shutdownNow();
        }
        
        logger.info("事务监控器已关闭");
    }
    
    /**
     * 事务统计信息类
     */
    public static class TransactionStats {
        public Map<TransactionProtocol, Long> protocolCounts = new ConcurrentHashMap<>();
        public Map<TransactionStatus, Long> statusCounts = new ConcurrentHashMap<>();
        public long averageExecutionTime = 0;
        public long totalCompletedTransactions = 0;
        public long totalErrorCount = 0;
        public long totalTimeoutCount = 0;
        public long activeTransactionCount = 0;
        
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("TransactionStats{");
            sb.append("completed=").append(totalCompletedTransactions);
            sb.append(", active=").append(activeTransactionCount);
            sb.append(", avgTime=").append(averageExecutionTime).append("ms");
            sb.append(", errors=").append(totalErrorCount);
            sb.append(", timeouts=").append(totalTimeoutCount);
            
            // 协议分布
            sb.append(", protocols={");
            boolean first = true;
            for (Map.Entry<TransactionProtocol, Long> entry : protocolCounts.entrySet()) {
                if (!first) sb.append(", ");
                sb.append(entry.getKey()).append("=").append(entry.getValue());
                first = false;
            }
            sb.append("}");
            
            // 成功率
            long totalTransactions = totalCompletedTransactions + totalErrorCount;
            if (totalTransactions > 0) {
                double successRate = (double) (totalTransactions - totalErrorCount) / totalTransactions * 100;
                sb.append(", successRate=").append(String.format("%.2f%%", successRate));
            }
            
            sb.append("}");
            return sb.toString();
        }
    }
}