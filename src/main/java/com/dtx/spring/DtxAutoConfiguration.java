package com.dtx.spring;

import com.dtx.core.DefaultTransactionManager;
import com.dtx.core.TransactionManager;
import com.dtx.interceptor.TccTransactionInterceptor;
import com.dtx.interceptor.TransactionInterceptor;

import org.springframework.aop.framework.autoproxy.DefaultAdvisorAutoProxyCreator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 分布式事务自动配置类
 * 实现与Spring Boot的集成
 */
@Configuration
@EnableConfigurationProperties(DtxProperties.class)
@ConditionalOnProperty(prefix = "dtx", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DtxAutoConfiguration {

    /**
     * 配置事务管理器
     */
    @Bean
    @ConditionalOnMissingBean
    public TransactionManager transactionManager() {
        return new DefaultTransactionManager();
    }

    /**
     * 配置事务拦截器
     */
    @Bean
    public TransactionInterceptor transactionInterceptor(TransactionManager transactionManager) {
        return new TransactionInterceptor(transactionManager);
    }

    /**
     * 配置TCC事务拦截器
     */
    @Bean
    public TccTransactionInterceptor tccTransactionInterceptor(TransactionManager transactionManager) {
        return new TccTransactionInterceptor(transactionManager);
    }

    /**
     * 配置事务切面
     */
    @Bean
    public TransactionAdvisor transactionAdvisor(TransactionInterceptor transactionInterceptor) {
        return new TransactionAdvisor(transactionInterceptor);
    }

    /**
     * 配置TCC事务切面
     */
    @Bean
    public TccTransactionAdvisor tccTransactionAdvisor(TccTransactionInterceptor tccTransactionInterceptor) {
        return new TccTransactionAdvisor(tccTransactionInterceptor);
    }

    /**
     * 配置自动代理创建器
     */
    @Bean
    @ConditionalOnMissingBean
    public DefaultAdvisorAutoProxyCreator defaultAdvisorAutoProxyCreator() {
        DefaultAdvisorAutoProxyCreator creator = new DefaultAdvisorAutoProxyCreator();
        creator.setProxyTargetClass(true);
        return creator;
    }

    /**
     * 配置事务同步管理器
     */
    @Bean
    public TransactionSynchronizationManager transactionSynchronizationManager(
            @Qualifier("transactionManager") TransactionManager transactionManager) {
        return new TransactionSynchronizationManager(transactionManager);
    }
}