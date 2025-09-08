package com.dtx.spring;

import com.dtx.annotation.TccTransaction;
import com.dtx.interceptor.TccTransactionInterceptor;

import org.aopalliance.aop.Advice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.core.annotation.AnnotationUtils;

import java.lang.reflect.Method;

/**
 * TCC事务切面
 * 用于拦截带有@TccTransaction注解的方法
 */
public class TccTransactionAdvisor extends AbstractPointcutAdvisor {

    private static final long serialVersionUID = 1L;

    private final StaticMethodMatcherPointcut pointcut = new StaticMethodMatcherPointcut() {
        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            // 检查方法上是否有@TccTransaction注解
            TccTransaction annotation = AnnotationUtils.findAnnotation(method, TccTransaction.class);
            return annotation != null;
        }
    };

    private final TccTransactionInterceptor interceptor;

    public TccTransactionAdvisor(TccTransactionInterceptor interceptor) {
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