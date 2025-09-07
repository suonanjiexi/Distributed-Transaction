package com.dtx.core;

import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.io.Serializable;
import java.util.Date;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

/**
 * 分布式事务上下文
 * 用于在事务执行过程中传递事务相关信息
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TransactionContext implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 事务ID，全局唯一
     */
    private String transactionId;

    /**
     * 父事务ID，用于嵌套事务
     */
    private String parentId;

    /**
     * 事务协议类型
     */
    private TransactionProtocol protocol;

    /**
     * 事务状态
     */
    private TransactionStatus status;

    /**
     * 事务开始时间
     */
    private Date startTime;

    /**
     * 事务超时时间（毫秒）
     */
    private long timeout;

    /**
     * 事务参与者列表
     */
    private Map<String, String> participants;

    /**
     * 事务附加属性
     */
    private Map<String, Object> attributes;

    /**
     * 创建新的事务上下文
     *
     * @param protocol 事务协议类型
     * @param timeout  超时时间（毫秒）
     * @return 事务上下文实例
     */
    public static TransactionContext create(TransactionProtocol protocol, long timeout) {
        String txId = UUID.randomUUID().toString().replace("-", "");
        return TransactionContext.builder()
                .transactionId(txId)
                .protocol(protocol)
                .status(TransactionStatus.INIT)
                .startTime(new Date())
                .timeout(timeout)
                .participants(new HashMap<>())
                .attributes(new HashMap<>())
                .build();
    }

    /**
     * 创建子事务上下文
     *
     * @param parent 父事务上下文
     * @return 子事务上下文实例
     */
    public static TransactionContext createChild(TransactionContext parent) {
        String txId = UUID.randomUUID().toString().replace("-", "");
        return TransactionContext.builder()
                .transactionId(txId)
                .parentId(parent.getTransactionId())
                .protocol(parent.getProtocol())
                .status(TransactionStatus.INIT)
                .startTime(new Date())
                .timeout(parent.getTimeout())
                .participants(new HashMap<>())
                .attributes(new HashMap<>())
                .build();
    }

    /**
     * 添加事务参与者
     *
     * @param participantId 参与者ID
     * @param resourceUrl   资源URL
     */
    public void addParticipant(String participantId, String resourceUrl) {
        if (participants == null) {
            participants = new HashMap<>();
        }
        participants.put(participantId, resourceUrl);
    }

    /**
     * 设置事务属性
     *
     * @param key   属性键
     * @param value 属性值
     */
    public void setAttribute(String key, Object value) {
        if (attributes == null) {
            attributes = new HashMap<>();
        }
        attributes.put(key, value);
    }

    /**
     * 获取事务属性
     *
     * @param key 属性键
     * @return 属性值
     */
    public Object getAttribute(String key) {
        return attributes != null ? attributes.get(key) : null;
    }

    /**
     * 检查事务是否超时
     *
     * @return 是否超时
     */
    public boolean isTimeout() {
        if (timeout <= 0) {
            return false;
        }
        long elapsed = System.currentTimeMillis() - startTime.getTime();
        return elapsed > timeout;
    }
}