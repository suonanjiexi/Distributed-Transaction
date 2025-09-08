package com.dtx.coordinator;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionCoordinator;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;

/**
 * 两阶段提交协议协调器实现
 * 实现两阶段提交（2PC）协议的事务协调逻辑
 */
public class TwoPcCoordinator implements TransactionCoordinator {
    
    private static final Logger logger = LoggerFactory.getLogger(TwoPcCoordinator.class);
    
    @Override
    public TransactionProtocol getProtocol() {
        return TransactionProtocol.TWO_PHASE_COMMIT;
    }
    
    @Override
    public void begin(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        context.setStatus(TransactionStatus.INIT);
        logger.info("Transaction [{}] started with 2PC protocol", context.getTransactionId());
    }
    
    @Override
    public boolean commit(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        // 阶段1：准备阶段
        boolean prepareResult = prepare(context);
        if (!prepareResult) {
            logger.warn("Transaction [{}] prepare phase failed, rolling back", context.getTransactionId());
            rollback(context);
            return false;
        }
        
        // 阶段2：提交阶段
        return doCommit(context);
    }
    
    @Override
    public boolean rollback(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        logger.info("Rolling back transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.ROLLING_BACK);
        
        boolean result = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                boolean rollbackResult = participant.rollback(context);
                if (!rollbackResult) {
                    logger.error("Failed to rollback participant [{}] in transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    result = false;
                }
            } catch (Exception e) {
                logger.error("Error occurred while rolling back participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                result = false;
            }
        }
        
        context.setStatus(result ? TransactionStatus.ROLLED_BACK : TransactionStatus.ROLLBACK_FAILED);
        return result;
    }
    
    @Override
    public void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        if (participant == null) {
            throw new TransactionException("Participant cannot be null");
        }
        
        context.registerParticipant(participant);
        logger.debug("Participant [{}] registered in transaction [{}]", 
                participant.getParticipantId(), context.getTransactionId());
    }
    
    @Override
    public void handleTimeout(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        logger.warn("Transaction [{}] timed out after {} ms", 
                context.getTransactionId(), context.getTimeout());
        
        // 超时自动回滚事务
        rollback(context);
    }
    
    /**
     * 准备阶段
     * 询问所有参与者是否可以提交事务
     *
     * @param context 事务上下文
     * @return 是否所有参与者都准备好
     */
    private boolean prepare(TransactionContext context) {
        logger.info("Preparing transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.PREPARING);
        
        boolean allPrepared = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                boolean prepared = participant.prepare(context);
                if (!prepared) {
                    logger.warn("Participant [{}] failed to prepare in transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    allPrepared = false;
                    break;
                }
            } catch (Exception e) {
                logger.error("Error occurred while preparing participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                allPrepared = false;
                break;
            }
        }
        
        context.setStatus(allPrepared ? TransactionStatus.PREPARED : TransactionStatus.PREPARE_FAILED);
        return allPrepared;
    }
    
    /**
     * 提交阶段
     * 通知所有参与者提交事务
     *
     * @param context 事务上下文
     * @return 是否所有参与者都提交成功
     */
    private boolean doCommit(TransactionContext context) {
        logger.info("Committing transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.COMMITTING);
        
        boolean allCommitted = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                boolean committed = participant.commit(context);
                if (!committed) {
                    logger.error("Participant [{}] failed to commit in transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    allCommitted = false;
                }
            } catch (Exception e) {
                logger.error("Error occurred while committing participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                allCommitted = false;
            }
        }
        
        context.setStatus(allCommitted ? TransactionStatus.COMMITTED : TransactionStatus.COMMIT_FAILED);
        return allCommitted;
    }
}