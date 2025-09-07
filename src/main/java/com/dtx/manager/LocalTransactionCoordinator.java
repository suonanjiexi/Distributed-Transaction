package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 本地事务协调器
 * 用于处理本地事务，不涉及分布式协调
 */
public class LocalTransactionCoordinator implements TransactionCoordinator {

    private static final Logger logger = LoggerFactory.getLogger(LocalTransactionCoordinator.class);

    private final TransactionContext context;
    private final List<TransactionParticipant> participants = new ArrayList<>();

    /**
     * 构造函数
     *
     * @param context 事务上下文
     */
    public LocalTransactionCoordinator(TransactionContext context) {
        this.context = context;
    }

    @Override
    public TransactionContext getTransactionContext() {
        return context;
    }

    @Override
    public boolean registerParticipant(TransactionParticipant participant) {
        if (participant == null) {
            return false;
        }
        participants.add(participant);
        logger.debug("Registered participant: {} for local transaction: {}", 
                participant.getParticipantId(), context.getTransactionId());
        return true;
    }

    @Override
    public boolean commit() {
        if (participants.isEmpty()) {
            logger.warn("No participants registered for transaction: {}", context.getTransactionId());
            context.setStatus(TransactionStatus.COMMITTED);
            return true;
        }

        boolean success = true;
        context.setStatus(TransactionStatus.COMMITTING);

        // 直接提交所有参与者
        for (TransactionParticipant participant : participants) {
            try {
                boolean result = participant.commit(context);
                if (!result) {
                    logger.error("Participant: {} failed to commit in local transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId());
                    success = false;
                    break;
                }
            } catch (Exception e) {
                logger.error("Error committing participant: {} in local transaction: {}", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                success = false;
                break;
            }
        }

        // 如果有任何参与者提交失败，尝试回滚所有参与者
        if (!success) {
            logger.warn("Local transaction: {} commit failed, attempting rollback", context.getTransactionId());
            rollback();
            return false;
        }

        context.setStatus(TransactionStatus.COMMITTED);
        logger.debug("Local transaction: {} committed successfully", context.getTransactionId());
        return true;
    }

    @Override
    public boolean rollback() {
        if (participants.isEmpty()) {
            logger.warn("No participants registered for transaction: {}", context.getTransactionId());
            context.setStatus(TransactionStatus.ROLLED_BACK);
            return true;
        }

        context.setStatus(TransactionStatus.ROLLING_BACK);
        boolean success = true;

        // 回滚所有参与者
        for (TransactionParticipant participant : participants) {
            try {
                boolean result = participant.rollback(context);
                if (!result) {
                    logger.error("Participant: {} failed to rollback in local transaction: {}", 
                            participant.getParticipantId(), context.getTransactionId());
                    success = false;
                }
            } catch (Exception e) {
                logger.error("Error rolling back participant: {} in local transaction: {}", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                success = false;
            }
        }

        context.setStatus(TransactionStatus.ROLLED_BACK);
        logger.debug("Local transaction: {} rolled back with status: {}", 
                context.getTransactionId(), success ? "success" : "partial failure");
        return success;
    }
}