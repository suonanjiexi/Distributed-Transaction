package com.dtx.coordinator;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionCoordinator;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 三阶段提交协议协调器实现
 * 实现三阶段提交（3PC）协议的事务协调逻辑
 */
public class ThreePcCoordinator implements TransactionCoordinator {
    
    private static final Logger logger = LoggerFactory.getLogger(ThreePcCoordinator.class);
    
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
        logger.info("Transaction [{}] started with 3PC protocol", context.getTransactionId());
    }
    
    @Override
    public boolean commit(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        // 阶段1：CanCommit阶段
        boolean canCommitResult = canCommit(context);
        if (!canCommitResult) {
            logger.warn("Transaction [{}] CanCommit phase failed, rolling back", context.getTransactionId());
            rollback(context);
            return false;
        }
        
        // 阶段2：PreCommit阶段
        boolean preCommitResult = preCommit(context);
        if (!preCommitResult) {
            logger.warn("Transaction [{}] PreCommit phase failed, rolling back", context.getTransactionId());
            rollback(context);
            return false;
        }
        
        // 阶段3：DoCommit阶段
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
        
        TransactionStatus status = context.getStatus();
        
        // 3PC的超时处理策略：
        // 1. 如果在CanCommit阶段超时，则回滚事务
        // 2. 如果在PreCommit阶段或DoCommit阶段超时，则提交事务（假设大多数参与者已经准备好）
        if (status == TransactionStatus.INIT || status == TransactionStatus.PREPARING) {
            logger.info("Transaction [{}] timed out in early phase, rolling back", context.getTransactionId());
            rollback(context);
        } else {
            logger.info("Transaction [{}] timed out in later phase, committing", context.getTransactionId());
            // 继续执行提交操作
            if (status == TransactionStatus.PREPARED) {
                preCommit(context);
                doCommit(context);
            } else if (status == TransactionStatus.PRE_COMMIT) {
                doCommit(context);
            }
        }
    }
    
    /**
     * CanCommit阶段
     * 询问所有参与者是否可以提交事务
     *
     * @param context 事务上下文
     * @return 是否所有参与者都可以提交
     */
    private boolean canCommit(TransactionContext context) {
        logger.info("CanCommit phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.PREPARING);
        
        boolean allCanCommit = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                // 在3PC中，CanCommit阶段只是询问参与者是否可以提交，不需要实际准备资源
                // 这里简化为调用prepare方法，但实际实现可能需要专门的canCommit方法
                boolean canCommit = participant.prepare(context);
                if (!canCommit) {
                    logger.warn("Participant [{}] cannot commit in transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    allCanCommit = false;
                    break;
                }
            } catch (Exception e) {
                logger.error("Error occurred in CanCommit phase for participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                allCanCommit = false;
                break;
            }
        }
        
        return allCanCommit;
    }
    
    /**
     * PreCommit阶段
     * 通知所有参与者准备提交事务
     *
     * @param context 事务上下文
     * @return 是否所有参与者都准备好
     */
    private boolean preCommit(TransactionContext context) {
        logger.info("PreCommit phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.PRE_COMMIT);
        
        boolean allPrepared = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                // 在3PC中，PreCommit阶段要求参与者实际准备资源
                // 这里复用2PC的prepare方法，实际实现可能需要专门的preCommit方法
                boolean prepared = participant.prepare(context);
                if (!prepared) {
                    logger.warn("Participant [{}] failed to prepare in PreCommit phase for transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    allPrepared = false;
                    break;
                }
            } catch (Exception e) {
                logger.error("Error occurred in PreCommit phase for participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                allPrepared = false;
                break;
            }
        }
        
        context.setStatus(allPrepared ? TransactionStatus.PREPARED : TransactionStatus.PREPARE_FAILED);
        return allPrepared;
    }
    
    /**
     * DoCommit阶段
     * 通知所有参与者提交事务
     *
     * @param context 事务上下文
     * @return 是否所有参与者都提交成功
     */
    private boolean doCommit(TransactionContext context) {
        logger.info("DoCommit phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.COMMITTING);
        
        boolean allCommitted = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                boolean committed = participant.commit(context);
                if (!committed) {
                    logger.error("Participant [{}] failed to commit in DoCommit phase for transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId());
                    allCommitted = false;
                }
            } catch (Exception e) {
                logger.error("Error occurred in DoCommit phase for participant [{}] in transaction [{}]", 
                        participant.getParticipantId(), context.getTransactionId(), e);
                allCommitted = false;
            }
        }
        
        context.setStatus(allCommitted ? TransactionStatus.COMMITTED : TransactionStatus.COMMIT_FAILED);
        return allCommitted;
    }
}