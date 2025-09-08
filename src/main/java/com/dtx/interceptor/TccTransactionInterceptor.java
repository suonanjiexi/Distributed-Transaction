package com.dtx.interceptor;

import com.dtx.annotation.TccTransaction;
import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionManager;
import com.dtx.core.TransactionStatus;
import com.dtx.exception.TransactionException;
import com.dtx.participant.TccParticipant;
import com.dtx.participant.TccParticipantStatus;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

/**
 * TCC事务拦截器
 * 拦截带有@TccTransaction注解的方法，实现TCC模式的自动管理
 */
public class TccTransactionInterceptor implements MethodInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(TccTransactionInterceptor.class);

    private final TransactionManager transactionManager;

    public TccTransactionInterceptor(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method method = invocation.getMethod();
        TccTransaction tccAnnotation = method.getAnnotation(TccTransaction.class);

        // 如果方法没有TCC事务注解，直接执行
        if (tccAnnotation == null) {
            return invocation.proceed();
        }

        // 获取当前事务上下文
        TransactionContext context = transactionManager.getCurrentTransaction();
        if (context == null) {
            throw new TransactionException("No active transaction found for TCC operation");
        }

        // 获取TCC注解属性
        String confirmMethod = tccAnnotation.confirmMethod();
        String cancelMethod = tccAnnotation.cancelMethod();
        long timeout = tccAnnotation.timeout();
        boolean async = tccAnnotation.async();

        // 获取目标对象
        Object target = invocation.getThis();
        if (!(target instanceof TccParticipant)) {
            throw new TransactionException("Target object must implement TccParticipant interface");
        }

        TccParticipant participant = (TccParticipant) target;

        // 设置参与者状态为TRYING
        participant.setParticipantStatus(TccParticipantStatus.TRYING);

        // 执行Try阶段
        try {
            // 更新事务状态
            context.setStatus(TransactionStatus.TRYING);

            // 执行Try方法
            Object result = invocation.proceed();

            // 设置参与者状态为TRIED
            participant.setParticipantStatus(TccParticipantStatus.TRIED);

            // 如果是异步模式，则在后台线程执行Confirm方法
            if (async) {
                executeConfirmAsync(participant, context, confirmMethod, timeout);
            }

            return result;
        } catch (Throwable e) {
            // Try阶段失败，设置参与者状态为TRY_FAILED
            participant.setParticipantStatus(TccParticipantStatus.TRY_FAILED);

            // 如果是异步模式，则在后台线程执行Cancel方法
            if (async) {
                executeCancelAsync(participant, context, cancelMethod, timeout);
            } else {
                // 同步模式下，立即执行Cancel方法
                executeCancel(participant, context, cancelMethod);
            }

            throw e;
        }
    }

    /**
     * 异步执行Confirm方法
     */
    private void executeConfirmAsync(TccParticipant participant, TransactionContext context,
                                    String confirmMethod, long timeout) {
        Thread confirmThread = new Thread(() -> {
            try {
                // 等待一段时间再执行Confirm，确保Try阶段完全完成
                TimeUnit.MILLISECONDS.sleep(100);
                executeConfirm(participant, context, confirmMethod);
            } catch (Exception e) {
                logger.error("Async confirm execution failed", e);
            }
        });
        confirmThread.setName("TCC-Confirm-" + context.getTransactionId());
        confirmThread.setDaemon(true);
        confirmThread.start();
    }

    /**
     * 执行Confirm方法
     */
    private void executeConfirm(TccParticipant participant, TransactionContext context, String confirmMethod) {
        try {
            // 设置参与者状态为CONFIRMING
            participant.setParticipantStatus(TccParticipantStatus.CONFIRMING);

            // 更新事务状态
            context.setStatus(TransactionStatus.CONFIRMING);

            // 执行Confirm方法
            boolean result = participant.confirmPhase(context);

            if (result) {
                // Confirm成功，设置参与者状态为CONFIRMED
                participant.setParticipantStatus(TccParticipantStatus.CONFIRMED);
                logger.info("TCC confirm phase executed successfully for transaction [{}]",
                        context.getTransactionId());
            } else {
                // Confirm失败，设置参与者状态为CONFIRM_FAILED
                participant.setParticipantStatus(TccParticipantStatus.CONFIRM_FAILED);
                logger.error("TCC confirm phase failed for transaction [{}]",
                        context.getTransactionId());
            }
        } catch (Exception e) {
            // Confirm异常，设置参与者状态为CONFIRM_FAILED
            participant.setParticipantStatus(TccParticipantStatus.CONFIRM_FAILED);
            logger.error("TCC confirm phase threw exception for transaction [{}]",
                    context.getTransactionId(), e);
        }
    }

    /**
     * 异步执行Cancel方法
     */
    private void executeCancelAsync(TccParticipant participant, TransactionContext context,
                                   String cancelMethod, long timeout) {
        Thread cancelThread = new Thread(() -> {
            try {
                // 等待一段时间再执行Cancel，确保Try阶段完全完成
                TimeUnit.MILLISECONDS.sleep(100);
                executeCancel(participant, context, cancelMethod);
            } catch (Exception e) {
                logger.error("Async cancel execution failed", e);
            }
        });
        cancelThread.setName("TCC-Cancel-" + context.getTransactionId());
        cancelThread.setDaemon(true);
        cancelThread.start();
    }

    /**
     * 执行Cancel方法
     */
    private void executeCancel(TccParticipant participant, TransactionContext context, String cancelMethod) {
        try {
            // 设置参与者状态为CANCELLING
            participant.setParticipantStatus(TccParticipantStatus.CANCELLING);

            // 更新事务状态
            context.setStatus(TransactionStatus.CANCELLING);

            // 执行Cancel方法
            boolean result = participant.cancelPhase(context);

            if (result) {
                // Cancel成功，设置参与者状态为CANCELLED
                participant.setParticipantStatus(TccParticipantStatus.CANCELLED);
                logger.info("TCC cancel phase executed successfully for transaction [{}]",
                        context.getTransactionId());
            } else {
                // Cancel失败，设置参与者状态为CANCEL_FAILED
                participant.setParticipantStatus(TccParticipantStatus.CANCEL_FAILED);
                logger.error("TCC cancel phase failed for transaction [{}]",
                        context.getTransactionId());
            }
        } catch (Exception e) {
            // Cancel异常，设置参与者状态为CANCEL_FAILED
            participant.setParticipantStatus(TccParticipantStatus.CANCEL_FAILED);
            logger.error("TCC cancel phase threw exception for transaction [{}]",
                    context.getTransactionId(), e);
        }
    }
}