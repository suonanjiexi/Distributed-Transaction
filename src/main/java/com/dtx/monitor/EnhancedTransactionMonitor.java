package com.dtx.monitor;

import com.dtx.core.TransactionStatus;
import com.dtx.core.TransactionProtocol;
import com.dtx.manager.DatabaseTransactionLogManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 增强的分布式事务监控器
 * 提供更全面的事务执行监控、性能分析和统计报告功能
 */
public class EnhancedTransactionMonitor extends TransactionMonitor {
    
    private static final Logger logger = LoggerFactory.getLogger(EnhancedTransactionMonitor.class);
    
    /**
     * 性能指标收集
     */
    private final Map<String, PerformanceMetrics> performanceMetrics = new ConcurrentHashMap<>();
    
    /**
     * 错误详情记录
     */
    private final Map<String, ErrorDetails> errorDetails = new ConcurrentHashMap<>();
    
    /**
     * 事务吞吐量统计（每分钟）
     */
    private final Map<String, AtomicLong> throughputCounters = new ConcurrentHashMap<>();
    
    /**
     * 历史统计数据（保留最近24小时）
     */
    private final List<HistoricalSnapshot> historicalSnapshots = new ArrayList<>();
    
    /**
     * 数据库日志管理器引用
     */
    private DatabaseTransactionLogManager logManager;
    
    /**
     * 读写锁保护历史数据
     */
    private final ReentrantReadWriteLock historyLock = new ReentrantReadWriteLock();
    
    /**
     * 最大历史快照数量（24小时 * 60分钟）
     */
    private static final int MAX_HISTORICAL_SNAPSHOTS = 1440;
    
    /**
     * 构造函数
     */
    public EnhancedTransactionMonitor() {
        super();
        startAdvancedMonitoring();
    }
    
    /**
     * 设置日志管理器
     */
    public void setLogManager(DatabaseTransactionLogManager logManager) {
        this.logManager = logManager;
    }
    
