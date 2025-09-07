package com.dtx.protocol.tcc;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;

/**
 * TCC模式事务参与者接口
 * 实现Try-Confirm-Cancel模式的参与者需要实现此接口
 */
public interface TccParticipant extends TransactionParticipant {

    /**
     * Try阶段
     * 尝试执行业务操作，完成所有业务检查，预留必要的业务资源
     *
     * @param context 事务上下文
     * @return 是否Try成功
     */
    boolean tryPhase(TransactionContext context);

    /**
     * Confirm阶段
     * 确认执行业务操作，不做任何业务检查，直接使用Try阶段预留的业务资源
     * 只要Try成功，Confirm必须能成功
     *
     * @param context 事务上下文
     * @return 是否Confirm成功
     */
    boolean confirmPhase(TransactionContext context);

    /**
     * Cancel阶段
     * 取消执行业务操作，释放Try阶段预留的业务资源
     * 只要Try成功，Cancel必须能成功
     *
     * @param context 事务上下文
     * @return 是否Cancel成功
     */
    boolean cancelPhase(TransactionContext context);

    /**
     * 实现TransactionParticipant接口的prepare方法
     * 在TCC模式中，prepare对应Try阶段
     *
     * @param context 事务上下文
     * @return 是否准备成功
     */
    @Override
    default boolean prepare(TransactionContext context) {
        return tryPhase(context);
    }

    /**
     * 实现TransactionParticipant接口的commit方法
     * 在TCC模式中，commit对应Confirm阶段
     *
     * @param context 事务上下文
     * @return 是否提交成功
     */
    @Override
    default boolean commit(TransactionContext context) {
        return confirmPhase(context);
    }

    /**
     * 实现TransactionParticipant接口的rollback方法
     * 在TCC模式中，rollback对应Cancel阶段
     *
     * @param context 事务上下文
     * @return 是否回滚成功
     */
    @Override
    default boolean rollback(TransactionContext context) {
        return cancelPhase(context);
    }
}