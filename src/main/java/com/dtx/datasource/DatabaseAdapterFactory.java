package com.dtx.datasource;

import com.dtx.spring.DistributedTransactionProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;

/**
 * 数据库适配器工厂，用于创建适当的数据库适配器
 */
public class DatabaseAdapterFactory {

    private static final Logger log = LoggerFactory.getLogger(DatabaseAdapterFactory.class);

    /**
     * 创建数据库适配器
     * @param dataSource 数据源
     * @param properties 配置属性
     * @return 数据库适配器
     */
    public static DatabaseAdapter createDatabaseAdapter(DataSource dataSource, DistributedTransactionProperties properties) {
        String dbType = properties.getDatabase().getType().toLowerCase();
        String tablePrefix = properties.getDatabase().getTablePrefix();
        
        DatabaseAdapter adapter;
        
        switch (dbType) {
            case "mysql":
                MySqlDatabaseAdapter mysqlAdapter = new MySqlDatabaseAdapter();
                mysqlAdapter.setTablePrefix(tablePrefix);
                adapter = mysqlAdapter;
                break;
                
            case "postgresql":
            case "postgres":
                PostgreSqlDatabaseAdapter pgsqlAdapter = new PostgreSqlDatabaseAdapter();
                pgsqlAdapter.setTablePrefix(tablePrefix);
                adapter = pgsqlAdapter;
                break;
                
            default:
                log.warn("Unsupported database type: {}, falling back to MySQL adapter", dbType);
                MySqlDatabaseAdapter defaultAdapter = new MySqlDatabaseAdapter();
                defaultAdapter.setTablePrefix(tablePrefix);
                adapter = defaultAdapter;
        }
        
        // 初始化适配器
        adapter.init(dataSource);
        
        // 如果配置了自动创建表，确保事务表存在
        if (properties.getDatabase().isAutoCreateTable()) {
            adapter.createTransactionTableIfNotExists();
        }
        
        log.info("Created database adapter for type: {}", adapter.getDatabaseType());
        return adapter;
    }
    
    /**
     * 使用默认配置创建数据库适配器
     * @param dataSource 数据源
     * @return 数据库适配器
     */
    public static DatabaseAdapter getAdapter(DataSource dataSource) {
        // 默认使用MySQL适配器
        MySqlDatabaseAdapter adapter = new MySqlDatabaseAdapter();
        adapter.setTablePrefix("dtx_");
        adapter.init(dataSource);
        return adapter;
    }
}