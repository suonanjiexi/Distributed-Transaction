package com.dtx.annotation;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.manager.TransactionManager;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;

/**
 * 分布式事务注解处理器
 * 拦截带有@DistributedTransaction注解的方法，并应用分布式事务处理
 */
@Aspect
@Component
@Order(0) // 确保分布式事务在其他事务处理之前执行
public class DistributedTransactionAspect {

    private static final Logger logger = LoggerFactory.getLogger(DistributedTransactionAspect.class);

    @Autowired
    private TransactionManager transactionManager;

    /**
     * 环绕通知，处理带有@DistributedTransaction注解的方法
     *
     * @param joinPoint 连接点
     * @return 方法执行结果
     * @throws Throwable 执行过程中的异常
     */
    @Around("@annotation(com.dtx.annotation.DistributedTransaction)")
    public Object handleDistributedTransaction(ProceedingJoinPoint joinPoint) throws Throwable {
        // 获取方法签名
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();

        // 获取注解
        DistributedTransaction annotation = method.getAnnotation(DistributedTransaction.class);
        if (annotation == null) {
            // 如果没有注解，直接执行方法
            return joinPoint.proceed();
        }

        // 获取事务协议类型
        TransactionProtocol protocol = annotation.protocol();
        // 获取事务名称
        String transactionName = annotation.name();
        if (transactionName.isEmpty()) {
            // 如果没有指定事务名称，使用方法名
            transactionName = method.getName();
        }

        // 获取超时时间
        long timeout = annotation.timeout();
        // 获取是否只读
        boolean readOnly = annotation.readOnly();

        // 开始事务
        String transactionId = transactionManager.begin(protocol, transactionName);
        logger.debug("Started distributed transaction: {} with protocol: {}", transactionId, protocol);

        // 设置事务上下文属性
        TransactionContext context = transactionManager.getTransactionContext(transactionId);
        if (context != null) {
            context.setTimeout(timeout);
            context.setReadOnly(readOnly);
        }

        Object result = null;
        boolean committed = false;

        try {
            // 执行业务方法
            result = joinPoint.proceed();

            // 如果是只读事务，不需要提交
            if (!readOnly) {
                // 提交事务
                committed = transactionManager.commit(transactionId);
                if (committed) {
                    logger.debug("Committed distributed transaction: {}", transactionId);
                } else {
                    logger.error("Failed to commit distributed transaction: {}", transactionId);
                    throw new RuntimeException("Failed to commit distributed transaction: " + transactionId);
                }
            }

            return result;
        } catch (Throwable e) {
            logger.error("Error in distributed transaction: {}, rolling back", transactionId, e);
            // 回滚事务
            if (!readOnly && !committed) {
                try {
                    transactionManager.rollback(transactionId);
                    logger.debug("Rolled back distributed transaction: {}", transactionId);
                } catch (Exception rollbackEx) {
                    logger.error("Error rolling back distributed transaction: {}", transactionId, rollbackEx);
                }
            }
            throw e;
        } finally {
            // 检查事务状态
            TransactionStatus status = transactionManager.getTransactionStatus(transactionId);
            logger.debug("Distributed transaction: {} ended with status: {}", transactionId, status);
        }
    }
}