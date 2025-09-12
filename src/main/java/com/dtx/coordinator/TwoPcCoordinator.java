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
        logger.info("执行准备阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为已准备", context.getTransactionId());
            context.setStatus(TransactionStatus.PREPARED);
            return true;
        }
        
        context.setStatus(TransactionStatus.PREPARING);
        
        int successCount = 0;
        boolean allPrepared = true;
        String failureReason = null;
        
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                logger.debug("执行参与者 [{}] 的准备操作", participant.getParticipantId());
                
                boolean prepared = participant.prepare(context);
                if (prepared) {
                    successCount++;
                    logger.debug("参与者 [{}] 准备成功", participant.getParticipantId());
                } else {
                    failureReason = "参与者 [" + participant.getParticipantId() + "] 准备失败";
                    logger.warn(failureReason);
                    allPrepared = false;
                    break;
                }
            } catch (Exception e) {
                failureReason = "参与者 [" + participant.getParticipantId() + "] 准备异常: " + e.getMessage();
                logger.error("参与者 [{}] 准备时发生异常", participant.getParticipantId(), e);
                allPrepared = false;
                break;
            }
        }
        
        TransactionStatus finalStatus = allPrepared ? TransactionStatus.PREPARED : TransactionStatus.PREPARE_FAILED;
        context.setStatus(finalStatus);
        
        if (failureReason != null) {
            context.setAttribute("prepareFailureReason", failureReason);
        }
        context.setAttribute("prepareSuccessCount", successCount);
        
        logger.info("准备阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, successCount, context.getParticipants().size());
        
        if (failureReason != null) {
            logger.warn("准备失败原因 [{}]: {}", context.getTransactionId(), failureReason);
        }
        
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
        logger.info("执行提交阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为已提交", context.getTransactionId());
            context.setStatus(TransactionStatus.COMMITTED);
            return true;
        }
        
        context.setStatus(TransactionStatus.COMMITTING);
        
        int successCount = 0;
        int failureCount = 0;
        boolean allCommitted = true;
        List<String> failureReasons = new ArrayList<>();
        
        for (TransactionParticipant participant : context.getParticipants()) {
            try {
                logger.debug("执行参与者 [{}] 的提交操作", participant.getParticipantId());
                
                boolean committed = participant.commit(context);
                if (committed) {
                    successCount++;
                    logger.debug("参与者 [{}] 提交成功", participant.getParticipantId());
                } else {
                    String reason = "参与者 [" + participant.getParticipantId() + "] 提交失败";
                    logger.error(reason);
                    failureReasons.add(reason);
                    allCommitted = false;
                    failureCount++;
                }
            } catch (Exception e) {
                String reason = "参与者 [" + participant.getParticipantId() + "] 提交异常: " + e.getMessage();
                logger.error("参与者 [{}] 提交时发生异常", participant.getParticipantId(), e);
                failureReasons.add(reason);
                allCommitted = false;
                failureCount++;
            }
        }
        
        TransactionStatus finalStatus = allCommitted ? TransactionStatus.COMMITTED : TransactionStatus.COMMIT_FAILED;
        context.setStatus(finalStatus);
        
        // 记录统计信息和失败原因
        if (failureCount > 0) {
            context.setAttribute("commitFailures", failureCount);
            context.setAttribute("commitFailureReasons", String.join("; ", failureReasons));
            logger.error("事务 [{}] 有 {} 个参与者提交失败，数据可能不一致", 
                    context.getTransactionId(), failureCount);
        }
        context.setAttribute("commitSuccessCount", successCount);
        
        logger.info("提交阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, successCount, context.getParticipants().size());
        
        if (!failureReasons.isEmpty()) {
            logger.warn("提交失败原因 [{}]: {}", 
                    context.getTransactionId(), String.join("; ", failureReasons));
        }
        
        return allCommitted;
    }
}