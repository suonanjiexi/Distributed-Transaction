package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.DistributedTransactionException;
import com.dtx.protocol.tcc.TccCoordinator;
import com.dtx.protocol.threepc.ThreePhaseCommitCoordinator;
import com.dtx.protocol.twopc.TwoPhaseCommitCoordinator;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 默认事务管理器实现
 */
@Slf4j
public class DefaultTransactionManager implements TransactionManager {

    private final Map<String, TransactionContext> activeTransactions = new ConcurrentHashMap<>();
    private final Map<String, List<TransactionParticipant>> transactionParticipants = new ConcurrentHashMap<>();
    private final Map<TransactionProtocol, TransactionCoordinator> coordinators = new ConcurrentHashMap<>();
    private final ThreadLocal<String> currentTransactionId = new ThreadLocal<>();
    private final ScheduledExecutorService scheduledExecutor;
    
    // 超时检查间隔，默认10秒
    private final long timeoutCheckInterval;
    // 事务恢复间隔，默认30秒
    private final long recoveryInterval;
    
    public DefaultTransactionManager() {
        this(10000, 30000);
    }
    
    public DefaultTransactionManager(long timeoutCheckInterval, long recoveryInterval) {
        this.timeoutCheckInterval = timeoutCheckInterval;
        this.recoveryInterval = recoveryInterval;
        
        // 初始化各协议的协调器
        coordinators.put(TransactionProtocol.TWO_PHASE_COMMIT, new TwoPhaseCommitCoordinator());
        coordinators.put(TransactionProtocol.THREE_PHASE_COMMIT, new ThreePhaseCommitCoordinator());
        coordinators.put(TransactionProtocol.TCC, new TccCoordinator());
        
        // 初始化定时任务
        scheduledExecutor = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "dtx-scheduler");
            t.setDaemon(true);
            return t;
        });
        
        // 启动超时检查任务
        scheduledExecutor.scheduleAtFixedRate(
                this::checkTimeoutTransactions, 
                timeoutCheckInterval, 
                timeoutCheckInterval, 
                TimeUnit.MILLISECONDS);
        
        // 启动事务恢复任务
        scheduledExecutor.scheduleAtFixedRate(
                this::recoverInterruptedTransactions, 
                recoveryInterval, 
                recoveryInterval, 
                TimeUnit.MILLISECONDS);
    }

    @Override
    public TransactionContext begin(TransactionProtocol protocol, long timeout) {
        String transactionId = generateTransactionId();
        TransactionContext context = new TransactionContext(transactionId, protocol, timeout);
        activeTransactions.put(transactionId, context);
        transactionParticipants.put(transactionId, new ArrayList<>());
        currentTransactionId.set(transactionId);
        
        log.info("Transaction started: {}, protocol: {}, timeout: {}", 
                transactionId, protocol, timeout);
        return context;
    }

    @Override
    public TransactionContext beginChildTransaction(String parentTransactionId, TransactionProtocol protocol, long timeout) {
        if (!activeTransactions.containsKey(parentTransactionId)) {
            throw new DistributedTransactionException(
                    "Parent transaction not found", 
                    parentTransactionId, 
                    "PARENT_NOT_FOUND");
        }
        
        TransactionContext parentContext = activeTransactions.get(parentTransactionId);
        TransactionContext childContext = parentContext.createChildTransaction(protocol, timeout);
        
        activeTransactions.put(childContext.getTransactionId(), childContext);
        transactionParticipants.put(childContext.getTransactionId(), new ArrayList<>());
        currentTransactionId.set(childContext.getTransactionId());
        
        log.info("Child transaction started: {}, parent: {}, protocol: {}, timeout: {}", 
                childContext.getTransactionId(), parentTransactionId, protocol, timeout);
        return childContext;
    }

    @Override
    public void commit(String transactionId) {
        TransactionContext context = getTransactionContext(transactionId);
        List<TransactionParticipant> participants = getParticipants(transactionId);
        
        if (context.getStatus() == TransactionStatus.COMMITTED) {
            log.info("Transaction already committed: {}", transactionId);
            return;
        }
        
        if (context.getStatus() == TransactionStatus.ROLLED_BACK) {
            throw new DistributedTransactionException(
                    "Cannot commit a rolled back transaction", 
                    transactionId, 
                    "INVALID_STATE");
        }
        
        TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
        
        try {
            // 准备阶段
            boolean prepared = coordinator.prepare(context, participants);
            if (!prepared) {
                log.warn("Prepare phase failed for transaction: {}, rolling back", transactionId);
                coordinator.rollback(context, participants);
                throw new DistributedTransactionException(
                        "Transaction prepare phase failed", 
                        transactionId, 
                        "PREPARE_FAILED");
            }
            
            // 如果是3PC，执行预提交
            if (context.getProtocol() == TransactionProtocol.THREE_PHASE_COMMIT) {
                boolean preCommitted = coordinator.preCommit(context, participants);
                if (!preCommitted) {
                    log.warn("Pre-commit phase failed for transaction: {}, rolling back", transactionId);
                    coordinator.rollback(context, participants);
                    throw new DistributedTransactionException(
                            "Transaction pre-commit phase failed", 
                            transactionId, 
                            "PRECOMMIT_FAILED");
                }
            }
            
            // 提交阶段
            boolean committed = coordinator.commit(context, participants);
            if (!committed) {
                log.error("Commit phase failed for transaction: {}, this may require manual intervention", transactionId);
                throw new DistributedTransactionException(
                        "Transaction commit phase failed", 
                        transactionId, 
                        "COMMIT_FAILED");
            }
            
            log.info("Transaction committed successfully: {}", transactionId);
        } finally {
            // 清理事务资源
            if (context.getParentTransactionId() == null) {
                cleanupTransaction(transactionId);
            }
        }
    }

    @Override
    public void rollback(String transactionId) {
        TransactionContext context = getTransactionContext(transactionId);
        List<TransactionParticipant> participants = getParticipants(transactionId);
        
        if (context.getStatus() == TransactionStatus.ROLLED_BACK) {
            log.info("Transaction already rolled back: {}", transactionId);
            return;
        }
        
        if (context.getStatus() == TransactionStatus.COMMITTED) {
            throw new DistributedTransactionException(
                    "Cannot rollback a committed transaction", 
                    transactionId, 
                    "INVALID_STATE");
        }
        
        TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
        
        try {
            boolean rolledBack = coordinator.rollback(context, participants);
            if (!rolledBack) {
                log.error("Rollback failed for transaction: {}, this may require manual intervention", transactionId);
                throw new DistributedTransactionException(
                        "Transaction rollback failed", 
                        transactionId, 
                        "ROLLBACK_FAILED");
            }
            
            log.info("Transaction rolled back successfully: {}", transactionId);
        } finally {
            // 清理事务资源
            if (context.getParentTransactionId() == null) {
                cleanupTransaction(transactionId);
            }
        }
    }

    @Override
    public void registerParticipant(String transactionId, TransactionParticipant participant) {
        List<TransactionParticipant> participants = transactionParticipants.get(transactionId);
        if (participants == null) {
            throw new DistributedTransactionException(
                    "Transaction not found", 
                    transactionId, 
                    "TRANSACTION_NOT_FOUND");
        }
        
        // 检查是否已经注册
        for (TransactionParticipant existingParticipant : participants) {
            if (existingParticipant.getParticipantId().equals(participant.getParticipantId())) {
                log.warn("Participant already registered: {} for transaction: {}", 
                        participant.getParticipantId(), transactionId);
                return;
            }
        }
        
        participants.add(participant);
        log.info("Participant registered: {} for transaction: {}", 
                participant.getParticipantId(), transactionId);
    }

    @Override
    public TransactionStatus getTransactionStatus(String transactionId) {
        TransactionContext context = activeTransactions.get(transactionId);
        if (context == null) {
            return TransactionStatus.UNKNOWN;
        }
        return context.getStatus();
    }

    @Override
    public TransactionContext getTransactionContext(String transactionId) {
        TransactionContext context = activeTransactions.get(transactionId);
        if (context == null) {
            throw new DistributedTransactionException(
                    "Transaction not found", 
                    transactionId, 
                    "TRANSACTION_NOT_FOUND");
        }
        return context;
    }

    @Override
    public List<TransactionParticipant> getParticipants(String transactionId) {
        List<TransactionParticipant> participants = transactionParticipants.get(transactionId);
        if (participants == null) {
            throw new DistributedTransactionException(
                    "Transaction not found", 
                    transactionId, 
                    "TRANSACTION_NOT_FOUND");
        }
        return participants;
    }

    @Override
    public String getCurrentTransactionId() {
        return currentTransactionId.get();
    }

    @Override
    public void cleanupTimeoutTransactions() {
        checkTimeoutTransactions();
    }

    @Override
    public void recoverInterruptedTransactions() {
        // 实际实现中，这里应该从持久化存储中加载中断的事务
        // 本实现仅处理内存中的事务
        log.info("Recovering interrupted transactions...");
        
        for (Map.Entry<String, TransactionContext> entry : activeTransactions.entrySet()) {
            String transactionId = entry.getKey();
            TransactionContext context = entry.getValue();
            List<TransactionParticipant> participants = transactionParticipants.get(transactionId);
            
            if (participants == null || participants.isEmpty()) {
                continue;
            }
            
            TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
            
            // 检查事务状态
            boolean statusOk = coordinator.checkTransactionStatus(transactionId, participants);
            if (!statusOk) {
                log.warn("Transaction status check failed during recovery: {}", transactionId);
                continue;
            }
            
            // 根据当前状态恢复事务
            switch (context.getStatus()) {
                case PREPARED:
                case CONFIRMING:
                    log.info("Recovering prepared transaction: {}", transactionId);
                    try {
                        coordinator.commit(context, participants);
                    } catch (Exception e) {
                        log.error("Failed to recover transaction: {}", transactionId, e);
                    }
                    break;
                    
                case INIT:
                case TRYING:
                case CANCELLING:
                    log.info("Rolling back incomplete transaction: {}", transactionId);
                    try {
                        coordinator.rollback(context, participants);
                    } catch (Exception e) {
                        log.error("Failed to rollback transaction: {}", transactionId, e);
                    }
                    break;
                    
                case COMMITTED:
                case ROLLED_BACK:
                    log.info("Cleaning up completed transaction: {}", transactionId);
                    cleanupTransaction(transactionId);
                    break;
                    
                default:
                    log.warn("Unknown transaction status during recovery: {} - {}", 
                            transactionId, context.getStatus());
                    break;
            }
        }
    }
    
    /**
     * 检查超时事务
     */
    private void checkTimeoutTransactions() {
        log.debug("Checking for timeout transactions...");
        long now = System.currentTimeMillis();
        
        for (Map.Entry<String, TransactionContext> entry : activeTransactions.entrySet()) {
            String transactionId = entry.getKey();
            TransactionContext context = entry.getValue();
            
            // 检查是否超时
            if (context.isTimeout(now)) {
                log.warn("Transaction timed out: {}, started at: {}, timeout: {}", 
                        transactionId, context.getStartTime(), context.getTimeout());
                
                List<TransactionParticipant> participants = transactionParticipants.get(transactionId);
                if (participants != null && !participants.isEmpty()) {
                    TransactionCoordinator coordinator = getCoordinator(context.getProtocol());
                    context.setStatus(TransactionStatus.TIMEOUT);
                    
                    try {
                        coordinator.handleTimeout(context, participants);
                    } catch (Exception e) {
                        log.error("Error handling timeout for transaction: {}", transactionId, e);
                    }
                }
            }
        }
    }
    
    /**
     * 清理事务资源
     */
    private void cleanupTransaction(String transactionId) {
        activeTransactions.remove(transactionId);
        transactionParticipants.remove(transactionId);
        if (transactionId.equals(currentTransactionId.get())) {
            currentTransactionId.remove();
        }
        log.debug("Transaction resources cleaned up: {}", transactionId);
    }
    
    /**
     * 获取对应协议的协调器
     */
    private TransactionCoordinator getCoordinator(TransactionProtocol protocol) {
        TransactionCoordinator coordinator = coordinators.get(protocol);
        if (coordinator == null) {
            throw new DistributedTransactionException(
                    "Coordinator not found for protocol: " + protocol, 
                    null, 
                    "COORDINATOR_NOT_FOUND");
        }
        return coordinator;
    }
    
    /**
     * 生成事务ID
     */
    private String generateTransactionId() {
        return "DTX-" + UUID.randomUUID().toString();
    }
    
    /**
     * 关闭事务管理器
     */
    public void shutdown() {
        scheduledExecutor.shutdown();
        try {
            if (!scheduledExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduledExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            scheduledExecutor.shutdownNow();
        }
        log.info("Transaction manager shutdown complete");
    }
}