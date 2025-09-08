package com.dtx.protocol.tcc;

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
 * TCC模式协调器实现
 */
public class TccCoordinator implements TransactionCoordinator {

    private static final Logger log = LoggerFactory.getLogger(TccCoordinator.class);

    private final ExecutorService executorService;

    public TccCoordinator() {
        this.executorService = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "tcc-coordinator-thread");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public TransactionProtocol getProtocol() {
        return TransactionProtocol.TCC;
    }

    @Override
    public void begin(TransactionContext context) throws TransactionException {
        context.setStatus(TransactionStatus.INIT);
        log.info("TCC transaction started: {}", context.getTransactionId());
    }

    @Override
    public boolean commit(TransactionContext context) throws TransactionException {
        List<TransactionParticipant> participants = context.getParticipantList();
        return commit(context, participants);
    }

    @Override
    public boolean rollback(TransactionContext context) throws TransactionException {
        List<TransactionParticipant> participants = context.getParticipantList();
        return rollback(context, participants);
    }

    @Override
    public void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException {
        context.addParticipant(participant.getParticipantId(), participant);
        log.debug("Registered participant: {} for transaction: {}", participant.getParticipantId(), context.getTransactionId());
    }

    @Override
    public void handleTimeout(TransactionContext context) throws TransactionException {
        List<TransactionParticipant> participants = context.getParticipantList();
        handleTimeout(context, participants);
    }

