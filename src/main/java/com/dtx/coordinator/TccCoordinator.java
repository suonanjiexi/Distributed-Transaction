package com.dtx.coordinator;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionCoordinator;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;
import com.dtx.participant.TccParticipant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * TCC模式协调器实现
 * 实现Try-Confirm-Cancel（TCC）模式的事务协调逻辑
 */
public class TccCoordinator implements TransactionCoordinator {
    
    private static final Logger logger = LoggerFactory.getLogger(TccCoordinator.class);
    
    @Override
    public TransactionProtocol getProtocol() {
        return TransactionProtocol.TCC;
    }
    
    @Override
    public void begin(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        context.setStatus(TransactionStatus.INIT);
        logger.info("Transaction [{}] started with TCC protocol", context.getTransactionId());
    }
    
    @Override
    public boolean commit(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        // 阶段1：Try阶段
        boolean tryResult = executeTry(context);
        if (!tryResult) {
            logger.warn("Transaction [{}] Try phase failed, executing Cancel", context.getTransactionId());
            executeCancel(context);
            return false;
        }
        
        // 阶段2：Confirm阶段
        return executeConfirm(context);
    }
    
    @Override
    public boolean rollback(TransactionContext context) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        logger.info("Rolling back transaction [{}] with TCC protocol", context.getTransactionId());
        return executeCancel(context);
    }
    
    @Override
    public void registerParticipant(TransactionContext context, TransactionParticipant participant) throws TransactionException {
        if (context == null) {
            throw new TransactionException("Transaction context cannot be null");
        }
        
        if (participant == null) {
            throw new TransactionException("Participant cannot be null");
        }
        
        if (!(participant instanceof TccParticipant)) {
            throw new TransactionException("Participant must implement TccParticipant interface for TCC protocol");
        }
        
        context.registerParticipant(participant);
        logger.debug("TCC Participant [{}] registered in transaction [{}]", 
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
        
        // TCC的超时处理策略：
        // 1. 如果在Try阶段超时，则执行Cancel操作
        // 2. 如果在Confirm阶段超时，则继续尝试Confirm操作（假设Try已成功）
        if (status == TransactionStatus.INIT || status == TransactionStatus.TRYING) {
            logger.info("Transaction [{}] timed out in Try phase, executing Cancel", context.getTransactionId());
            executeCancel(context);
        } else if (status == TransactionStatus.CONFIRMING) {
            logger.info("Transaction [{}] timed out in Confirm phase, retrying Confirm", context.getTransactionId());
            executeConfirm(context);
        }
    }
    
    /**
     * 执行Try阶段
     * 调用所有参与者的Try方法
     *
     * @param context 事务上下文
     * @return 是否所有参与者的Try操作都成功
     */
    private boolean executeTry(TransactionContext context) {
        logger.info("执行Try阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为Tried", context.getTransactionId());
            context.setStatus(TransactionStatus.TRIED);
            return true;
        }
        
        context.setStatus(TransactionStatus.TRYING);
        
        List<TccParticipant> succeededParticipants = new ArrayList<>();
        boolean allSucceeded = true;
        String failureReason = null;
        
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                failureReason = "参与者 [" + participant.getParticipantId() + "] 不是TccParticipant";
                logger.error(failureReason);
                allSucceeded = false;
                break;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                logger.debug("执行参与者 [{}] 的Try操作", tccParticipant.getParticipantId());
                
                boolean tryResult = tccParticipant.tryPhase(context);
                if (tryResult) {
                    succeededParticipants.add(tccParticipant);
                    logger.debug("参与者 [{}] Try操作成功", tccParticipant.getParticipantId());
                } else {
                    failureReason = "参与者 [" + tccParticipant.getParticipantId() + "] Try阶段失败";
                    logger.warn(failureReason);
                    allSucceeded = false;
                    break;
                }
            } catch (Exception e) {
                failureReason = "参与者 [" + tccParticipant.getParticipantId() + "] Try阶段异常: " + e.getMessage();
                logger.error("参与者 [{}] Try阶段发生异常", tccParticipant.getParticipantId(), e);
                allSucceeded = false;
                break;
            }
        }
        
        // 如果有参与者失败，则对已成功的参与者执行Cancel操作
        if (!allSucceeded && !succeededParticipants.isEmpty()) {
            logger.info("对 {} 个已成功的参与者执行补偿操作 [{}]", 
                    succeededParticipants.size(), context.getTransactionId());
            
            int compensationFailures = 0;
            for (TccParticipant participant : succeededParticipants) {
                try {
                    boolean cancelResult = participant.cancelPhase(context);
                    if (!cancelResult) {
                        compensationFailures++;
                        logger.error("参与者 [{}] 补偿操作失败", participant.getParticipantId());
                    }
                } catch (Exception e) {
                    compensationFailures++;
                    logger.error("参与者 [{}] 补偿操作异常", participant.getParticipantId(), e);
                }
            }
            
            if (compensationFailures > 0) {
                logger.error("事务 [{}] 有 {} 个参与者补偿失败，需要手工干预", 
                        context.getTransactionId(), compensationFailures);
                context.setAttribute("compensationFailures", compensationFailures);
            }
        }
        
        TransactionStatus finalStatus = allSucceeded ? TransactionStatus.TRIED : TransactionStatus.TRY_FAILED;
        context.setStatus(finalStatus);
        
        if (failureReason != null) {
            context.setAttribute("failureReason", failureReason);
        }
        
        logger.info("Try阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, 
                succeededParticipants.size(), context.getParticipants().size());
        
        return allSucceeded;
    }
    
    /**
     * 执行Confirm阶段
     * 调用所有参与者的Confirm方法
     *
     * @param context 事务上下文
     * @return 是否所有参与者的Confirm操作都成功
     */
    private boolean executeConfirm(TransactionContext context) {
        logger.info("执行Confirm阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为Confirmed", context.getTransactionId());
            context.setStatus(TransactionStatus.CONFIRMED);
            return true;
        }
        
        context.setStatus(TransactionStatus.CONFIRMING);
        
        int successCount = 0;
        int failureCount = 0;
        boolean allConfirmed = true;
        List<String> failureReasons = new ArrayList<>();
        
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                String reason = "参与者 [" + participant.getParticipantId() + "] 不是TccParticipant";
                logger.error(reason);
                failureReasons.add(reason);
                allConfirmed = false;
                failureCount++;
                continue;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                logger.debug("执行参与者 [{}] 的Confirm操作", tccParticipant.getParticipantId());
                
                boolean confirmResult = tccParticipant.confirmPhase(context);
                if (confirmResult) {
                    successCount++;
                    logger.debug("参与者 [{}] Confirm操作成功", tccParticipant.getParticipantId());
                } else {
                    String reason = "参与者 [" + tccParticipant.getParticipantId() + "] Confirm阶段失败";
                    logger.error(reason);
                    failureReasons.add(reason);
                    allConfirmed = false;
                    failureCount++;
                }
            } catch (Exception e) {
                String reason = "参与者 [" + tccParticipant.getParticipantId() + "] Confirm阶段异常: " + e.getMessage();
                logger.error("参与者 [{}] Confirm阶段发生异常", tccParticipant.getParticipantId(), e);
                failureReasons.add(reason);
                allConfirmed = false;
                failureCount++;
            }
        }
        
        TransactionStatus finalStatus = allConfirmed ? TransactionStatus.CONFIRMED : TransactionStatus.CONFIRM_FAILED;
        context.setStatus(finalStatus);
        
        // 记录统计信息和失败原因
        if (failureCount > 0) {
            context.setAttribute("confirmFailures", failureCount);
            context.setAttribute("confirmFailureReasons", String.join("; ", failureReasons));
        }
        context.setAttribute("confirmSuccessCount", successCount);
        
        logger.info("Confirm阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, successCount, context.getParticipants().size());
        
        if (!failureReasons.isEmpty()) {
            logger.warn("Confirm阶段失败原因 [{}]: {}", 
                    context.getTransactionId(), String.join("; ", failureReasons));
        }
        
        return allConfirmed;
    }
    
    /**
     * 执行Cancel阶段
     * 调用所有参与者的Cancel方法
     *
     * @param context 事务上下文
     * @return 是否所有参与者的Cancel操作都成功
     */
    private boolean executeCancel(TransactionContext context) {
        logger.info("执行Cancel阶段 [{}], 参与者数量: {}", 
                context.getTransactionId(), context.getParticipants().size());
        
        if (context.getParticipants().isEmpty()) {
            logger.warn("事务 [{}] 无参与者，直接标记为Cancelled", context.getTransactionId());
            context.setStatus(TransactionStatus.CANCELLED);
            return true;
        }
        
        context.setStatus(TransactionStatus.CANCELLING);
        
        int successCount = 0;
        int failureCount = 0;
        boolean allCancelled = true;
        List<String> failureReasons = new ArrayList<>();
        
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                String reason = "参与者 [" + participant.getParticipantId() + "] 不是TccParticipant";
                logger.error(reason);
                failureReasons.add(reason);
                allCancelled = false;
                failureCount++;
                continue;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                logger.debug("执行参与者 [{}] 的Cancel操作", tccParticipant.getParticipantId());
                
                boolean cancelResult = tccParticipant.cancelPhase(context);
                if (cancelResult) {
                    successCount++;
                    logger.debug("参与者 [{}] Cancel操作成功", tccParticipant.getParticipantId());
                } else {
                    String reason = "参与者 [" + tccParticipant.getParticipantId() + "] Cancel阶段失败";
                    logger.error(reason);
                    failureReasons.add(reason);
                    allCancelled = false;
                    failureCount++;
                }
            } catch (Exception e) {
                String reason = "参与者 [" + tccParticipant.getParticipantId() + "] Cancel阶段异常: " + e.getMessage();
                logger.error("参与者 [{}] Cancel阶段发生异常", tccParticipant.getParticipantId(), e);
                failureReasons.add(reason);
                allCancelled = false;
                failureCount++;
            }
        }
        
        TransactionStatus finalStatus = allCancelled ? TransactionStatus.CANCELLED : TransactionStatus.CANCEL_FAILED;
        context.setStatus(finalStatus);
        
        // 记录统计信息和失败原因
        if (failureCount > 0) {
            context.setAttribute("cancelFailures", failureCount);
            context.setAttribute("cancelFailureReasons", String.join("; ", failureReasons));
            logger.error("事务 [{}] 有 {} 个参与者Cancel失败，可能需要手工干预", 
                    context.getTransactionId(), failureCount);
        }
        context.setAttribute("cancelSuccessCount", successCount);
        
        logger.info("Cancel阶段完成 [{}]: {}, 成功参与者: {}/{}", 
                context.getTransactionId(), finalStatus, successCount, context.getParticipants().size());
        
        if (!failureReasons.isEmpty()) {
            logger.warn("Cancel阶段失败原因 [{}]: {}", 
                    context.getTransactionId(), String.join("; ", failureReasons));
        }
        
        return allCancelled;
    }
}