package com.dtx.participant;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * TCC参与者抽象基类
 * 提供TCC参与者的通用实现和幂等性处理
 */
public abstract class AbstractTccParticipant implements TccParticipant {
    
    private static final Logger logger = LoggerFactory.getLogger(AbstractTccParticipant.class);
    
    /**
     * 参与者ID
     */
    protected final String participantId;
    
    /**
     * 资源URL
     */
    protected final String resourceUrl;
    
    /**
     * 参与者状态
     */
    protected volatile TccParticipantStatus status = TccParticipantStatus.INIT;
    
    /**
     * 事务执行记录，用于幂等性处理
     */
    private final Map<String, TccTransactionRecord> transactionRecords = new ConcurrentHashMap<>();
    
    /**
     * 构造函数
     */
    public AbstractTccParticipant(String participantId, String resourceUrl) {
        this.participantId = participantId;
        this.resourceUrl = resourceUrl;
    }
    
    @Override
    public String getParticipantId() {
        return participantId;
    }
    
    @Override
    public String getResourceUrl() {
        return resourceUrl;
    }
    
    @Override
    public TccParticipantStatus getParticipantStatus() {
        return status;
    }
    
    @Override
    public void setParticipantStatus(TccParticipantStatus status) {
        this.status = status;
    }
    
    @Override
    public boolean prepare(TransactionContext context) {
        // TCC模式下，prepare方法调用Try阶段
        return tryPhase(context);
    }
    
    @Override
    public boolean commit(TransactionContext context) {
        // TCC模式下，commit方法调用Confirm阶段
        return confirmPhase(context);
    }
    
    @Override
    public boolean rollback(TransactionContext context) {
        // TCC模式下，rollback方法调用Cancel阶段
        return cancelPhase(context);
    }
    
    @Override
    public boolean tryPhase(TransactionContext context) throws TransactionException {
        String txId = context.getTransactionId();
        logger.info("执行Try阶段 [{}] 参与者 [{}]", txId, participantId);
        
        // 幂等性检查
        if (needsIdempotentHandling()) {
            TccTransactionRecord record = transactionRecords.get(txId);
            if (record != null) {
                if (record.getTryResult() != null) {
                    logger.debug("Try阶段已执行，返回缓存结果 [{}] 参与者 [{}] 结果: {}", 
                            txId, participantId, record.getTryResult());
                    return record.getTryResult();
                }
            }
        }
        
        try {
            // 执行具体的Try逻辑
            boolean result = doTry(context);
            
            // 记录执行结果
            if (needsIdempotentHandling()) {
                TccTransactionRecord record = transactionRecords.computeIfAbsent(txId, 
                        k -> new TccTransactionRecord(txId));
                record.setTryResult(result);
            }
            
            if (result) {
                setParticipantStatus(TccParticipantStatus.TRIED);
                logger.info("Try阶段成功 [{}] 参与者 [{}]", txId, participantId);
            } else {
                setParticipantStatus(TccParticipantStatus.TRY_FAILED);
                logger.warn("Try阶段失败 [{}] 参与者 [{}]", txId, participantId);
            }
            
            return result;
        } catch (Exception e) {
            setParticipantStatus(TccParticipantStatus.TRY_FAILED);
            logger.error("Try阶段异常 [{}] 参与者 [{}]", txId, participantId, e);
            throw new TransactionException("Try阶段执行失败: " + e.getMessage(), e);
        }
    }
    
    @Override
    public boolean confirmPhase(TransactionContext context) throws TransactionException {
        String txId = context.getTransactionId();
        logger.info("执行Confirm阶段 [{}] 参与者 [{}]", txId, participantId);
        
        // 幂等性检查
        if (needsIdempotentHandling()) {
            TccTransactionRecord record = transactionRecords.get(txId);
            if (record != null && record.getConfirmResult() != null) {
                logger.debug("Confirm阶段已执行，返回缓存结果 [{}] 参与者 [{}] 结果: {}", 
                        txId, participantId, record.getConfirmResult());
                return record.getConfirmResult();
            }
        }
        
        try {
            // 执行具体的Confirm逻辑
            boolean result = doConfirm(context);
            
            // 记录执行结果
            if (needsIdempotentHandling()) {
                TccTransactionRecord record = transactionRecords.computeIfAbsent(txId, 
                        k -> new TccTransactionRecord(txId));
                record.setConfirmResult(result);
            }
            
            if (result) {
                setParticipantStatus(TccParticipantStatus.CONFIRMED);
                logger.info("Confirm阶段成功 [{}] 参与者 [{}]", txId, participantId);
                // 清理事务记录
                cleanupTransactionRecord(txId);
            } else {
                setParticipantStatus(TccParticipantStatus.CONFIRM_FAILED);
                logger.error("Confirm阶段失败 [{}] 参与者 [{}]", txId, participantId);
            }
            
            return result;
        } catch (Exception e) {
            setParticipantStatus(TccParticipantStatus.CONFIRM_FAILED);
            logger.error("Confirm阶段异常 [{}] 参与者 [{}]", txId, participantId, e);
            throw new TransactionException("Confirm阶段执行失败: " + e.getMessage(), e);
        }
    }
    
