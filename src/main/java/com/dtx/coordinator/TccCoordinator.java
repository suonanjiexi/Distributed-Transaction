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
        logger.info("Executing Try phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.TRYING);
        
        List<TccParticipant> succeededParticipants = new ArrayList<>();
        boolean allSucceeded = true;
        
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                logger.error("Participant [{}] is not a TccParticipant", participant.getParticipantId());
                allSucceeded = false;
                break;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                boolean tryResult = tccParticipant.tryPhase(context);
                if (tryResult) {
                    succeededParticipants.add(tccParticipant);
                } else {
                    logger.warn("Try phase failed for participant [{}] in transaction [{}]", 
                            tccParticipant.getParticipantId(), context.getTransactionId());
                    allSucceeded = false;
                    break;
                }
            } catch (Exception e) {
                logger.error("Error occurred in Try phase for participant [{}] in transaction [{}]", 
                        tccParticipant.getParticipantId(), context.getTransactionId(), e);
                allSucceeded = false;
                break;
            }
        }
        
        // 如果有参与者失败，则对已成功的参与者执行Cancel操作
        if (!allSucceeded && !succeededParticipants.isEmpty()) {
            logger.info("Rolling back {} succeeded participants in transaction [{}]", 
                    succeededParticipants.size(), context.getTransactionId());
            
            for (TccParticipant participant : succeededParticipants) {
                try {
                    participant.cancelPhase(context);
                } catch (Exception e) {
                    logger.error("Error occurred while cancelling participant [{}] in transaction [{}]", 
                            participant.getParticipantId(), context.getTransactionId(), e);
                }
            }
        }
        
        context.setStatus(allSucceeded ? TransactionStatus.TRIED : TransactionStatus.TRY_FAILED);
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
        logger.info("Executing Confirm phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.CONFIRMING);
        
        boolean allConfirmed = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                logger.error("Participant [{}] is not a TccParticipant", participant.getParticipantId());
                allConfirmed = false;
                continue;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                boolean confirmResult = tccParticipant.confirmPhase(context);
                if (!confirmResult) {
                    logger.error("Confirm phase failed for participant [{}] in transaction [{}]", 
                            tccParticipant.getParticipantId(), context.getTransactionId());
                    allConfirmed = false;
                }
            } catch (Exception e) {
                logger.error("Error occurred in Confirm phase for participant [{}] in transaction [{}]", 
                        tccParticipant.getParticipantId(), context.getTransactionId(), e);
                allConfirmed = false;
            }
        }
        
        context.setStatus(allConfirmed ? TransactionStatus.CONFIRMED : TransactionStatus.CONFIRM_FAILED);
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
        logger.info("Executing Cancel phase for transaction [{}]", context.getTransactionId());
        context.setStatus(TransactionStatus.CANCELLING);
        
        boolean allCancelled = true;
        for (TransactionParticipant participant : context.getParticipants()) {
            if (!(participant instanceof TccParticipant)) {
                logger.error("Participant [{}] is not a TccParticipant", participant.getParticipantId());
                allCancelled = false;
                continue;
            }
            
            TccParticipant tccParticipant = (TccParticipant) participant;
            try {
                boolean cancelResult = tccParticipant.cancelPhase(context);
                if (!cancelResult) {
                    logger.error("Cancel phase failed for participant [{}] in transaction [{}]", 
                            tccParticipant.getParticipantId(), context.getTransactionId());
                    allCancelled = false;
                }
            } catch (Exception e) {
                logger.error("Error occurred in Cancel phase for participant [{}] in transaction [{}]", 
                        tccParticipant.getParticipantId(), context.getTransactionId(), e);
                allCancelled = false;
            }
        }
        
        context.setStatus(allCancelled ? TransactionStatus.CANCELLED : TransactionStatus.CANCEL_FAILED);
        return allCancelled;
    }
}