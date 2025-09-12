package com.dtx.coordinator;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionCoordinator;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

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
        
        logger.info("执行事务回滚 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为已回滚", context.getTransactionId());
            context.setStatus(TransactionStatus.ROLLED_BACK);
            return true;
        }
        
        context.setStatus(TransactionStatus.ROLLING_BACK);
        
        int successCount = 0;
        int failureCount = 0;
        boolean allRolledBack = true;
        List<String> failureReasons = new ArrayList<>();
        
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                logger.debug("执行参与者 [{}] 的回滚操作", participant.getParticipantId());
                
                boolean rollbackResult = participant.rollback(context);
                if (rollbackResult) {
                    successCount++;
                    logger.debug("参与者 [{}] 回滚成功", participant.getParticipantId());
                } else {
                    String reason = "参与者 [" + participant.getParticipantId() + "] 回滚失败";
                    logger.error(reason);
                    failureReasons.add(reason);
                    allRolledBack = false;
                    failureCount++;
                }
            } catch (Exception e) {
                String reason = "参与者 [" + participant.getParticipantId() + "] 回滚异常: " + e.getMessage();
                logger.error("参与者 [{}] 回滚时发生异常", participant.getParticipantId(), e);
                failureReasons.add(reason);
                allRolledBack = false;
                failureCount++;
            }
        }
        
        TransactionStatus finalStatus = allRolledBack ? TransactionStatus.ROLLED_BACK : TransactionStatus.ROLLBACK_FAILED;
        context.setStatus(finalStatus);
        
        // 记录统计信息和失败原因
        if (failureCount > 0) {
            context.setAttribute("rollbackFailures", failureCount);
            context.setAttribute("rollbackFailureReasons", String.join("; ", failureReasons));
            logger.error("事务 [{}] 有 {} 个参与者回滚失败，可能需要手工干预", 
                    context.getTransactionId(), failureCount);
        }
        context.setAttribute("rollbackSuccessCount", successCount);
        
        logger.info("回滚阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, successCount, context.getParticipants().size());
        
        if (!failureReasons.isEmpty()) {
            logger.warn("回滚失败原因 [{}]: {}", 
                    context.getTransactionId(), String.join("; ", failureReasons));
        }
        
        return allRolledBack;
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
        logger.info("执行CanCommit阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接通过CanCommit阶段", context.getTransactionId());
            return true;
        }
        
        context.setStatus(TransactionStatus.PREPARING);
        
        int successCount = 0;
        boolean allCanCommit = true;
        String failureReason = null;
        
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                logger.debug("询问参与者 [{}] 是否可以提交", participant.getParticipantId());
                
                boolean canCommit = participant.prepare(context);
                if (canCommit) {
                    successCount++;
                    logger.debug("参与者 [{}] 可以提交", participant.getParticipantId());
                } else {
                    failureReason = "参与者 [" + participant.getParticipantId() + "] 不能提交";
                    logger.warn(failureReason);
                    allCanCommit = false;
                    break;
                }
            } catch (Exception e) {
                failureReason = "参与者 [" + participant.getParticipantId() + "] CanCommit异常: " + e.getMessage();
                logger.error("参与者 [{}] CanCommit阶段发生异常", participant.getParticipantId(), e);
                allCanCommit = false;
                break;
            }
        }
        
        if (failureReason != null) {
            context.setAttribute("canCommitFailureReason", failureReason);
        }
        context.setAttribute("canCommitSuccessCount", successCount);
        
        logger.info("CanCommit阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), allCanCommit ? "成功" : "失败", 
                successCount, context.getParticipants().size());
        
        return allCanCommit;
    }
    
    /**
     * PreCommit阶段 - 简化版
     */
    private boolean preCommit(TransactionContext context) {
        logger.info("执行PreCommit阶段 [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.PRE_COMMIT);
        
        int successCount = 0;
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                if (participant.prepare(context)) {
                    successCount++;
                }
            } catch (Exception e) {
                logger.error("参与者 [{}] PreCommit异常", participant.getParticipantId(), e);
                return false;
            }
        }
        
        context.setStatus(TransactionStatus.PREPARED);
        context.setAttribute("preCommitSuccessCount", successCount);
        return true;
    }
    
    /**
     * DoCommit阶段 - 简化版
     */
    private boolean doCommit(TransactionContext context) {
        logger.info("执行DoCommit阶段 [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.COMMITTING);
        
        int successCount = 0;
        int failureCount = 0;
        
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                if (participant.commit(context)) {
                    successCount++;
                } else {
                    failureCount++;
                }
            } catch (Exception e) {
                logger.error("参与者 [{}] DoCommit异常", participant.getParticipantId(), e);
                failureCount++;
            }
        }
        
        boolean success = failureCount == 0;
        context.setStatus(success ? TransactionStatus.COMMITTED : TransactionStatus.COMMIT_FAILED);
        context.setAttribute("doCommitSuccessCount", successCount);
        context.setAttribute("doCommitFailures", failureCount);
        
        logger.info("DoCommit完成 [{}]: {}/{} 成功", context.getTransactionId(), successCount, 
                context.getParticipants().size());
        return success;
    }
}