    @Override
    public boolean cancelPhase(TransactionContext context) throws TransactionException {
        String txId = context.getTransactionId();
        logger.info("执行Cancel阶段 [{}] 参与者 [{}]", txId, participantId);
        
        // 幂等性检查
        if (needsIdempotentHandling()) {
            TccTransactionRecord record = transactionRecords.get(txId);
            if (record != null && record.getCancelResult() != null) {
                logger.debug("Cancel阶段已执行，返回缓存结果 [{}] 参与者 [{}] 结果: {}", 
                        txId, participantId, record.getCancelResult());
                return record.getCancelResult();
            }
        }
        
        try {
            // 执行具体的Cancel逻辑
            boolean result = doCancel(context);
            
            // 记录执行结果
            if (needsIdempotentHandling()) {
                TccTransactionRecord record = transactionRecords.computeIfAbsent(txId, 
                        k -> new TccTransactionRecord(txId));
                record.setCancelResult(result);
            }
            
            if (result) {
                setParticipantStatus(TccParticipantStatus.CANCELLED);
                logger.info("Cancel阶段成功 [{}] 参与者 [{}]", txId, participantId);
                // 清理事务记录
                cleanupTransactionRecord(txId);
            } else {
                setParticipantStatus(TccParticipantStatus.CANCEL_FAILED);
                logger.error("Cancel阶段失败 [{}] 参与者 [{}]", txId, participantId);
            }
            
            return result;
        } catch (Exception e) {
            setParticipantStatus(TccParticipantStatus.CANCEL_FAILED);
            logger.error("Cancel阶段异常 [{}] 参与者 [{}]", txId, participantId, e);
            throw new TransactionException("Cancel阶段执行失败: " + e.getMessage(), e);
        }
    }
    
    @Override
    public TransactionStatus getStatus(String transactionId) {
        switch (status) {
            case INIT:
                return TransactionStatus.INIT;
            case TRIED:
                return TransactionStatus.TRIED;
            case TRY_FAILED:
                return TransactionStatus.TRY_FAILED;
            case CONFIRMED:
                return TransactionStatus.CONFIRMED;
            case CONFIRM_FAILED:
                return TransactionStatus.CONFIRM_FAILED;
            case CANCELLED:
                return TransactionStatus.CANCELLED;
            case CANCEL_FAILED:
                return TransactionStatus.CANCEL_FAILED;
            default:
                return TransactionStatus.UNKNOWN;
        }
    }
    
    /**
     * 具体的Try操作实现，子类需要重写
     */
    protected abstract boolean doTry(TransactionContext context) throws Exception;
    
    /**
     * 具体的Confirm操作实现，子类需要重写
     */
    protected abstract boolean doConfirm(TransactionContext context) throws Exception;
    
    /**
     * 具体的Cancel操作实现，子类需要重写
     */
    protected abstract boolean doCancel(TransactionContext context) throws Exception;
    
    /**
     * 清理事务记录
     */
    private void cleanupTransactionRecord(String transactionId) {
        transactionRecords.remove(transactionId);
        logger.debug("清理事务记录 [{}] 参与者 [{}]", transactionId, participantId);
    }
    
    /**
     * TCC事务执行记录
     */
    private static class TccTransactionRecord {
        private final String transactionId;
        private Boolean tryResult;
        private Boolean confirmResult;
        private Boolean cancelResult;
        private final long createTime;
        
        public TccTransactionRecord(String transactionId) {
            this.transactionId = transactionId;
            this.createTime = System.currentTimeMillis();
        }
        
        // Getters and Setters
        public String getTransactionId() {
            return transactionId;
        }
        
        public Boolean getTryResult() {
            return tryResult;
        }
        
        public void setTryResult(Boolean tryResult) {
            this.tryResult = tryResult;
        }
        
        public Boolean getConfirmResult() {
            return confirmResult;
        }
        
        public void setConfirmResult(Boolean confirmResult) {
            this.confirmResult = confirmResult;
        }
        
        public Boolean getCancelResult() {
            return cancelResult;
        }
        
        public void setCancelResult(Boolean cancelResult) {
            this.cancelResult = cancelResult;
        }
        
        public long getCreateTime() {
            return createTime;
        }
    }
}