package com.dtx.spring;

import com.dtx.annotation.DistributedTransaction;
import com.dtx.interceptor.TransactionInterceptor;

import org.aopalliance.aop.Advice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.core.annotation.AnnotationUtils;

import java.lang.reflect.Method;

/**
 * 事务切面
 * 用于拦截带有@DistributedTransaction注解的方法
 */
public class TransactionAdvisor extends AbstractPointcutAdvisor {

    private static final long serialVersionUID = 1L;

    private final StaticMethodMatcherPointcut pointcut = new StaticMethodMatcherPointcut() {
        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            // 检查方法上是否有@DistributedTransaction注解
            DistributedTransaction annotation = AnnotationUtils.findAnnotation(method, DistributedTransaction.class);
            if (annotation != null) {
                return true;
            }

            // 检查类上是否有@DistributedTransaction注解
            annotation = AnnotationUtils.findAnnotation(targetClass, DistributedTransaction.class);
            return annotation != null;
        }
    };

    private final TransactionInterceptor interceptor;

    public TransactionAdvisor(TransactionInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public Pointcut getPointcut() {
        return this.pointcut;
    }

    @Override
    public Advice getAdvice() {
        return this.interceptor;
    }
}