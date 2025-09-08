package com.dtx.spring;

import com.dtx.core.DefaultTransactionManager;
import com.dtx.core.TransactionManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 分布式事务自动配置类
 */
@Configuration
@EnableConfigurationProperties(DistributedTransactionProperties.class)
@Import({DistributedTransactionAspect.class})
public class DistributedTransactionAutoConfiguration {

    /**
     * 配置事务管理器
     */
    @Bean
    @ConditionalOnMissingBean
    public TransactionManager transactionManager(DistributedTransactionProperties properties) {
        return new DefaultTransactionManager(
                properties.getTimeoutCheckInterval(),
                properties.getRecoveryInterval());
    }

    /**
     * 配置事务拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    public DistributedTransactionInterceptor distributedTransactionInterceptor(
            TransactionManager transactionManager) {
        // 手动创建对象以避免构造函数问题
        return new DistributedTransactionInterceptor(transactionManager);
    }
}