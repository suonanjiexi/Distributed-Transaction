package com.dtx.spring;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionManager;
import com.dtx.exception.TransactionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 事务同步管理器
 * 用于管理事务同步操作
 */
public class TransactionSynchronizationManager {

    private static final Logger logger = LoggerFactory.getLogger(TransactionSynchronizationManager.class);

    private final TransactionManager transactionManager;

    /**
     * 事务同步器映射表
     * 根据事务ID映射到对应的同步器列表
     */
    private final Map<String, List<TransactionSynchronization>> synchronizations = new ConcurrentHashMap<>();

    public TransactionSynchronizationManager(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    /**
     * 注册事务同步器
     *
     * @param synchronization 事务同步器
     * @throws TransactionException 如果当前没有活动事务
     */
    public void registerSynchronization(TransactionSynchronization synchronization) throws TransactionException {
        TransactionContext context = transactionManager.getCurrentTransaction();
        if (context == null) {
            throw new TransactionException("No active transaction found for synchronization");
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.computeIfAbsent(txId, k -> new ArrayList<>());
        syncList.add(synchronization);

        logger.debug("Registered synchronization for transaction [{}]: {}", txId, synchronization);
    }

    /**
     * 获取当前事务的同步器列表
     *
     * @return 同步器列表，如果当前没有活动事务则返回空列表
     */
    public List<TransactionSynchronization> getSynchronizations() {
        TransactionContext context = transactionManager.getCurrentTransaction();
        if (context == null) {
            return Collections.emptyList();
        }

        String txId = context.getTransactionId();
        return synchronizations.getOrDefault(txId, Collections.emptyList());
    }

    /**
     * 触发事务提交前同步
     *
     * @param context 事务上下文
     */
    public void triggerBeforeCommit(TransactionContext context) {
        if (context == null) {
            return;
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.getOrDefault(txId, Collections.emptyList());

        for (TransactionSynchronization synchronization : syncList) {
            try {
                synchronization.beforeCommit(context);
            } catch (Exception e) {
                logger.error("Error during beforeCommit synchronization for transaction [{}]", txId, e);
            }
        }
    }

    /**
     * 触发事务提交后同步
     *
     * @param context 事务上下文
     * @param status 提交状态（成功为true，失败为false）
     */
    public void triggerAfterCommit(TransactionContext context, boolean status) {
        if (context == null) {
            return;
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.getOrDefault(txId, Collections.emptyList());

        for (TransactionSynchronization synchronization : syncList) {
            try {
                synchronization.afterCommit(context, status);
            } catch (Exception e) {
                logger.error("Error during afterCommit synchronization for transaction [{}]", txId, e);
            }
        }
    }

    /**
     * 触发事务回滚前同步
     *
     * @param context 事务上下文
     */
    public void triggerBeforeRollback(TransactionContext context) {
        if (context == null) {
            return;
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.getOrDefault(txId, Collections.emptyList());

        for (TransactionSynchronization synchronization : syncList) {
            try {
                synchronization.beforeRollback(context);
            } catch (Exception e) {
                logger.error("Error during beforeRollback synchronization for transaction [{}]", txId, e);
            }
        }
    }

    /**
     * 触发事务回滚后同步
     *
     * @param context 事务上下文
     */
    public void triggerAfterRollback(TransactionContext context) {
        if (context == null) {
            return;
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.getOrDefault(txId, Collections.emptyList());

        for (TransactionSynchronization synchronization : syncList) {
            try {
                synchronization.afterRollback(context);
            } catch (Exception e) {
                logger.error("Error during afterRollback synchronization for transaction [{}]", txId, e);
            }
        }
    }

    /**
     * 触发事务完成后同步
     *
     * @param context 事务上下文
     */
    public void triggerAfterCompletion(TransactionContext context) {
        if (context == null) {
            return;
        }

        String txId = context.getTransactionId();
        List<TransactionSynchronization> syncList = synchronizations.getOrDefault(txId, Collections.emptyList());

        for (TransactionSynchronization synchronization : syncList) {
            try {
                synchronization.afterCompletion(context);
            } catch (Exception e) {
                logger.error("Error during afterCompletion synchronization for transaction [{}]", txId, e);
            }
        }

        // 清理同步器
        synchronizations.remove(txId);
    }
}