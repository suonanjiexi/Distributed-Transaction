package com.dtx.protocol.threepc;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionStatus;
import com.dtx.core.TransactionProtocol;
import com.dtx.exception.DistributedTransactionException;
import com.dtx.exception.TransactionException;
import com.dtx.core.TransactionCoordinator;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 三阶段提交协议协调器实现
 */
public class ThreePhaseCommitCoordinator implements TransactionCoordinator {

    private static final Logger log = LoggerFactory.getLogger(ThreePhaseCommitCoordinator.class);

    private final ExecutorService executorService;

    public ThreePhaseCommitCoordinator() {
        this.executorService = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "3pc-coordinator-thread");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public TransactionProtocol getProtocol() {
        return TransactionProtocol.THREE_PHASE_COMMIT;
    }

    @Override
    public void begin(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        context.setStatus(TransactionStatus.INIT);
        log.info("3PC transaction started: {}", context.getTransactionId());
    }

    @Override
    public boolean commit(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        List<TransactionParticipant> participants = context.getParticipantList();
        
        // 阶段1：CanCommit阶段
        boolean canCommitResult = prepare(context, participants);
        if (!canCommitResult) {
            log.warn("3PC CanCommit phase failed for transaction: {}, rolling back", context.getTransactionId());
            return rollback(context, participants);
        }
        
        // 阶段2：PreCommit阶段
        boolean preCommitResult = preCommit(context, participants);
        if (!preCommitResult) {
            log.warn("3PC PreCommit phase failed for transaction: {}, rolling back", context.getTransactionId());
            return rollback(context, participants);
        }
        
        // 阶段3：DoCommit阶段
        return doCommit(context, participants);
    }

    @Override
    public boolean rollback(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        List<TransactionParticipant> participants = context.getParticipantList();
        return rollback(context, participants);
    }

