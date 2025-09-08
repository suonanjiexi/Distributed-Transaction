package com.dtx.spring;

import com.dtx.annotation.DistributedTransaction;
import com.dtx.annotation.Propagation;
import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.exception.DistributedTransactionException;
import com.dtx.core.TransactionManager;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 分布式事务切面
 */
@Aspect
@Component
@Order(0) // 确保在Spring事务之前执行
@RequiredArgsConstructor
public class DistributedTransactionAspect {

    private static final Logger log = LoggerFactory.getLogger(DistributedTransactionAspect.class);

    private final TransactionManager transactionManager;
    private final DistributedTransactionProperties properties;

    /**
     * 环绕通知，拦截带有@DistributedTransaction注解的方法
     */
    @Around("@annotation(com.dtx.annotation.DistributedTransaction)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        // 获取方法签名
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        
        // 获取注解
        DistributedTransaction annotation = method.getAnnotation(DistributedTransaction.class);
        if (annotation == null) {
            return joinPoint.proceed();
        }
        
        // 如果分布式事务未启用，直接执行方法
        if (!properties.isEnabled()) {
            log.debug("Distributed transaction is disabled, executing method directly: {}", method.getName());
            return joinPoint.proceed();
        }
        
        // 获取事务属性
        TransactionProtocol protocol = annotation.protocol();
        long timeout = annotation.timeout() > 0 ? annotation.timeout() : properties.getDefaultTimeout();
        Propagation propagation = annotation.propagation();
        boolean readOnly = annotation.readOnly();
        
        // 获取当前事务ID
        String currentTransactionId = transactionManager.getCurrentTransactionId();
        
        // 根据传播行为处理事务
        TransactionContext context = null;
        boolean isNewTransaction = false;
        
        try {
            // 处理传播行为
            switch (propagation) {
                case REQUIRED:
                    if (currentTransactionId == null) {
                        // 如果没有事务，创建新事务
                        context = transactionManager.begin(protocol, timeout);
                        isNewTransaction = true;
                    } else {
                        // 使用现有事务
                        context = transactionManager.getTransaction(currentTransactionId);
                    }
                    break;
                    
                case REQUIRES_NEW:
                    // 总是创建新事务
                    if (currentTransactionId == null) {
                        context = transactionManager.begin(protocol, timeout);
                    } else {
                        context = transactionManager.beginChildTransaction(currentTransactionId, protocol, timeout);
                    }
                    isNewTransaction = true;
                    break;
                    
                case SUPPORTS:
                    if (currentTransactionId != null) {
                        // 如果有事务，使用现有事务
                        context = transactionManager.getTransaction(currentTransactionId);
                    }
                    // 如果没有事务，不创建事务
                    break;
                    
                case NOT_SUPPORTED:
                    // 不支持事务，如果有事务，挂起它（当前实现简单忽略现有事务）
                    break;
                    
                case MANDATORY:
                    if (currentTransactionId == null) {
                        // 如果没有事务，抛出异常
                        throw new DistributedTransactionException(
                                "Transaction is mandatory but no existing transaction found",
                                null,
                                "NO_TRANSACTION");
                    }
                    context = transactionManager.getTransaction(currentTransactionId);
                    break;
                    
                case NEVER:
                    if (currentTransactionId != null) {
                        // 如果有事务，抛出异常
                        throw new DistributedTransactionException(
                                "Transaction is not allowed but an existing transaction found",
                                currentTransactionId,
                                "EXISTING_TRANSACTION");
                    }
                    break;
                    
                case NESTED:
                    if (currentTransactionId == null) {
                        // 如果没有事务，创建新事务
                        context = transactionManager.begin(protocol, timeout);
                        isNewTransaction = true;
                    } else {
                        // 创建嵌套事务（当前实现为子事务）
                        context = transactionManager.beginChildTransaction(currentTransactionId, protocol, timeout);
                        isNewTransaction = true;
                    }
                    break;
            }
            
            // 如果是只读事务，不需要提交或回滚
            if (readOnly) {
                return joinPoint.proceed();
            }
            
            // 执行目标方法
            Object result = joinPoint.proceed();
            
            // 如果创建了新事务，提交它
            if (isNewTransaction && context != null) {
                commitTransaction(context.getTransactionId(), annotation);
            }
            
            return result;
        } catch (Throwable ex) {
            // 处理异常
            if (isNewTransaction && context != null) {
                // 检查是否需要回滚
                if (shouldRollback(ex, annotation)) {
                    rollbackTransaction(context.getTransactionId());
                } else {
                    // 如果异常不需要回滚，仍然提交事务
                    commitTransaction(context.getTransactionId(), annotation);
                }
            }
            throw ex;
        }
    }
    
    /**
     * 提交事务
     */
    private void commitTransaction(String transactionId, DistributedTransaction annotation) {
        try {
            log.debug("Committing transaction: {}", transactionId);
            transactionManager.commit(transactionId);
        } catch (Exception e) {
            log.error("Error committing transaction: {}", transactionId, e);
            throw new DistributedTransactionException(
                    "Error committing transaction",
                    e,
                    transactionId,
                    "COMMIT_ERROR");
        }
    }
    
    /**
     * 回滚事务
     */
    private void rollbackTransaction(String transactionId) {
        try {
            log.debug("Rolling back transaction: {}", transactionId);
            transactionManager.rollback(transactionId);
        } catch (Exception e) {
            log.error("Error rolling back transaction: {}", transactionId, e);
            throw new DistributedTransactionException(
                    "Error rolling back transaction",
                    e,
                    transactionId,
                    "ROLLBACK_ERROR");
        }
    }
    
    /**
     * 判断是否应该回滚事务
     */
    private boolean shouldRollback(Throwable ex, DistributedTransaction annotation) {
        // 获取不需要回滚的异常类
        Set<Class<? extends Throwable>> noRollbackFor = new HashSet<>(Arrays.asList(annotation.noRollbackFor()));
        
        // 获取需要回滚的异常类
        Set<Class<? extends Throwable>> rollbackFor = new HashSet<>(Arrays.asList(annotation.rollbackFor()));
        
        // 检查异常是否在不需要回滚的列表中
        for (Class<? extends Throwable> noRollbackClass : noRollbackFor) {
            if (noRollbackClass.isInstance(ex)) {
                return false;
            }
        }
        
        // 如果指定了需要回滚的异常，检查异常是否在需要回滚的列表中
        if (!rollbackFor.isEmpty()) {
            for (Class<? extends Throwable> rollbackClass : rollbackFor) {
                if (rollbackClass.isInstance(ex)) {
                    return true;
                }
            }
            return false;
        }
        
        // 默认情况下，运行时异常和Error需要回滚，检查异常不需要回滚
        return ex instanceof RuntimeException || ex instanceof Error;
    }
}