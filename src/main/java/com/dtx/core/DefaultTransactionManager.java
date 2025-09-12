package com.dtx.core;

import com.dtx.coordinator.TccCoordinator;
import com.dtx.coordinator.ThreePcCoordinator;
import com.dtx.coordinator.TwoPcCoordinator;
import com.dtx.exception.TransactionException;
import com.dtx.manager.TransactionLogManager;
import com.dtx.manager.DatabaseTransactionLogManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.List;
import java.util.ArrayList;

/**
 * 默认事务管理器实现
 * 实现TransactionManager接口，提供分布式事务的核心功能
 */
public class DefaultTransactionManager implements TransactionManager {
    
    private static final Logger logger = LoggerFactory.getLogger(DefaultTransactionManager.class);
    
    /**
     * 事务协调器映射表
     * 根据事务协议类型映射到对应的协调器实现
     */
    private final Map<TransactionProtocol, TransactionCoordinator> coordinators = new ConcurrentHashMap<>();
    
    /**
     * 事务上下文存储
     * 存储所有活动事务的上下文信息
     */
    private final Map<String, TransactionContext> transactionContexts = new ConcurrentHashMap<>();
    
    /**
     * 线程本地变量，存储当前线程关联的事务ID
     */
    private final ThreadLocal<String> currentTransactionId = new ThreadLocal<>();
    
    /**
     * 事务日志管理器
     */
    private TransactionLogManager logManager;
    
    /**
     * 定时任务执行器
     */
    private final ScheduledExecutorService scheduledExecutor;
    
    /**
     * 异步任务执行器
     */
    private final ExecutorService asyncExecutor;
    
    /**
     * 超时检查间隔，默认10秒
     */
    private final long timeoutCheckInterval;
    
    /**
     * 事务恢复间隔，默认30秒
     */
    private final long recoveryInterval;
    
    /**
     * 是否已关闭
     */
    private volatile boolean shutdown = false;
    
    /**
     * 构造函数
     * 初始化事务协调器
     */
    public DefaultTransactionManager() {
        this(10000, 30000);
    }
    
