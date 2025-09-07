package com.dtx.exception;

/**
 * 分布式事务异常
 * 用于表示分布式事务执行过程中的异常情况
 */
public class DistributedTransactionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * 事务ID
     */
    private final String transactionId;

    /**
     * 错误码
     */
    private final String errorCode;

    /**
     * 构造函数
     *
     * @param message 异常信息
     */
    public DistributedTransactionException(String message) {
        super(message);
        this.transactionId = null;
        this.errorCode = "UNKNOWN";
    }

    /**
     * 构造函数
     *
     * @param message 异常信息
     * @param cause   原始异常
     */
    public DistributedTransactionException(String message, Throwable cause) {
        super(message, cause);
        this.transactionId = null;
        this.errorCode = "UNKNOWN";
    }

    /**
     * 构造函数
     *
     * @param message       异常信息
     * @param transactionId 事务ID
     */
    public DistributedTransactionException(String message, String transactionId) {
        super(message);
        this.transactionId = transactionId;
        this.errorCode = "UNKNOWN";
    }

    /**
     * 构造函数
     *
     * @param message       异常信息
     * @param transactionId 事务ID
     * @param errorCode     错误码
     */
    public DistributedTransactionException(String message, String transactionId, String errorCode) {
        super(message);
        this.transactionId = transactionId;
        this.errorCode = errorCode;
    }

    /**
     * 构造函数
     *
     * @param message       异常信息
     * @param cause         原始异常
     * @param transactionId 事务ID
     * @param errorCode     错误码
     */
    public DistributedTransactionException(String message, Throwable cause, String transactionId, String errorCode) {
        super(message, cause);
        this.transactionId = transactionId;
        this.errorCode = errorCode;
    }

    /**
     * 获取事务ID
     *
     * @return 事务ID
     */
    public String getTransactionId() {
        return transactionId;
    }

    /**
     * 获取错误码
     *
     * @return 错误码
     */
    public String getErrorCode() {
        return errorCode;
    }
}