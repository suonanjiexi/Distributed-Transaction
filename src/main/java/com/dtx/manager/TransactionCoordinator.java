package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;

import java.util.List;

/**
 * 分布式事务协调器接口
 * 负责协调分布式事务的各个参与者，执行具体的事务协议
 */
public interface TransactionCoordinator {

    /**
     * 准备阶段
     * 协调所有参与者执行准备操作
     *
     * @param context     事务上下文
     * @param participants 事务参与者列表
     * @return 是否所有参与者都准备成功
     */
    boolean prepare(TransactionContext context, List<TransactionParticipant> participants);

    /**
     * 提交阶段
     * 协调所有参与者执行提交操作
     *
     * @param context     事务上下文
     * @param participants 事务参与者列表
     * @return 是否所有参与者都提交成功
     */
    boolean commit(TransactionContext context, List<TransactionParticipant> participants);

    /**
     * 回滚阶段
     * 协调所有参与者执行回滚操作
     *
     * @param context     事务上下文
     * @param participants 事务参与者列表
     * @return 是否所有参与者都回滚成功
     */
    boolean rollback(TransactionContext context, List<TransactionParticipant> participants);

    /**
     * 预提交阶段（用于3PC）
     * 协调所有参与者执行预提交操作
     *
     * @param context     事务上下文
     * @param participants 事务参与者列表
     * @return 是否所有参与者都预提交成功
     */
    default boolean preCommit(TransactionContext context, List<TransactionParticipant> participants) {
        return true;
    }

    /**
     * 检查事务状态
     * 查询所有参与者的事务状态
     *
     * @param transactionId 事务ID
     * @param participants  事务参与者列表
     * @return 综合的事务状态
     */
    boolean checkTransactionStatus(String transactionId, List<TransactionParticipant> participants);

    /**
     * 处理超时事务
     * 根据不同的协议和当前状态处理超时的事务
     *
     * @param context     事务上下文
     * @param participants 事务参与者列表
     */
    void handleTimeout(TransactionContext context, List<TransactionParticipant> participants);
}