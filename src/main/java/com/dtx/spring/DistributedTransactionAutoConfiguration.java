package com.dtx.spring;

import com.dtx.core.DefaultTransactionManager;
import com.dtx.core.TransactionManager;
import com.dtx.manager.DatabaseTransactionLogManager;
import com.dtx.manager.TransactionLogManager;
import com.dtx.monitor.TransactionMonitor;
import com.dtx.monitor.EnhancedTransactionMonitor;
import com.dtx.recovery.TransactionRecoveryService;
import com.dtx.audit.TransactionAuditLogger;
import com.dtx.datasource.DatabaseAdapterFactory;
import com.dtx.datasource.DatabaseAdapter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;

/**
 * 分布式事务自动配置类
 */
@Configuration
@EnableConfigurationProperties(DistributedTransactionProperties.class)
@ConditionalOnProperty(prefix = "dtx", name = "enabled", havingValue = "true", matchIfMissing = true)
@Import({DistributedTransactionAspect.class})
public class DistributedTransactionAutoConfiguration {

    /**
     * 配置事务管理器
     */
    @Bean
    @ConditionalOnMissingBean
    public TransactionManager transactionManager(
            DistributedTransactionProperties properties,
            TransactionLogManager logManager) {
        DefaultTransactionManager manager = new DefaultTransactionManager(
                properties.getTimeoutCheckInterval(),
                properties.getRecoveryInterval());
        return manager;
    }
    
    /**
     * 配置事务日志管理器
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "dtx", name = "enable-transaction-log", havingValue = "true", matchIfMissing = true)
    public TransactionLogManager transactionLogManager(
            DistributedTransactionProperties properties,
            DataSource dataSource) {
        return new DatabaseTransactionLogManager(dataSource);
    }
    
    /**
     * 配置数据库适配器
     */
    @Bean
    @ConditionalOnMissingBean
    public DatabaseAdapter databaseAdapter(
            DistributedTransactionProperties properties,
            DataSource dataSource) {
        return DatabaseAdapterFactory.getAdapter(dataSource);
    }
    
    /**
     * 配置事务监控器
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "dtx", name = "enable-enhanced-monitor", havingValue = "true", matchIfMissing = true)
    public EnhancedTransactionMonitor enhancedTransactionMonitor() {
        return new EnhancedTransactionMonitor();
    }
    
    /**
     * 配置基础事务监控器（当不启用增强监控时）
     */
    @Bean
    @ConditionalOnMissingBean(EnhancedTransactionMonitor.class)
    public TransactionMonitor transactionMonitor() {
        return TransactionMonitor.getInstance();
    }
    
    /**
     * 配置事务恢复服务
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "dtx", name = "enable-recovery", havingValue = "true", matchIfMissing = true)
    public TransactionRecoveryService transactionRecoveryService(
            TransactionManager transactionManager,
            TransactionLogManager logManager,
            TransactionMonitor monitor,
            DistributedTransactionProperties properties) {
        
        TransactionRecoveryService service = new TransactionRecoveryService(
                transactionManager, logManager, monitor);
        
        // 配置恢复参数
        service.setRecoveryIntervalSeconds(properties.getRecoveryInterval() / 1000);
        service.setMaxRecoveryRetries(properties.getMaxRetries());
        
        return service;
    }
    
    /**
     * 配置事务审计日志
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "dtx", name = "enable-audit", havingValue = "true", matchIfMissing = false)
    public TransactionAuditLogger transactionAuditLogger(DataSource dataSource) {
        return new TransactionAuditLogger(dataSource);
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
    
    /**
     * 配置事务切面
     */
    @Bean
    @ConditionalOnMissingBean
    public DistributedTransactionAspect distributedTransactionAspect(
            TransactionManager transactionManager,
            TransactionMonitor monitor) {
        return new DistributedTransactionAspect(transactionManager, monitor);
    }
}