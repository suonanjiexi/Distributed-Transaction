package com.dtx.datasource;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionStatus;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

/**
 * 数据库适配器接口，用于支持不同数据库的事务操作
 */
public interface DatabaseAdapter {

    /**
     * 初始化适配器
     * @param dataSource 数据源
     */
    void init(DataSource dataSource);

    /**
     * 获取数据库连接
     * @param transactionId 事务ID
     * @return 数据库连接
     */
    Connection getConnection(String transactionId);

    /**
     * 准备事务
     * @param context 事务上下文
     * @return 是否成功
     */
    boolean prepare(TransactionContext context);

    /**
     * 提交事务
     * @param context 事务上下文
     * @return 是否成功
     */
    boolean commit(TransactionContext context);

    /**
     * 回滚事务
     * @param context 事务上下文
     * @return 是否成功
     */
    boolean rollback(TransactionContext context);

    /**
     * 获取事务状态
     * @param transactionId 事务ID
     * @return 事务状态
     */
    TransactionStatus getTransactionStatus(String transactionId);

    /**
     * 保存事务日志
     * @param context 事务上下文
     * @param status 事务状态
     * @return 是否成功
     */
    boolean saveTransactionLog(TransactionContext context, TransactionStatus status);

    /**
     * 获取未完成的事务列表
     * @return 未完成的事务ID列表
     */
    List<String> getUnfinishedTransactions();

    /**
     * 清理已完成的事务日志
     * @param beforeTime 清理该时间之前的事务日志
     * @return 清理的记录数
     */
    int cleanupTransactionLogs(long beforeTime);

    /**
     * 创建事务表（如果不存在）
     * @return 是否成功
     */
    boolean createTransactionTableIfNotExists();

    /**
     * 是否支持XA事务
     * @return 是否支持
     */
    boolean supportsXA();

    /**
     * 是否支持保存点
     *
     * @return 是否支持
     */
    boolean supportsSavepoints();

    /**
     * 是否支持分布式事务
     *
     * @return 是否支持
     */
    boolean supportsDistributedTransactions();

    /**
     * 获取数据库类型
     * @return 数据库类型
     */
    String getDatabaseType();
}