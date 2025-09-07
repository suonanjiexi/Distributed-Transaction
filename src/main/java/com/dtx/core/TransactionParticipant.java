package com.dtx.core;

/**
 * 分布式事务参与者接口
 * 所有参与分布式事务的资源都需要实现此接口
 */
public interface TransactionParticipant {

    /**
     * 获取参与者ID
     *
     * @return 参与者唯一标识
     */
    String getParticipantId();

    /**
     * 获取资源URL
     *
     * @return 资源URL
     */
    String getResourceUrl();

    /**
     * 准备阶段（用于2PC和3PC）
     * 在此阶段，参与者需要锁定资源并确认是否可以提交事务
     *
     * @param context 事务上下文
     * @return 是否准备成功
     */
    boolean prepare(TransactionContext context);

    /**
     * 提交阶段
     * 在此阶段，参与者需要确认提交事务
     *
     * @param context 事务上下文
     * @return 是否提交成功
     */
    boolean commit(TransactionContext context);

    /**
     * 回滚阶段
     * 在此阶段，参与者需要回滚事务
     *
     * @param context 事务上下文
     * @return 是否回滚成功
     */
    boolean rollback(TransactionContext context);

    /**
     * 预提交阶段（用于3PC）
     * 在此阶段，参与者需要准备提交事务，但尚未实际提交
     *
     * @param context 事务上下文
     * @return 是否预提交成功
     */
    default boolean preCommit(TransactionContext context) {
        return true;
    }

    /**
     * 检查事务状态
     * 用于查询当前参与者的事务状态
     *
     * @param transactionId 事务ID
     * @return 事务状态
     */
    default TransactionStatus getStatus(String transactionId) {
        return TransactionStatus.UNKNOWN;
    }

    /**
     * 超时处理
     * 当事务超时时的处理逻辑
     *
     * @param context 事务上下文
     */
    default void onTimeout(TransactionContext context) {
        rollback(context);
    }
}