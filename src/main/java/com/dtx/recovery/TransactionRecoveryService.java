package com.dtx.recovery;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionManager;
import com.dtx.core.TransactionStatus;
import com.dtx.manager.TransactionLogManager;
import com.dtx.monitor.TransactionMonitor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 事务恢复服务
 * 负责在系统重启后自动恢复未完成的事务
 */
@Service
public class TransactionRecoveryService implements InitializingBean, DisposableBean {
    
    private static final Logger logger = LoggerFactory.getLogger(TransactionRecoveryService.class);
    
    private final TransactionManager transactionManager;
    private final TransactionLogManager logManager;
    private final TransactionMonitor monitor;
    
    /**
     * 定时恢复任务执行器
     */
    private ScheduledExecutorService recoveryExecutor;
    
    /**
     * 恢复服务是否正在运行
     */
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    
    /**
     * 恢复统计
     */
    private final AtomicLong totalRecoveryAttempts = new AtomicLong(0);
    private final AtomicLong successfulRecoveries = new AtomicLong(0);
    private final AtomicLong failedRecoveries = new AtomicLong(0);
    
    /**
     * 恢复间隔（默认30秒）
     */
    private long recoveryIntervalSeconds = 30;
    
    /**
     * 最大恢复重试次数
     */
    private int maxRecoveryRetries = 3;
    
    /**
     * 事务超时阈值（默认5分钟，超过此时间的事务将被强制回滚）
     */
    private long transactionTimeoutThresholdMs = 300000;
    
    /**
     * 构造函数
     */
    public TransactionRecoveryService(TransactionManager transactionManager,
                                    TransactionLogManager logManager,
                                    TransactionMonitor monitor) {
        this.transactionManager = transactionManager;
        this.logManager = logManager;
        this.monitor = monitor;
    }
    
    @Override
    public void afterPropertiesSet() throws Exception {
        startRecoveryService();
    }
    
    @Override
    public void destroy() throws Exception {
        stopRecoveryService();
    }
    
    /**
     * 启动恢复服务
     */
    public void startRecoveryService() {
        if (isRunning.compareAndSet(false, true)) {
            recoveryExecutor = Executors.newScheduledThreadPool(1, r -> {
                Thread t = new Thread(r, "transaction-recovery");
                t.setDaemon(true);
                return t;
            });
            
            // 立即执行一次恢复
            recoveryExecutor.submit(this::performRecovery);
            
            // 定时恢复任务
            recoveryExecutor.scheduleAtFixedRate(
                this::performRecovery, 
                recoveryIntervalSeconds, 
                recoveryIntervalSeconds, 
                TimeUnit.SECONDS);
            
            logger.info("事务恢复服务已启动，恢复间隔: {}秒", recoveryIntervalSeconds);
        }
    }
    
