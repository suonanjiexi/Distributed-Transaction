package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;

import java.util.List;

/**
 * 分布式事务管理器接口
 * 负责协调和管理分布式事务的生命周期
 */
public interface TransactionManager {

    /**
     * 开始一个新的分布式事务
     *
     * @param protocol 事务协议类型
     * @param timeout  超时时间（毫秒）
     * @return 事务上下文
     */
    TransactionContext begin(TransactionProtocol protocol, long timeout);

    /**
     * 提交事务
     *
     * @param transactionId 事务ID
     * @return 是否提交成功
     */
    boolean commit(String transactionId);

    /**
     * 回滚事务
     *
     * @param transactionId 事务ID
     * @return 是否回滚成功
     */
    boolean rollback(String transactionId);

    /**
     * 注册事务参与者
     *
     * @param transactionId 事务ID
     * @param participant   事务参与者
     * @return 是否注册成功
     */
    boolean registerParticipant(String transactionId, TransactionParticipant participant);

    /**
     * 获取事务状态
     *
     * @param transactionId 事务ID
     * @return 事务状态
     */
    TransactionStatus getTransactionStatus(String transactionId);

    /**
     * 获取事务上下文
     *
     * @param transactionId 事务ID
     * @return 事务上下文
     */
    TransactionContext getTransactionContext(String transactionId);

    /**
     * 获取当前活动的事务上下文
     *
     * @return 当前事务上下文，如果不存在则返回null
     */
    TransactionContext getCurrentTransaction();

    /**
     * 获取所有活动的事务
     *
     * @return 活动事务列表
     */
    List<TransactionContext> getAllActiveTransactions();

    /**
     * 清理超时的事务
     *
     * @return 清理的事务数量
     */
    int cleanupTimeoutTransactions();

    /**
     * 恢复中断的事务（系统重启后）
     *
     * @return 恢复的事务数量
     */
    int recoverTransactions();
}