    public boolean prepare(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        log.info("Executing Try phase for transaction: {}, participants count: {}", 
                context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.TRYING);

        // 并行执行Try阶段
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allTried = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            if (!(participant instanceof TccParticipant)) {
                log.error("Participant {} is not a TccParticipant for transaction: {}", 
                        participant.getParticipantId(), context.getTransactionId());
                allTried.set(false);
                latch.countDown();
                continue;
            }

            TccParticipant tccParticipant = (TccParticipant) participant;
            executorService.submit(() -> {
                try {
                    boolean tried = tccParticipant.tryPhase(context);
                    if (!tried) {
                        log.warn("Participant {} failed in Try phase for transaction: {}", 
                                tccParticipant.getParticipantId(), context.getTransactionId());
                        allTried.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during Try phase for participant: {} in transaction: {}", 
                            tccParticipant.getParticipantId(), context.getTransactionId(), e);
                    allTried.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成Try阶段，或者超时
            boolean completed = latch.await(context.getTimeout(), TimeUnit.MILLISECONDS);
            if (!completed) {
                log.warn("Try phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Try phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allTried.get()) {
            context.setStatus(TransactionStatus.PREPARED);
            log.info("All participants completed Try phase successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            context.setStatus(TransactionStatus.CANCELLING);
            log.warn("Some participants failed in Try phase for transaction: {}, will execute Cancel phase", 
                    context.getTransactionId());
            return false;
        }
    }

    public boolean commit(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        if (context.getStatus() != TransactionStatus.PREPARED) {
            log.error("Cannot execute Confirm phase for transaction: {} because it is not in PREPARED state. Current state: {}", 
                    context.getTransactionId(), context.getStatus());
            throw new DistributedTransactionException(
                    "Transaction is not in PREPARED state", 
                    context.getTransactionId(), 
                    "INVALID_STATE");
        }

        log.info("Executing Confirm phase for transaction: {}, participants count: {}", 
                context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.CONFIRMING);

        // 并行执行Confirm阶段
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allConfirmed = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            if (!(participant instanceof TccParticipant)) {
                log.error("Participant {} is not a TccParticipant for transaction: {}", 
                        participant.getParticipantId(), context.getTransactionId());
                allConfirmed.set(false);
                latch.countDown();
                continue;
            }

            TccParticipant tccParticipant = (TccParticipant) participant;
            executorService.submit(() -> {
                try {
                    boolean confirmed = tccParticipant.confirmPhase(context);
                    if (!confirmed) {
                        log.error("Participant {} failed in Confirm phase for transaction: {}", 
                                tccParticipant.getParticipantId(), context.getTransactionId());
                        allConfirmed.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during Confirm phase for participant: {} in transaction: {}", 
                            tccParticipant.getParticipantId(), context.getTransactionId(), e);
                    allConfirmed.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成Confirm阶段，或者超时
            boolean completed = latch.await(context.getTimeout(), TimeUnit.MILLISECONDS);
            if (!completed) {
                log.warn("Confirm phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                // 在TCC中，Confirm超时需要重试确认，这里先标记为已提交，后续通过恢复机制处理
                context.setStatus(TransactionStatus.COMMITTED);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Confirm phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allConfirmed.get()) {
            context.setStatus(TransactionStatus.COMMITTED);
            log.info("All participants completed Confirm phase successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            // 在TCC中，如果有参与者确认失败，需要重试确认，这里先标记为已提交，后续通过恢复机制处理
            log.error("Some participants failed in Confirm phase for transaction: {}, retry mechanism needed", 
                    context.getTransactionId());
            context.setStatus(TransactionStatus.COMMITTED);
            return false;
        }
    }

    public boolean rollback(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            log.warn("No participants found for transaction: {}", context.getTransactionId());
            return true;
        }

        log.info("Executing Cancel phase for transaction: {}, participants count: {}", 
                context.getTransactionId(), participants.size());
        context.setStatus(TransactionStatus.CANCELLING);

        // 并行执行Cancel阶段
        final CountDownLatch latch = new CountDownLatch(participants.size());
        final AtomicBoolean allCancelled = new AtomicBoolean(true);

        for (TransactionParticipant participant : participants) {
            if (!(participant instanceof TccParticipant)) {
                log.error("Participant {} is not a TccParticipant for transaction: {}", 
                        participant.getParticipantId(), context.getTransactionId());
                allCancelled.set(false);
                latch.countDown();
                continue;
            }

            TccParticipant tccParticipant = (TccParticipant) participant;
            executorService.submit(() -> {
                try {
                    boolean cancelled = tccParticipant.cancelPhase(context);
                    if (!cancelled) {
                        log.error("Participant {} failed in Cancel phase for transaction: {}", 
                                tccParticipant.getParticipantId(), context.getTransactionId());
                        allCancelled.set(false);
                    }
                } catch (Exception e) {
                    log.error("Error during Cancel phase for participant: {} in transaction: {}", 
                            tccParticipant.getParticipantId(), context.getTransactionId(), e);
                    allCancelled.set(false);
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            // 等待所有参与者完成Cancel阶段，或者超时
            boolean completed = latch.await(context.getTimeout(), TimeUnit.MILLISECONDS);
            if (!completed) {
                log.warn("Cancel phase timed out for transaction: {}", context.getTransactionId());
                context.setStatus(TransactionStatus.TIMEOUT);
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Cancel phase interrupted for transaction: {}", context.getTransactionId(), e);
            return false;
        }

        if (allCancelled.get()) {
            context.setStatus(TransactionStatus.ROLLED_BACK);
            log.info("All participants completed Cancel phase successfully for transaction: {}", context.getTransactionId());
            return true;
        } else {
            // 如果有参与者取消失败，需要重试取消，这里先标记为已回滚，后续通过恢复机制处理
            log.error("Some participants failed in Cancel phase for transaction: {}, retry mechanism needed", 
                    context.getTransactionId());
            context.setStatus(TransactionStatus.ROLLED_BACK);
            return false;
        }
    }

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

    public void handleTimeout(TransactionContext context, List<TransactionParticipant> participants) {
        if (participants == null || participants.isEmpty()) {
            return;
        }

        log.warn("Handling timeout for transaction: {}, current status: {}", 
                context.getTransactionId(), context.getStatus());

        // 根据当前状态决定超时处理策略
        switch (context.getStatus()) {
            case INIT:
            case TRYING:
                // 如果在Try阶段超时，执行Cancel
                rollback(context, participants);
                break;
            case PREPARED:
            case CONFIRMING:
                // 如果在Confirm阶段超时，继续尝试Confirm
                // 在TCC中，一旦Try成功，必须尽力完成Confirm
                commit(context, participants);
                break;
            case CANCELLING:
                // 如果在Cancel阶段超时，继续尝试Cancel
                rollback(context, participants);
                break;
            default:
                log.info("No timeout handling needed for transaction: {} in status: {}", 
                        context.getTransactionId(), context.getStatus());
                break;
        }
    }
}