    /**
     * 停止恢复服务
     */
    public void stopRecoveryService() {
        if (isRunning.compareAndSet(true, false)) {
            if (recoveryExecutor != null) {
                recoveryExecutor.shutdown();
                try {
                    if (!recoveryExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                        recoveryExecutor.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    recoveryExecutor.shutdownNow();
                }
            }
            logger.info("事务恢复服务已停止");
        }
    }
    
    /**
     * 执行事务恢复
     */
    private void performRecovery() {
        try {
            logger.debug("开始执行事务恢复检查...");
            
            // 获取所有未完成的事务
            List<TransactionContext> incompleteTransactions = logManager.getIncompleteTransactions();
            
            if (incompleteTransactions.isEmpty()) {
                logger.debug("没有需要恢复的事务");
                return;
            }
            
            logger.info("发现 {} 个未完成的事务，开始恢复处理", incompleteTransactions.size());
            
            long currentTime = System.currentTimeMillis();
            
            for (TransactionContext context : incompleteTransactions) {
                totalRecoveryAttempts.incrementAndGet();
                
                try {
                    if (shouldRecoverTransaction(context, currentTime)) {
                        recoverTransaction(context);
                    }
                } catch (Exception e) {
                    failedRecoveries.incrementAndGet();
                    logger.error("恢复事务失败: {}", context.getTransactionId(), e);
                    
                    // 记录到监控器
                    monitor.recordTransactionError(context.getTransactionId(), e);
                }
            }
            
        } catch (Exception e) {
            logger.error("执行事务恢复时发生错误", e);
        }
    }
    
    /**
     * 判断是否应该恢复事务
     */
    private boolean shouldRecoverTransaction(TransactionContext context, long currentTime) {
        // 检查事务是否超时
        long elapsedTime = currentTime - context.getStartTime().getTime();
        
        if (elapsedTime > transactionTimeoutThresholdMs) {
            logger.warn("事务 {} 已超时 {}ms，将被强制回滚", 
                    context.getTransactionId(), elapsedTime);
            return true;
        }
        
        // 检查事务状态
        TransactionStatus status = context.getStatus();
        
        switch (status) {
            case ACTIVE:
            case PREPARING:
            case PREPARED:
                // 这些状态的事务需要恢复
                return true;
                
            case COMMITTING:
            case ROLLING_BACK:
                // 正在提交或回滚的事务，检查是否卡住了
                return elapsedTime > context.getTimeout();
                
            case COMMITTED:
            case ROLLED_BACK:
                // 已完成的事务不需要恢复，但应该清理日志
                cleanupCompletedTransaction(context);
                return false;
                
            default:
                logger.warn("未知的事务状态: {} for transaction: {}", 
                        status, context.getTransactionId());
                return false;
        }
    }
    
    /**
     * 恢复单个事务
     */
    private void recoverTransaction(TransactionContext context) {
        String transactionId = context.getTransactionId();
        logger.info("开始恢复事务: {} 状态: {}", transactionId, context.getStatus());
        
        try {
            // 记录恢复尝试
            if (logManager instanceof com.dtx.manager.DatabaseTransactionLogManager) {
                ((com.dtx.manager.DatabaseTransactionLogManager) logManager)
                    .recordRecoveryAttempt(transactionId);
            }
            
            TransactionStatus status = context.getStatus();
            long elapsedTime = System.currentTimeMillis() - context.getStartTime().getTime();
            
            if (elapsedTime > transactionTimeoutThresholdMs) {
                // 超时事务强制回滚
                forceRollbackTransaction(context);
            } else {
                // 根据当前状态决定恢复策略
                switch (status) {
                    case ACTIVE:
                        // 活跃事务，检查是否可以继续或需要回滚
                        recoverActiveTransaction(context);
                        break;
                        
                    case PREPARING:
                        // 准备阶段的事务，尝试继续准备或回滚
                        recoverPreparingTransaction(context);
                        break;
                        
                    case PREPARED:
                        // 已准备的事务，尝试提交或回滚
                        recoverPreparedTransaction(context);
                        break;
                        
                    case COMMITTING:
                        // 正在提交的事务，尝试完成提交
                        recoverCommittingTransaction(context);
                        break;
                        
                    case ROLLING_BACK:
                        // 正在回滚的事务，尝试完成回滚
                        recoverRollingBackTransaction(context);
                        break;
                        
                    default:
                        logger.warn("无法恢复状态为 {} 的事务: {}", status, transactionId);
                }
            }
            
            successfulRecoveries.incrementAndGet();
            logger.info("事务恢复成功: {}", transactionId);
            
        } catch (Exception e) {
            logger.error("恢复事务失败: {}", transactionId, e);
            throw e;
        }
    }
    
    /**
     * 恢复活跃状态的事务
     */
    private void recoverActiveTransaction(TransactionContext context) {
        // 活跃事务通常表示业务操作正在进行中
        // 这里可以尝试重新执行或直接回滚
        logger.info("回滚活跃状态的事务: {}", context.getTransactionId());
        transactionManager.rollback(context.getTransactionId());
    }
    
    /**
     * 恢复准备阶段的事务
     */
    private void recoverPreparingTransaction(TransactionContext context) {
        // 准备阶段的事务可能需要重新准备或直接回滚
        logger.info("回滚准备阶段的事务: {}", context.getTransactionId());
        transactionManager.rollback(context.getTransactionId());
    }
    
    /**
     * 恢复已准备的事务
     */
    private void recoverPreparedTransaction(TransactionContext context) {
        // 已准备的事务应该根据业务逻辑决定是提交还是回滚
        // 这里简单地尝试提交，如果失败则回滚
        try {
            logger.info("尝试提交已准备的事务: {}", context.getTransactionId());
            transactionManager.commit(context.getTransactionId());
        } catch (Exception e) {
            logger.warn("提交失败，回滚事务: {}", context.getTransactionId(), e);
            transactionManager.rollback(context.getTransactionId());
        }
    }
    
    /**
     * 恢复正在提交的事务
     */
    private void recoverCommittingTransaction(TransactionContext context) {
        // 尝试完成提交
        try {
            logger.info("尝试完成提交事务: {}", context.getTransactionId());
            transactionManager.commit(context.getTransactionId());
        } catch (Exception e) {
            logger.error("完成提交失败，事务可能处于不一致状态: {}", 
                    context.getTransactionId(), e);
            // 这种情况需要人工干预
        }
    }
    
    /**
     * 恢复正在回滚的事务
     */
    private void recoverRollingBackTransaction(TransactionContext context) {
        // 尝试完成回滚
        try {
            logger.info("尝试完成回滚事务: {}", context.getTransactionId());
            transactionManager.rollback(context.getTransactionId());
        } catch (Exception e) {
            logger.error("完成回滚失败: {}", context.getTransactionId(), e);
        }
    }
    
    /**
     * 强制回滚超时事务
     */
    private void forceRollbackTransaction(TransactionContext context) {
        logger.warn("强制回滚超时事务: {}", context.getTransactionId());
        try {
            transactionManager.rollback(context.getTransactionId());
            monitor.recordTransactionComplete(context.getTransactionId(), TransactionStatus.ROLLED_BACK);
        } catch (Exception e) {
            logger.error("强制回滚失败: {}", context.getTransactionId(), e);
        }
    }
    
    /**
     * 清理已完成的事务
     */
    private void cleanupCompletedTransaction(TransactionContext context) {
        try {
            // 已完成的事务可以从日志中删除（可选）
            // logManager.removeTransactionLog(context.getTransactionId());
            logger.debug("已完成事务无需恢复: {}", context.getTransactionId());
        } catch (Exception e) {
            logger.warn("清理已完成事务失败: {}", context.getTransactionId(), e);
        }
    }
    
    /**
     * 获取恢复统计信息
     */
    public RecoveryStatistics getRecoveryStatistics() {
        RecoveryStatistics stats = new RecoveryStatistics();
        stats.totalRecoveryAttempts = totalRecoveryAttempts.get();
        stats.successfulRecoveries = successfulRecoveries.get();
        stats.failedRecoveries = failedRecoveries.get();
        stats.isRunning = isRunning.get();
        stats.recoveryIntervalSeconds = recoveryIntervalSeconds;
        
        if (stats.totalRecoveryAttempts > 0) {
            stats.successRate = (double) stats.successfulRecoveries / 
                               stats.totalRecoveryAttempts * 100;
        }
        
        return stats;
    }
    
    /**
     * 手动触发恢复
     */
    public void manualRecovery() {
        logger.info("手动触发事务恢复");
        if (recoveryExecutor != null && !recoveryExecutor.isShutdown()) {
            recoveryExecutor.submit(this::performRecovery);
        } else {
            performRecovery();
        }
    }
    
    // Getter和Setter方法
    
    public void setRecoveryIntervalSeconds(long recoveryIntervalSeconds) {
        this.recoveryIntervalSeconds = recoveryIntervalSeconds;
    }
    
    public void setMaxRecoveryRetries(int maxRecoveryRetries) {
        this.maxRecoveryRetries = maxRecoveryRetries;
    }
    
    public void setTransactionTimeoutThresholdMs(long transactionTimeoutThresholdMs) {
        this.transactionTimeoutThresholdMs = transactionTimeoutThresholdMs;
    }
    
    /**
     * 恢复统计信息类
     */
    public static class RecoveryStatistics {
        public long totalRecoveryAttempts = 0;
        public long successfulRecoveries = 0;
        public long failedRecoveries = 0;
        public boolean isRunning = false;
        public long recoveryIntervalSeconds = 30;
        public double successRate = 0.0;
        
        @Override
        public String toString() {
            return String.format("RecoveryStats{total=%d, success=%d, failed=%d, " +
                               "running=%s, interval=%ds, successRate=%.2f%%}",
                    totalRecoveryAttempts, successfulRecoveries, failedRecoveries,
                    isRunning, recoveryIntervalSeconds, successRate);
        }
    }
}