    /**
     * 构造函数
     * 
     * @param timeoutCheckInterval 超时检查间隔
     * @param recoveryInterval 事务恢复间隔
     */
    public DefaultTransactionManager(long timeoutCheckInterval, long recoveryInterval) {
        this.timeoutCheckInterval = timeoutCheckInterval;
        this.recoveryInterval = recoveryInterval;
        
        // 初始化各协议的协调器
        coordinators.put(TransactionProtocol.TWO_PHASE_COMMIT, new TwoPcCoordinator());
        coordinators.put(TransactionProtocol.THREE_PHASE_COMMIT, new ThreePcCoordinator());
        coordinators.put(TransactionProtocol.TCC, new TccCoordinator());
        
        // 初始化事务日志管理器
        this.logManager = new DatabaseTransactionLogManager();
        
        // 初始化线程池
        this.scheduledExecutor = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "dtx-scheduler");
            t.setDaemon(true);
            return t;
        });
        
        this.asyncExecutor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "dtx-async");
            t.setDaemon(true);
            return t;
        });
        
        // 启动定时任务
        startScheduledTasks();
        
        logger.info("分布式事务管理器初始化完成");
    }
    
    @Override
    public TransactionContext begin(TransactionProtocol protocol, long timeout) throws TransactionException {
        if (shutdown) {
            throw new TransactionException("事务管理器已关闭");
        }
        
        if (protocol == null) {
            throw new TransactionException("事务协议不能为空");
        }
        
        if (timeout <= 0) {
            throw new TransactionException("超时时间必须大于0: " + timeout);
        }
        
        // 检查当前线程是否已有事务
        String currentTxId = currentTransactionId.get();
        if (currentTxId != null) {
            logger.warn("当前线程已存在事务: {}, 新事务协议: {}", currentTxId, protocol);
            throw new TransactionException("当前线程已存在事务: " + currentTxId + 
                    ", 请先提交或回滚现有事务");
        }
        
        // 创建事务上下文
        TransactionContext context = TransactionContext.create(protocol, timeout);
        String txId = context.getTransactionId();
        
        // 获取协调器
        TransactionCoordinator coordinator = getCoordinator(protocol);
        if (coordinator == null) {
            throw new TransactionException("不支持的事务协议: " + protocol + 
                    ", 支持的协议: " + coordinators.keySet());
        }
        
        try {
            // 开始事务
            coordinator.begin(context);
            
            // 存储事务上下文
            transactionContexts.put(txId, context);
            currentTransactionId.set(txId);
            
            // 记录事务日志
            if (logManager != null) {
                logManager.logTransactionBegin(context);
            }
            
            logger.info("事务已开始 [{}] 协议: {}, 超时: {}ms", txId, protocol, timeout);
            
            return context;
        } catch (Exception e) {
            // 清理资源
            cleanup(txId);
            logger.error("开始事务失败 [{}] 协议: {}", txId, protocol, e);
            throw new TransactionException("开始事务失败: " + e.getMessage(), e);
        }
    }
    
    @Override
    public void commit(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("事务上下文不能为空");
        }
        
        String txId = context.getTransactionId();
        TransactionProtocol protocol = context.getProtocol();
        
        logger.info("提交事务 [{}] 协议: {}, 状态: {}", txId, protocol, context.getStatus());
        
        try {
            // 检查事务状态
            if (context.getStatus() == TransactionStatus.COMMITTED) {
                logger.warn("事务已提交: {}", txId);
                return;
            }
            
            if (context.getStatus() == TransactionStatus.ROLLED_BACK) {
                throw new TransactionException("事务已回滚，无法提交: " + txId + 
                        ", 状态: " + context.getStatus());
            }
            
            // 检查超时
            if (context.isTimeout()) {
                logger.warn("事务超时，执行回滚: {} (已执行: {}ms, 超时: {}ms)", 
                        txId, context.getElapsedTime(), context.getTimeout());
                rollback(context);
                throw new TransactionException("事务超时: " + txId + 
                        ", 已执行: " + context.getElapsedTime() + "ms");
            }
            
            // 获取对应的协调器
            TransactionCoordinator coordinator = getCoordinator(protocol);
            if (coordinator == null) {
                throw new TransactionException("不支持的事务协议: " + protocol);
            }
            
            // 检查是否有参与者
            if (context.getParticipants().isEmpty()) {
                logger.info("事务无参与者，直接提交: {}", txId);
                context.setStatus(TransactionStatus.COMMITTED);
                if (logManager != null) {
                    logManager.logTransactionCommit(context);
                }
                return;
            }
            
            // 提交事务
            boolean result = coordinator.commit(context);
            
            if (result) {
                // 记录提交日志
                if (logManager != null) {
                    logManager.logTransactionCommit(context);
                }
                logger.info("事务提交成功 [{}], 耗时: {}ms", txId, context.getElapsedTime());
            } else {
                logger.warn("事务提交失败 [{}]", txId);
                throw new TransactionException("事务提交失败: " + txId);
            }
        } catch (TransactionException e) {
            throw e;
        } catch (Exception e) {
            logger.error("提交事务时发生异常 [{}]", txId, e);
            context.setStatus(TransactionStatus.COMMIT_FAILED);
            throw new TransactionException("提交事务失败: " + e.getMessage(), e);
        } finally {
            // 清理事务上下文
            cleanup(txId);
        }
    }
    
    @Override
    public void rollback(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("事务上下文不能为空");
        }
        
        String txId = context.getTransactionId();
        TransactionProtocol protocol = context.getProtocol();
        
        logger.info("回滚事务 [{}] 协议: {}", txId, protocol);
        
        try {
            // 检查事务状态
            if (context.getStatus() == TransactionStatus.ROLLED_BACK) {
                logger.warn("事务已回滚: {}", txId);
                return;
            }
            
            if (context.getStatus() == TransactionStatus.COMMITTED) {
                throw new TransactionException("事务已提交，无法回滚: " + txId);
            }
            
            // 获取对应的协调器
            TransactionCoordinator coordinator = getCoordinator(protocol);
            if (coordinator == null) {
                throw new TransactionException("不支持的事务协议: " + protocol);
            }
            
            // 回滚事务
            boolean result = coordinator.rollback(context);
            
            if (result) {
                // 记录回滚日志
                logManager.logTransactionRollback(context);
                logger.info("事务回滚成功 [{}]", txId);
            } else {
                logger.error("事务回滚失败 [{}]", txId);
                throw new TransactionException("事务回滚失败");
            }
        } catch (TransactionException e) {
            throw e;
        } catch (Exception e) {
            logger.error("回滚事务时发生异常 [{}]", txId, e);
            throw new TransactionException("回滚事务失败: " + e.getMessage(), e);
        } finally {
            // 清理事务上下文
            cleanup(txId);
        }
    }

    @Override
    public void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException {
        if (context == null) {
            throw new TransactionException("事务上下文不能为空");
        }
        
        if (participant == null) {
            throw new TransactionException("事务参与者不能为空");
        }
        
        context.registerParticipant(participant);
        
        logger.debug("参与者已注册 [{}] 到事务 [{}]", 
                participant.getParticipantId(), context.getTransactionId());
    }

    @Override
    public TransactionContext getCurrentTransaction() {
        String txId = currentTransactionId.get();
        if (txId == null) {
            return null;
        }
        return transactionContexts.get(txId);
    }
    
    @Override
    public TransactionContext getTransaction(String transactionId) {
        if (transactionId == null) {
            return null;
        }
        return transactionContexts.get(transactionId);
    }
    
    @Override
    public TransactionContext suspend() {
        String txId = currentTransactionId.get();
        if (txId == null) {
            return null;
        }
        
        TransactionContext context = transactionContexts.get(txId);
        currentTransactionId.remove();
        
        logger.debug("事务已暂停 [{}]", txId);
        
        return context;
    }
    
    @Override
    public void resume(TransactionContext context) {
        if (context == null) {
            throw new TransactionException("事务上下文不能为空");
        }
        
        String txId = context.getTransactionId();
        currentTransactionId.set(txId);
        
        logger.debug("事务已恢复 [{}]", txId);
    }

    @Override
    public TransactionStatus getTransactionStatus(String transactionId) {
        if (transactionId == null) {
            return TransactionStatus.UNKNOWN;
        }
        
        TransactionContext context = transactionContexts.get(transactionId);
        return context != null ? context.getStatus() : TransactionStatus.UNKNOWN;
    }

    @Override
    public void shutdown() {
        if (shutdown) {
            return;
        }
        
        shutdown = true;
        
        // 关闭线程池
        shutdownExecutor(scheduledExecutor, "scheduled");
        shutdownExecutor(asyncExecutor, "async");
        
        // 清理资源
        transactionContexts.clear();
        
        if (logManager != null) {
            try {
                logManager.close();
            } catch (Exception e) {
                logger.warn("关闭事务日志管理器失败", e);
            }
        }
        
        logger.info("分布式事务管理器已关闭");
    }
    
    @Override
    public boolean isShutdown() {
        return shutdown;
    }
    
    @Override
    public TransactionContext beginChildTransaction(String parentTransactionId, TransactionProtocol protocol, long timeout) throws TransactionException {
        if (shutdown) {
            throw new TransactionException("事务管理器已关闭");
        }
        
        if (parentTransactionId == null) {
            throw new TransactionException("父事务ID不能为空");
        }
        
        TransactionContext parentContext = getTransaction(parentTransactionId);
        if (parentContext == null) {
            throw new TransactionException("父事务不存在: " + parentTransactionId);
        }
        
        // 创建子事务上下文
        TransactionContext childContext = TransactionContext.createChild(parentContext);
        childContext.setProtocol(protocol);
        childContext.setTimeout(timeout);
        
        String childTxId = childContext.getTransactionId();
        
        // 获取协调器
        TransactionCoordinator coordinator = getCoordinator(protocol);
        if (coordinator == null) {
            throw new TransactionException("不支持的事务协议: " + protocol);
        }
        
        try {
            // 开始子事务
            coordinator.begin(childContext);
            
            // 存储事务上下文
            transactionContexts.put(childTxId, childContext);
            
            // 记录事务日志
            logManager.logTransactionBegin(childContext);
            
            logger.info("子事务已开始 [{}] 父事务: [{}] 协议: {}", childTxId, parentTransactionId, protocol);
            
            return childContext;
        } catch (Exception e) {
            // 清理资源
            cleanup(childTxId);
            throw new TransactionException("开始子事务失败: " + e.getMessage(), e);
        }
    }
    
    @Override
    public void commit(String transactionId) throws TransactionException {
        if (transactionId == null) {
            throw new TransactionException("事务ID不能为空");
        }
        
        TransactionContext context = getTransaction(transactionId);
        if (context == null) {
            throw new TransactionException("事务不存在: " + transactionId);
        }
        
        commit(context);
    }
    
    @Override
    public void rollback(String transactionId) throws TransactionException {
        if (transactionId == null) {
            throw new TransactionException("事务ID不能为空");
        }
        
        TransactionContext context = getTransaction(transactionId);
        if (context == null) {
            throw new TransactionException("事务不存在: " + transactionId);
        }
        
        rollback(context);
    }

    /**
     * 获取事务协调器
     *
     * @param protocol 事务协议类型
     * @return 对应的事务协调器，如果不支持则返回null
     */
    private TransactionCoordinator getCoordinator(TransactionProtocol protocol) {
        return coordinators.get(protocol);
    }

    /**
     * 清理事务资源
     */
    private void cleanup(String transactionId) {
        transactionContexts.remove(transactionId);
        if (transactionId.equals(currentTransactionId.get())) {
            currentTransactionId.remove();
        }
        logger.debug("事务资源已清理: {}", transactionId);
    }

    /**
     * 启动定时任务
     */
    private void startScheduledTasks() {
        // 超时检查任务
        scheduledExecutor.scheduleWithFixedDelay(
                this::checkTimeoutTransactions,
                timeoutCheckInterval,
                timeoutCheckInterval,
                TimeUnit.MILLISECONDS
        );
        
        // 事务恢复任务
        scheduledExecutor.scheduleWithFixedDelay(
                this::recoverTransactions,
                recoveryInterval,
                recoveryInterval,
                TimeUnit.MILLISECONDS
        );
    }

    /**
     * 检查超时事务
     */
    private void checkTimeoutTransactions() {
        if (shutdown) {
            return;
        }
        
        try {
            List<String> timeoutTransactions = new ArrayList<>();
            
            for (Map.Entry<String, TransactionContext> entry : transactionContexts.entrySet()) {
                TransactionContext context = entry.getValue();
                if (context.isTimeout() && 
                    context.getStatus() != TransactionStatus.COMMITTED && 
                    context.getStatus() != TransactionStatus.ROLLED_BACK) {
                    timeoutTransactions.add(entry.getKey());
                }
            }
            
            for (String txId : timeoutTransactions) {
                TransactionContext context = transactionContexts.get(txId);
                if (context != null) {
                    logger.warn("检测到超时事务，开始回滚: {}", txId);
                    try {
                        TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
                        if (coordinator != null) {
                            coordinator.handleTimeout(context);
                        }
                    } catch (Exception e) {
                        logger.error("处理超时事务失败: {}", txId, e);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("检查超时事务时发生异常", e);
        }
    }

    /**
     * 恢复中断的事务
     */
    private void recoverTransactions() {
        if (shutdown) {
            return;
        }
        
        try {
            List<TransactionContext> incompleteTransactions = logManager.getIncompleteTransactions();
            
            for (TransactionContext context : incompleteTransactions) {
                try {
                    recoverTransaction(context);
                } catch (Exception e) {
                    logger.error("恢复事务失败: {}", context.getTransactionId(), e);
                }
            }
        } catch (Exception e) {
            logger.error("恢复事务时发生异常", e);
        }
    }

    /**
     * 恢复单个事务
     */
    private void recoverTransaction(TransactionContext context) {
        String txId = context.getTransactionId();
        TransactionStatus status = context.getStatus();
        TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
        
        if (coordinator == null) {
            logger.error("无法找到协调器来恢复事务: {}", txId);
            return;
        }
        
        logger.info("恢复事务: {} 状态: {}", txId, status);
        
        switch (status) {
            case PREPARING:
            case PREPARED:
                // 尝试提交
                try {
                    coordinator.commit(context);
                    logManager.logTransactionCommit(context);
                } catch (Exception e) {
                    logger.error("恢复时提交事务失败: {}", txId, e);
                    // 回滚
                    try {
                        coordinator.rollback(context);
                        logManager.logTransactionRollback(context);
                    } catch (Exception rollbackEx) {
                        logger.error("恢复时回滚事务失败: {}", txId, rollbackEx);
                    }
                }
                break;
                
            case INIT:
            case TRYING:
            case ROLLING_BACK:
                // 回滚
                try {
                    coordinator.rollback(context);
                    logManager.logTransactionRollback(context);
                } catch (Exception e) {
                    logger.error("恢复时回滚事务失败: {}", txId, e);
                }
                break;
                
            case COMMITTED:
            case ROLLED_BACK:
                // 已完成的事务，清理日志
                try {
                    logManager.removeTransactionLog(txId);
                } catch (Exception e) {
                    logger.error("清理事务日志失败: {}", txId, e);
                }
                break;
                
            default:
                logger.warn("未知的事务状态: {} - {}", txId, status);
                break;
        }
    }

    /**
     * 关闭线程池
     */
    private void shutdownExecutor(ExecutorService executor, String name) {
        if (executor == null || executor.isShutdown()) {
            return;
        }
        
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                logger.warn("{}线程池未能在5秒内关闭，强制关闭", name);
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }
}