package com.dtx.spring;

import com.dtx.annotation.TccTransaction;
import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionParticipant;
import com.dtx.exception.DistributedTransactionException;
import com.dtx.core.TransactionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Method;

/**
 * 分布式事务拦截器，主要用于处理TCC事务
 */
public class DistributedTransactionInterceptor implements MethodInterceptor {

    private static final Logger log = LoggerFactory.getLogger(DistributedTransactionInterceptor.class);

    private final TransactionManager transactionManager;
    
    /**
     * 构造函数
     * @param transactionManager 事务管理器
     */
    public DistributedTransactionInterceptor(TransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Method method = invocation.getMethod();
        TccTransaction tccAnnotation = method.getAnnotation(TccTransaction.class);
        
        // 如果没有TCC注解，直接执行方法
        if (tccAnnotation == null) {
            return invocation.proceed();
        }
        
        // 获取当前事务
        TransactionContext currentTransaction = transactionManager.getCurrentTransaction();
        if (currentTransaction == null) {
            log.warn("No active transaction found for TCC method: {}", method.getName());
            return invocation.proceed();
        }
        
        String currentTransactionId = currentTransaction.getTransactionId();
        
        // 创建TCC参与者
        TccParticipantImpl participant = createTccParticipant(invocation, tccAnnotation);
        
        // 注册参与者
        transactionManager.registerParticipant(currentTransaction, participant);
        
        // 执行Try方法
        return invocation.proceed();
    }
    
    /**
     * 创建TCC参与者
     */
    private TccParticipantImpl createTccParticipant(MethodInvocation invocation, TccTransaction tccAnnotation) {
        Method tryMethod = invocation.getMethod();
        Object target = invocation.getThis();
        Class<?> targetClass = AopProxyUtils.ultimateTargetClass(target);
        
        // 获取Confirm方法
        Method confirmMethod = findMethod(targetClass, tccAnnotation.confirmMethod(), tryMethod.getParameterTypes());
        if (confirmMethod == null) {
            throw new DistributedTransactionException(
                    "Confirm method not found: " + tccAnnotation.confirmMethod(),
                    null,
                    "METHOD_NOT_FOUND");
        }
        
        // 获取Cancel方法
        Method cancelMethod = findMethod(targetClass, tccAnnotation.cancelMethod(), tryMethod.getParameterTypes());
        if (cancelMethod == null) {
            throw new DistributedTransactionException(
                    "Cancel method not found: " + tccAnnotation.cancelMethod(),
                    null,
                    "METHOD_NOT_FOUND");
        }
        
        // 创建参与者ID
        String participantId = generateParticipantId(targetClass, tryMethod);
        
        // 创建TCC参与者
        return new TccParticipantImpl(
                participantId,
                target,
                tryMethod,
                confirmMethod,
                cancelMethod,
                invocation.getArguments(),
                tccAnnotation.maxRetries(),
                tccAnnotation.retryInterval());
    }
    
    /**
     * 查找方法
     */
    private Method findMethod(Class<?> targetClass, String methodName, Class<?>[] parameterTypes) {
        if (!StringUtils.hasText(methodName)) {
            return null;
        }
        
        try {
            return targetClass.getMethod(methodName, parameterTypes);
        } catch (NoSuchMethodException e) {
            log.error("Method not found: {} in class: {}", methodName, targetClass.getName());
            return null;
        }
    }
    
    /**
     * 生成参与者ID
     */
    private String generateParticipantId(Class<?> targetClass, Method method) {
        return targetClass.getName() + "." + method.getName();
    }
    
    /**
     * TCC参与者实现
     */
    @Slf4j
    private static class TccParticipantImpl implements TransactionParticipant {
        
        private final String participantId;
        private final Object target;
        private final Method tryMethod;
        private final Method confirmMethod;
        private final Method cancelMethod;
        private final Object[] args;
        private final int maxRetries;
        private final long retryInterval;
        
        public TccParticipantImpl(String participantId, Object target, Method tryMethod, 
                                  Method confirmMethod, Method cancelMethod, Object[] args,
                                  int maxRetries, long retryInterval) {
            this.participantId = participantId;
            this.target = target;
            this.tryMethod = tryMethod;
            this.confirmMethod = confirmMethod;
            this.cancelMethod = cancelMethod;
            this.args = args;
            this.maxRetries = maxRetries;
            this.retryInterval = retryInterval;
        }
        
        @Override
        public String getParticipantId() {
            return participantId;
        }
        
        @Override
        public String getResourceUrl() {
            return "tcc://" + participantId;
        }
        
        @Override
        public boolean prepare(TransactionContext context) {
            // Try阶段已经在拦截器中执行，这里返回true
            return true;
        }
        
        @Override
        public boolean commit(TransactionContext context) {
            log.debug("Executing confirm phase for participant: {}, transaction: {}", 
                    participantId, context.getTransactionId());
            
            for (int i = 0; i <= maxRetries; i++) {
                try {
                    confirmMethod.invoke(target, args);
                    return true;
                } catch (Exception e) {
                    log.error("Error executing confirm method for participant: {}, attempt: {}/{}", 
                            participantId, i + 1, maxRetries + 1, e);
                    
                    if (i < maxRetries) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                    }
                }
            }
            
            return false;
        }
        
        @Override
        public boolean rollback(TransactionContext context) {
            log.debug("Executing cancel phase for participant: {}, transaction: {}", 
                    participantId, context.getTransactionId());
            
            for (int i = 0; i <= maxRetries; i++) {
                try {
                    cancelMethod.invoke(target, args);
                    return true;
                } catch (Exception e) {
                    log.error("Error executing cancel method for participant: {}, attempt: {}/{}", 
                            participantId, i + 1, maxRetries + 1, e);
                    
                    if (i < maxRetries) {
                        try {
                            Thread.sleep(retryInterval);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                    }
                }
            }
            
            return false;
        }
    }
}