    /**
     * 启动高级监控功能
     */
    private void startAdvancedMonitoring() {
        // 每分钟收集性能快照
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "enhanced-transaction-monitor");
            t.setDaemon(true);
            return t;
        });
        
        // 性能快照任务
        scheduler.scheduleAtFixedRate(this::capturePerformanceSnapshot, 1, 1, TimeUnit.MINUTES);
        
        // 清理过期数据任务
        scheduler.scheduleAtFixedRate(this::cleanupExpiredData, 1, 1, TimeUnit.HOURS);
    }
    
    /**
     * 记录事务开始（增强版）
     */
    @Override
    public void recordTransactionStart(String transactionId, TransactionProtocol protocol) {
        super.recordTransactionStart(transactionId, protocol);
        
        // 记录性能指标
        PerformanceMetrics metrics = new PerformanceMetrics();
        metrics.transactionId = transactionId;
        metrics.protocol = protocol;
        metrics.startTime = System.currentTimeMillis();
        metrics.startTimestamp = LocalDateTime.now();
        
        performanceMetrics.put(transactionId, metrics);
        
        // 更新吞吐量计数器
        String timeKey = getCurrentTimeKey();
        throughputCounters.computeIfAbsent(timeKey, k -> new AtomicLong(0)).incrementAndGet();
    }
    
    /**
     * 记录事务完成（增强版）
     */
    @Override
    public void recordTransactionComplete(String transactionId, TransactionStatus finalStatus) {
        super.recordTransactionComplete(transactionId, finalStatus);
        
        // 更新性能指标
        PerformanceMetrics metrics = performanceMetrics.remove(transactionId);
        if (metrics != null) {
            metrics.endTime = System.currentTimeMillis();
            metrics.finalStatus = finalStatus;
            metrics.executionTime = metrics.endTime - metrics.startTime;
            
            // 存储到历史记录中用于分析
            if (metrics.executionTime > 0) {
                addCompletedMetrics(metrics);
            }
        }
    }
    
    /**
     * 记录事务错误（增强版）
     */
    @Override
    public void recordTransactionError(String transactionId, Throwable error) {
        super.recordTransactionError(transactionId, error);
        
        // 记录错误详情
        ErrorDetails details = new ErrorDetails();
        details.transactionId = transactionId;
        details.errorType = error.getClass().getSimpleName();
        details.errorMessage = error.getMessage();
        details.timestamp = LocalDateTime.now();
        details.stackTrace = getStackTraceString(error);
        
        errorDetails.put(transactionId, details);
        
        // 更新性能指标中的错误信息
        PerformanceMetrics metrics = performanceMetrics.get(transactionId);
        if (metrics != null) {
            metrics.hasError = true;
            metrics.errorType = error.getClass().getSimpleName();
        }
    }
    
    /**
     * 获取性能分析报告
     */
    public PerformanceAnalysisReport getPerformanceAnalysis() {
        PerformanceAnalysisReport report = new PerformanceAnalysisReport();
        
        // 基础统计
        TransactionStats basicStats = getTransactionStats();
        report.basicStats = basicStats;
        
        // 协议性能分析
        report.protocolPerformance = analyzeProtocolPerformance();
        
        // 吞吐量分析
        report.throughputAnalysis = analyzeThroughput();
        
        // 错误分析
        report.errorAnalysis = analyzeErrors();
        
        // 历史趋势分析
        report.trendAnalysis = analyzeTrends();
        
        // 数据库日志统计
        if (logManager != null) {
            report.logStatistics = logManager.getLogStatistics();
        }
        
        return report;
    }
    
    /**
     * 协议性能分析
     */
    private Map<TransactionProtocol, ProtocolMetrics> analyzeProtocolPerformance() {
        Map<TransactionProtocol, ProtocolMetrics> analysis = new ConcurrentHashMap<>();
        
        historyLock.readLock().lock();
        try {
            for (HistoricalSnapshot snapshot : historicalSnapshots) {
                for (PerformanceMetrics metrics : snapshot.completedTransactions) {
                    ProtocolMetrics protocolMetrics = analysis.computeIfAbsent(
                        metrics.protocol, k -> new ProtocolMetrics());
                    
                    protocolMetrics.totalCount++;
                    protocolMetrics.totalExecutionTime += metrics.executionTime;
                    
                    if (metrics.hasError) {
                        protocolMetrics.errorCount++;
                    }
                    
                    if (metrics.executionTime < protocolMetrics.minExecutionTime || 
                        protocolMetrics.minExecutionTime == 0) {
                        protocolMetrics.minExecutionTime = metrics.executionTime;
                    }
                    
                    if (metrics.executionTime > protocolMetrics.maxExecutionTime) {
                        protocolMetrics.maxExecutionTime = metrics.executionTime;
                    }
                }
            }
        } finally {
            historyLock.readLock().unlock();
        }
        
        // 计算平均值和成功率
        for (ProtocolMetrics metrics : analysis.values()) {
            if (metrics.totalCount > 0) {
                metrics.avgExecutionTime = metrics.totalExecutionTime / metrics.totalCount;
                metrics.successRate = (double) (metrics.totalCount - metrics.errorCount) / 
                                     metrics.totalCount * 100;
            }
        }
        
        return analysis;
    }
    
    /**
     * 吞吐量分析
     */
    private ThroughputMetrics analyzeThroughput() {
        ThroughputMetrics metrics = new ThroughputMetrics();
        
        long currentTime = System.currentTimeMillis();
        long oneHourAgo = currentTime - 3600000; // 1小时前
        
        for (Map.Entry<String, AtomicLong> entry : throughputCounters.entrySet()) {
            try {
                long timestamp = Long.parseLong(entry.getKey());
                if (timestamp >= oneHourAgo) {
                    metrics.hourlyThroughput += entry.getValue().get();
                }
            } catch (NumberFormatException e) {
                // 忽略无效的时间键
            }
        }
        
        metrics.currentMinuteThroughput = throughputCounters
            .getOrDefault(getCurrentTimeKey(), new AtomicLong(0)).get();
        
        return metrics;
    }
    
    /**
     * 错误分析
     */
    private ErrorAnalysis analyzeErrors() {
        ErrorAnalysis analysis = new ErrorAnalysis();
        
        for (ErrorDetails details : errorDetails.values()) {
            analysis.totalErrors++;
            
            String errorType = details.errorType;
            analysis.errorTypeCount.put(errorType, 
                analysis.errorTypeCount.getOrDefault(errorType, 0L) + 1);
        }
        
        return analysis;
    }
    
    /**
     * 趋势分析
     */
    private TrendAnalysis analyzeTrends() {
        TrendAnalysis analysis = new TrendAnalysis();
        
        historyLock.readLock().lock();
        try {
            if (historicalSnapshots.size() >= 2) {
                // 比较最新和之前的快照
                HistoricalSnapshot latest = historicalSnapshots.get(historicalSnapshots.size() - 1);
                HistoricalSnapshot previous = historicalSnapshots.get(historicalSnapshots.size() - 2);
                
                analysis.throughputTrend = latest.throughput - previous.throughput;
                analysis.avgExecutionTimeTrend = latest.avgExecutionTime - previous.avgExecutionTime;
                analysis.errorRateTrend = latest.errorRate - previous.errorRate;
            }
        } finally {
            historyLock.readLock().unlock();
        }
        
        return analysis;
    }
    
    /**
     * 捕获性能快照
     */
    private void capturePerformanceSnapshot() {
        try {
            HistoricalSnapshot snapshot = new HistoricalSnapshot();
            snapshot.timestamp = LocalDateTime.now();
            snapshot.throughput = getCurrentMinuteThroughput();
            
            // 计算当前平均执行时间和错误率
            TransactionStats stats = getTransactionStats();
            snapshot.avgExecutionTime = stats.averageExecutionTime;
            
            if (stats.totalCompletedTransactions > 0) {
                snapshot.errorRate = (double) stats.totalErrorCount / 
                                   stats.totalCompletedTransactions * 100;
            }
            
            // 复制当前完成的事务指标
            snapshot.completedTransactions = new ArrayList<>();
            
            historyLock.writeLock().lock();
            try {
                historicalSnapshots.add(snapshot);
                
                // 保持最大数量限制
                if (historicalSnapshots.size() > MAX_HISTORICAL_SNAPSHOTS) {
                    historicalSnapshots.remove(0);
                }
            } finally {
                historyLock.writeLock().unlock();
            }
            
            logger.debug("性能快照已捕获: {}", snapshot);
        } catch (Exception e) {
            logger.error("捕获性能快照失败", e);
        }
    }
    
    /**
     * 清理过期数据
     */
    private void cleanupExpiredData() {
        try {
            long currentTime = System.currentTimeMillis();
            long oneDayAgo = currentTime - 86400000; // 24小时前
            
            // 清理过期的吞吐量计数器
            throughputCounters.entrySet().removeIf(entry -> {
                try {
                    long timestamp = Long.parseLong(entry.getKey());
                    return timestamp < oneDayAgo;
                } catch (NumberFormatException e) {
                    return true; // 清理无效键
                }
            });
            
            // 清理过期的错误详情
            errorDetails.entrySet().removeIf(entry -> {
                LocalDateTime errorTime = entry.getValue().timestamp;
                return errorTime.isBefore(LocalDateTime.now().minusDays(1));
            });
            
            logger.debug("过期监控数据已清理");
        } catch (Exception e) {
            logger.error("清理过期数据失败", e);
        }
    }
    
    /**
     * 获取当前时间键（分钟级别）
     */
    private String getCurrentTimeKey() {
        return String.valueOf(System.currentTimeMillis() / 60000 * 60000);
    }
    
    /**
     * 获取当前分钟吞吐量
     */
    private long getCurrentMinuteThroughput() {
        return throughputCounters.getOrDefault(getCurrentTimeKey(), new AtomicLong(0)).get();
    }
    
    /**
     * 添加已完成的指标到历史记录
     */
    private void addCompletedMetrics(PerformanceMetrics metrics) {
        historyLock.writeLock().lock();
        try {
            if (!historicalSnapshots.isEmpty()) {
                HistoricalSnapshot latest = historicalSnapshots.get(historicalSnapshots.size() - 1);
                if (latest.completedTransactions == null) {
                    latest.completedTransactions = new ArrayList<>();
                }
                latest.completedTransactions.add(metrics);
            }
        } finally {
            historyLock.writeLock().unlock();
        }
    }
    
    /**
     * 获取堆栈跟踪字符串
     */
    private String getStackTraceString(Throwable throwable) {
        if (throwable == null) return "";
        
        StringBuilder sb = new StringBuilder();
        StackTraceElement[] elements = throwable.getStackTrace();
        for (int i = 0; i < Math.min(elements.length, 5); i++) { // 只保留前5行
            sb.append(elements[i].toString()).append("\n");
        }
        return sb.toString();
    }
    
    // 内部类定义...
    
    /**
     * 性能指标类
     */
    public static class PerformanceMetrics {
        public String transactionId;
        public TransactionProtocol protocol;
        public long startTime;
        public long endTime;
        public long executionTime;
        public LocalDateTime startTimestamp;
        public TransactionStatus finalStatus;
        public boolean hasError = false;
        public String errorType;
    }
    
    /**
     * 错误详情类
     */
    public static class ErrorDetails {
        public String transactionId;
        public String errorType;
        public String errorMessage;
        public String stackTrace;
        public LocalDateTime timestamp;
    }
    
    /**
     * 历史快照类
     */
    public static class HistoricalSnapshot {
        public LocalDateTime timestamp;
        public long throughput;
        public long avgExecutionTime;
        public double errorRate;
        public List<PerformanceMetrics> completedTransactions;
        
        @Override
        public String toString() {
            return String.format("Snapshot{time=%s, throughput=%d, avgTime=%dms, errorRate=%.2f%%}",
                timestamp.format(DateTimeFormatter.ofPattern("HH:mm")), 
                throughput, avgExecutionTime, errorRate);
        }
    }
    
    /**
     * 协议指标类
     */
    public static class ProtocolMetrics {
        public long totalCount = 0;
        public long errorCount = 0;
        public long totalExecutionTime = 0;
        public long avgExecutionTime = 0;
        public long minExecutionTime = 0;
        public long maxExecutionTime = 0;
        public double successRate = 0.0;
    }
    
    /**
     * 吞吐量指标类
     */
    public static class ThroughputMetrics {
        public long currentMinuteThroughput = 0;
        public long hourlyThroughput = 0;
    }
    
    /**
     * 错误分析类
     */
    public static class ErrorAnalysis {
        public long totalErrors = 0;
        public Map<String, Long> errorTypeCount = new ConcurrentHashMap<>();
    }
    
    /**
     * 趋势分析类
     */
    public static class TrendAnalysis {
        public long throughputTrend = 0; // 正数表示增长，负数表示下降
        public long avgExecutionTimeTrend = 0; // 正数表示变慢，负数表示变快
        public double errorRateTrend = 0.0; // 正数表示错误率上升
    }
    
    /**
     * 性能分析报告类
     */
    public static class PerformanceAnalysisReport {
        public TransactionStats basicStats;
        public Map<TransactionProtocol, ProtocolMetrics> protocolPerformance;
        public ThroughputMetrics throughputAnalysis;
        public ErrorAnalysis errorAnalysis;
        public TrendAnalysis trendAnalysis;
        public DatabaseTransactionLogManager.LogStatistics logStatistics;
        
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== 事务性能分析报告 ===\n");
            
            if (basicStats != null) {
                sb.append("基础统计: ").append(basicStats).append("\n");
            }
            
            if (throughputAnalysis != null) {
                sb.append("吞吐量: 当前分钟=").append(throughputAnalysis.currentMinuteThroughput)
                  .append(", 每小时=").append(throughputAnalysis.hourlyThroughput).append("\n");
            }
            
            if (errorAnalysis != null) {
                sb.append("错误统计: 总数=").append(errorAnalysis.totalErrors).append("\n");
            }
            
            if (trendAnalysis != null) {
                sb.append("趋势分析: 吞吐量变化=").append(trendAnalysis.throughputTrend)
                  .append(", 响应时间变化=").append(trendAnalysis.avgExecutionTimeTrend).append("ms\n");
            }
            
            if (logStatistics != null) {
                sb.append("日志统计: ").append(logStatistics).append("\n");
            }
            
            return sb.toString();
        }
    }
}