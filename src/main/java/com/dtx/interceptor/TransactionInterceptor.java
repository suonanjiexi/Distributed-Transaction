package com.dtx.interceptor;

import com.dtx.annotation.DistributedTransaction;
import com.dtx.annotation.Propagation;
import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionManager;
import com.dtx.core.TransactionProtocol;
import com.dtx.exception.TransactionException;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * 事务拦截器
 * 拦截带有@DistributedTransaction注解的方法，实现分布式事务的自动管理
 */
public class TransactionInterceptor implements MethodInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(TransactionInterceptor.class);

    private final TransactionManager transactionManager;

    public TransactionInterceptor(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method method = invocation.getMethod();
        DistributedTransaction txAnnotation = method.getAnnotation(DistributedTransaction.class);

        // 如果方法没有事务注解，直接执行
        if (txAnnotation == null) {
            return invocation.proceed();
        }

        // 获取事务属性
        String transactionName = txAnnotation.name();
        TransactionProtocol protocol = txAnnotation.protocol();
        long timeout = txAnnotation.timeout();
        Propagation propagation = txAnnotation.propagation();
        boolean readOnly = txAnnotation.readOnly();

        // 如果是只读事务，直接执行
        if (readOnly) {
            return invocation.proceed();
        }

        // 获取当前事务上下文
        TransactionContext currentContext = transactionManager.getCurrentTransaction();

        // 根据传播行为处理事务
        switch (propagation) {
            case REQUIRED:
                return handleRequired(invocation, currentContext, protocol, timeout, transactionName);
            case REQUIRES_NEW:
                return handleRequiresNew(invocation, protocol, timeout, transactionName);
            case SUPPORTS:
                return handleSupports(invocation, currentContext);
            case NOT_SUPPORTED:
                return handleNotSupported(invocation);
            case MANDATORY:
                return handleMandatory(invocation, currentContext);
            case NEVER:
                return handleNever(invocation, currentContext);
            case NESTED:
                return handleNested(invocation, currentContext, protocol, timeout, transactionName);
            default:
                throw new TransactionException("Unsupported propagation behavior: " + propagation);
        }
    }

    /**
     * 处理REQUIRED传播行为
     * 如果当前存在事务，则加入该事务；如果不存在事务，则创建一个新事务
     */
    private Object handleRequired(MethodInvocation invocation, TransactionContext currentContext,
                                 TransactionProtocol protocol, long timeout, String transactionName) throws Throwable {
        // 如果当前存在事务，则在当前事务中执行
        if (currentContext != null) {
            return invocation.proceed();
        }

        // 如果不存在事务，则创建新事务
        return executeWithNewTransaction(invocation, protocol, timeout, transactionName);
    }

    /**
     * 处理REQUIRES_NEW传播行为
     * 创建一个新事务，如果当前存在事务，则将其挂起
     */
    private Object handleRequiresNew(MethodInvocation invocation, TransactionProtocol protocol,
                                    long timeout, String transactionName) throws Throwable {
        // 挂起当前事务（如果存在）
        TransactionContext suspendedContext = transactionManager.suspend();

        try {
            // 创建新事务并执行
            return executeWithNewTransaction(invocation, protocol, timeout, transactionName);
        } finally {
            // 恢复之前挂起的事务（如果存在）
            if (suspendedContext != null) {
                transactionManager.resume(suspendedContext);
            }
        }
    }

    /**
     * 处理SUPPORTS传播行为
     * 如果当前存在事务，则加入该事务；如果不存在事务，则以非事务方式执行
     */
    private Object handleSupports(MethodInvocation invocation, TransactionContext currentContext) throws Throwable {
        // 无论是否存在事务，都直接执行
        return invocation.proceed();
    }

    /**
     * 处理NOT_SUPPORTED传播行为
     * 以非事务方式执行，如果当前存在事务，则将其挂起
     */
    private Object handleNotSupported(MethodInvocation invocation) throws Throwable {
        // 挂起当前事务（如果存在）
        TransactionContext suspendedContext = transactionManager.suspend();

        try {
            // 以非事务方式执行
            return invocation.proceed();
        } finally {
            // 恢复之前挂起的事务（如果存在）
            if (suspendedContext != null) {
                transactionManager.resume(suspendedContext);
            }
        }
    }

    /**
     * 处理MANDATORY传播行为
     * 如果当前存在事务，则加入该事务；如果不存在事务，则抛出异常
     */
    private Object handleMandatory(MethodInvocation invocation, TransactionContext currentContext) throws Throwable {
        // 如果不存在事务，则抛出异常
        if (currentContext == null) {
            throw new TransactionException("Transaction is mandatory but no active transaction found");
        }

        // 在当前事务中执行
        return invocation.proceed();
    }

    /**
     * 处理NEVER传播行为
     * 以非事务方式执行，如果当前存在事务，则抛出异常
     */
    private Object handleNever(MethodInvocation invocation, TransactionContext currentContext) throws Throwable {
        // 如果存在事务，则抛出异常
        if (currentContext != null) {
            throw new TransactionException("Transaction is not allowed for propagation NEVER");
        }

        // 以非事务方式执行
        return invocation.proceed();
    }

    /**
     * 处理NESTED传播行为
     * 如果当前存在事务，则创建一个嵌套事务；如果不存在事务，则创建一个新事务
     * 注意：当前实现简化为创建新事务，实际嵌套事务需要更复杂的实现
     */
    private Object handleNested(MethodInvocation invocation, TransactionContext currentContext,
                               TransactionProtocol protocol, long timeout, String transactionName) throws Throwable {
        // 如果当前不存在事务，则创建新事务
        if (currentContext == null) {
            return executeWithNewTransaction(invocation, protocol, timeout, transactionName);
        }

        // 创建嵌套事务
        // 注意：这里简化实现，实际嵌套事务需要更复杂的实现
        String parentTxId = currentContext.getTransactionId();
        TransactionContext nestedContext = transactionManager.begin(null, protocol, timeout);
        nestedContext.setParentTransactionId(parentTxId);

        try {
            // 在嵌套事务中执行
            Object result = invocation.proceed();
            // 提交嵌套事务
            transactionManager.commit(nestedContext);
            return result;
        } catch (Throwable e) {
            // 回滚嵌套事务
            transactionManager.rollback(nestedContext);
            throw e;
        }
    }

    /**
     * 在新事务中执行方法
     */
    private Object executeWithNewTransaction(MethodInvocation invocation, TransactionProtocol protocol,
                                            long timeout, String transactionName) throws Throwable {
        // 创建新事务
        TransactionContext context = transactionManager.begin(null, protocol, timeout);
        
        // 设置事务名称（如果有）
        if (transactionName != null && !transactionName.isEmpty()) {
            context.setTransactionName(transactionName);
        }

        try {
            // 在事务中执行方法
            Object result = invocation.proceed();
            // 提交事务
            transactionManager.commit(context);
            return result;
        } catch (Throwable e) {
            // 回滚事务
            logger.error("Transaction execution failed, rolling back", e);
            transactionManager.rollback(context);
            throw e;
        }
    }
}