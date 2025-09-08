package com.dtx.exception;

/**
 * 分布式事务异常
 * 用于处理分布式事务过程中的异常情况
 */
public class TransactionException extends RuntimeException {
    
    private static final long serialVersionUID = 1L;
    
    /**
     * 异常错误码
     */
    private String errorCode;
    
    /**
     * 构造函数
     */
    public TransactionException() {
        super();
    }
    
    /**
     * 构造函数
     *
     * @param message 异常信息
     */
    public TransactionException(String message) {
        super(message);
    }
    
    /**
     * 构造函数
     *
     * @param message 异常信息
     * @param cause 异常原因
     */
    public TransactionException(String message, Throwable cause) {
        super(message, cause);
    }
    
    /**
     * 构造函数
     *
     * @param cause 异常原因
     */
    public TransactionException(Throwable cause) {
        super(cause);
    }
    
    /**
     * 构造函数
     *
     * @param errorCode 错误码
     * @param message 异常信息
     */
    public TransactionException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
    
    /**
     * 构造函数
     *
     * @param errorCode 错误码
     * @param message 异常信息
     * @param cause 异常原因
     */
    public TransactionException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
    
    /**
     * 获取错误码
     *
     * @return 错误码
     */
    public String getErrorCode() {
        return errorCode;
    }
    
    /**
     * 设置错误码
     *
     * @param errorCode 错误码
     */
    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }
}