    @Override
    public void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        if (participant == null) {
            throw new TransactionException("Participant cannot be null");
        }
        context.addParticipant(participant.getParticipantId(), participant);
        log.debug("Registered participant: {} for transaction: {}", participant.getParticipantId(), context.getTransactionId());
    }

    @Override
    public void handleTimeout(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        List<TransactionParticipant> participants = context.getParticipantList();
        handleTimeoutInternal(context, participants);
    }

    /**
     * CanCommit阶段 - 询问所有参与者是否可以提交
     */
    public boolean prepare(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        log.info("Preparing transaction: {}, participants count: {}", context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.PREPARING);

        // 并行执行prepare阶段（CanCommit阶段）
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allPrepared = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            executorService.submit(() -> {
                try {
                    boolean prepared = participant.prepare(context);
                    if (!prepared) {
                        log.warn("Participant {} failed to prepare for transaction: {}", 
                                participant.getParticipantId(), context.getTransactionId());
                        allPrepared.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during prepare phase for participant: {} in transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId(), e);
                    allPrepared.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成prepare阶段，或者超时
            boolean completed = latch.await(context.getTimeout() / 3, TimeUnit.MILLISECONDS); // 分配1/3的时间给prepare阶段
            if (!completed) {
                log.warn("Prepare phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Prepare phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allPrepared.get()) {
            context.setStatus(TransactionStatus.PREPARED);
            log.info("All participants prepared successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            context.setStatus(TransactionStatus.ROLLING_BACK);
            log.warn("Some participants failed to prepare for transaction: {}, will rollback", context.getTransactionId());
            return false;
        }
    }

    /**
     * PreCommit阶段 - 通知所有参与者准备提交
     */
    public boolean preCommit(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        if (context.getStatus() != TransactionStatus.PREPARED) {
            log.error("Cannot pre-commit transaction: {} because it is not in PREPARED state. Current state: {}", 
                    context.getTransactionId(), context.getStatus());
            throw new DistributedTransactionException(
                    "Transaction is not in PREPARED state", 
                    context.getTransactionId(), 
                    "INVALID_STATE");
        }

        log.info("Pre-committing transaction: {}, participants count: {}", context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.PRE_COMMIT);

        // 并行执行preCommit阶段
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allPreCommitted = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            executorService.submit(() -> {
                try {
                    boolean preCommitted = participant.preCommit(context);
                    if (!preCommitted) {
                        log.warn("Participant {} failed to pre-commit for transaction: {}", 
                                participant.getParticipantId(), context.getTransactionId());
                        allPreCommitted.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during pre-commit phase for participant: {} in transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId(), e);
                    allPreCommitted.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成preCommit阶段，或者超时
            boolean completed = latch.await(context.getTimeout() / 3, TimeUnit.MILLISECONDS); // 分配1/3的时间给preCommit阶段
            if (!completed) {
                log.warn("Pre-commit phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                // 在3PC中，如果PreCommit阶段超时，默认提交
                return true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Pre-commit phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allPreCommitted.get()) {
            log.info("All participants pre-committed successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            log.warn("Some participants failed to pre-commit for transaction: {}", context.getTransactionId());
            // 在3PC中，如果PreCommit阶段有参与者失败，仍然可以继续提交
            // 因为参与者已经做好了提交的准备，即使协调者失败，参与者也会默认提交
            return true;
        }
    }

    /**
     * DoCommit阶段 - 通知所有参与者正式提交
     */
    public boolean doCommit(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        if (context.getStatus() != TransactionStatus.PRE_COMMIT && context.getStatus() != TransactionStatus.PREPARED) {
            log.error("Cannot commit transaction: {} because it is not in PRE_COMMIT or PREPARED state. Current state: {}", 
                    context.getTransactionId(), context.getStatus());
            throw new DistributedTransactionException(
                    "Transaction is not in PRE_COMMIT or PREPARED state", 
                    context.getTransactionId(), 
                    "INVALID_STATE");
        }

        log.info("Committing transaction: {}, participants count: {}", context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.COMMITTING);

        // 并行执行commit阶段（DoCommit阶段）
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allCommitted = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            executorService.submit(() -> {
                try {
                    boolean committed = participant.commit(context);
                    if (!committed) {
                        log.error("Participant {} failed to commit for transaction: {}", 
                                participant.getParticipantId(), context.getTransactionId());
                        allCommitted.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during commit phase for participant: {} in transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId(), e);
                    allCommitted.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成commit阶段，或者超时
            boolean completed = latch.await(context.getTimeout() / 3, TimeUnit.MILLISECONDS); // 分配1/3的时间给commit阶段
            if (!completed) {
                log.warn("Commit phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                // 在3PC中，如果DoCommit阶段超时，事务仍然视为已提交
                context.setStatus(TransactionStatus.COMMITTED);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Commit phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allCommitted.get()) {
            context.setStatus(TransactionStatus.COMMITTED);
            log.info("All participants committed successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            // 在3PC中，如果有参与者提交失败，整个事务仍然视为已提交，需要后续恢复机制处理
            log.error("Some participants failed to commit for transaction: {}, manual recovery needed", 
                    context.getTransactionId());
            context.setStatus(TransactionStatus.COMMITTED);
            return false;
        }
    }

    /**
     * 回滚阶段 - 通知所有参与者回滚事务
     */
    public boolean rollback(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        log.info("Rolling back transaction: {}, participants count: {}", context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.ROLLING_BACK);

        // 并行执行rollback阶段
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allRolledBack = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            executorService.submit(() -> {
                try {
                    boolean rolledBack = participant.rollback(context);
                    if (!rolledBack) {
                        log.error("Participant {} failed to rollback for transaction: {}", 
                                participant.getParticipantId(), context.getTransactionId());
                        allRolledBack.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during rollback phase for participant: {} in transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId(), e);
                    allRolledBack.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成rollback阶段，或者超时
            boolean completed = latch.await(context.getTimeout(), TimeUnit.MILLISECONDS);
            if (!completed) {
                log.warn("Rollback phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Rollback phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allRolledBack.get()) {
            context.setStatus(TransactionStatus.ROLLED_BACK);
            log.info("All participants rolled back successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            // 如果有参与者回滚失败，仍然标记为已回滚，但需要后续恢复机制处理
            log.error("Some participants failed to rollback for transaction: {}, manual recovery needed", 
                    context.getTransactionId());
            context.setStatus(TransactionStatus.ROLLED_BACK);
            return false;
        }
    }

    /**
     * 检查事务状态
     */
    public boolean checkTransactionStatus(String transactionId, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            return true;
        }

        for (TransactionParticipant participant : participants) {
            try {
                TransactionStatus status = participant.getStatus(transactionId);
                if (status == TransactionStatus.UNKNOWN || 
                    status == TransactionStatus.TIMEOUT) {
                    return false;
                }
            } catch (Exception e) {
                log.error("Error checking status for participant: {} in transaction: {}", 
                        participant.getParticipantId(), transactionId, e);
                return false;
            }
        }

        return true;
    }

    /**
     * 内部超时处理方法
     */
    private void handleTimeoutInternal(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            return;
        }

        log.warn("Handling timeout for transaction: {}, current status: {}", 
                context.getTransactionId(), context.getStatus());

        // 根据当前状态决定超时处理策略
        switch (context.getStatus()) {
            case INIT:
            case PREPARING:
                // 如果在CanCommit阶段超时，执行回滚
                rollback(context, participants);
                break;
            case PREPARED:
                // 如果在PreCommit之前超时，执行回滚
                rollback(context, participants);
                break;
            case PRE_COMMIT:
            case COMMITTING:
                // 如果在PreCommit或DoCommit阶段超时，尝试完成提交
                // 在3PC中，一旦进入PreCommit阶段，默认提交
                doCommit(context, participants);
                break;
            case ROLLING_BACK:
                // 如果在回滚阶段超时，继续尝试回滚
                rollback(context, participants);
                break;
            default:
                log.info("No timeout handling needed for transaction: {} in status: {}", 
                        context.getTransactionId(), context.getStatus());
                break;
        }
    }
}