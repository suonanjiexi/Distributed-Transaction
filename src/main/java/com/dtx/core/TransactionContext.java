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
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;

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
    @Builder.Default
    private Map<String, String> participants = new HashMap<>();
    
    /**
     * 事务参与者对象列表
     */
    @Builder.Default
    private List<TransactionParticipant> participantList = new CopyOnWriteArrayList<>();

    /**
     * 事务附加属性
     */
    @Builder.Default
    private Map<String, Object> attributes = new HashMap<>();

    /**
     * 创建新的事务上下文
     *
     * @param protocol 事务协议类型
     * @param timeout  超时时间（毫秒）
     * @return 事务上下文实例
     */
    public static TransactionContext create(TransactionProtocol protocol, long timeout) {
        String txId = UUID.randomUUID().toString().replace("-", "");
        TransactionContext context = new TransactionContext();
        context.transactionId = txId;
        context.protocol = protocol;
        context.status = TransactionStatus.INIT;
        context.startTime = new Date();
        context.timeout = timeout;
        context.participants = new HashMap<>();
        context.participantList = new CopyOnWriteArrayList<>();
        context.attributes = new HashMap<>();
        return context;
    }

    /**
     * 创建子事务上下文
     *
     * @param parent 父事务上下文
     * @return 子事务上下文实例
     */
    public static TransactionContext createChild(TransactionContext parent) {
        String txId = UUID.randomUUID().toString().replace("-", "");
        TransactionContext context = new TransactionContext();
        context.transactionId = txId;
        context.parentId = parent.getTransactionId();
        context.protocol = parent.getProtocol();
        context.status = TransactionStatus.INIT;
        context.startTime = new Date();
        context.timeout = parent.getTimeout();
        context.participants = new HashMap<>();
        context.participantList = new CopyOnWriteArrayList<>();
        context.attributes = new HashMap<>();
        return context;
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
     * 设置事务ID
     *
     * @param transactionId 事务ID
     */
    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    /**
     * 设置事务状态
     *
     * @param status 事务状态
     */
    public void setStatus(TransactionStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("事务状态不能为空");
        }
        
        // 检查状态转换的合法性
        if (this.status != null && this.status.isTerminalState() && !status.isTerminalState()) {
            throw new IllegalStateException("无法从终态 " + this.status + " 转换到 " + status);
        }
        
        TransactionStatus oldStatus = this.status;
        this.status = status;
        
        // 记录状态变更时间
        setAttribute("statusChangeTime_" + status.name(), System.currentTimeMillis());
        setAttribute("previousStatus", oldStatus);
    }

    /**
     * 获取事务状态
     *
     * @return 事务状态
     */
    public TransactionStatus getStatus() {
        return status;
    }

    /**
     * 获取超时时间
     *
     * @return 超时时间
     */
    public long getTimeout() {
        return timeout;
    }

    /**
     * 获取事务协议
     *
     * @return 事务协议
     */
    public TransactionProtocol getProtocol() {
        return protocol;
    }

    /**
     * 添加事务参与者
     *
     * @param participantId 参与者ID
     * @param resourceUrl   资源URL
     */
    public void addParticipant(String participantId, String resourceUrl) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("参与者ID不能为空");
        }
        
        if (resourceUrl == null || resourceUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("资源URL不能为空");
        }
        
        if (participants == null) {
            participants = new HashMap<>();
        }
        
        if (participants.containsKey(participantId)) {
            throw new IllegalArgumentException("参与者ID已存在: " + participantId);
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
    
    /**
     * 注册事务参与者
     *
     * @param participant 事务参与者
     */
    public void registerParticipant(TransactionParticipant participant) {
        if (participantList == null) {
            participantList = new CopyOnWriteArrayList<>();
        }
        participantList.add(participant);
        addParticipant(participant.getParticipantId(), participant.getResourceUrl());
    }
    
    /**
     * 获取事务参与者列表
     *
     * @return 参与者列表
     */
    public List<TransactionParticipant> getParticipants() {
        return participantList != null ? participantList : new ArrayList<>();
    }
    
    /**
     * 移除事务参与者
     *
     * @param participantId 参与者ID
     */
    public void removeParticipant(String participantId) {
        if (participants != null) {
            participants.remove(participantId);
        }
        if (participantList != null) {
            participantList.removeIf(p -> p.getParticipantId().equals(participantId));
        }
    }
    /**
     * 添加事务参与者
     *
     * @param participantId 参与者ID
     * @param participant   参与者对象
     */
    public void addParticipant(String participantId, TransactionParticipant participant) {
        if (participants == null) {
            participants = new HashMap<>();
        }
        if (participantList == null) {
            participantList = new CopyOnWriteArrayList<>();
        }
        participants.put(participantId, participant.getResourceUrl());
        participantList.add(participant);
    }

    /**
     * 获取事务参与者列表
     *
     * @return 参与者列表
     */
    public List<TransactionParticipant> getParticipantList() {
        return participantList != null ? participantList : new ArrayList<>();
    }

    /**
     * 获取父事务ID
     *
     * @return 父事务ID
     */
    public String getParentTransactionId() {
        return parentId;
    }

    /**
     * 获取开始时间
     *
     * @return 开始时间
     */
    public Date getStartTime() {
        return startTime;
    }

    /**
     * 设置开始时间
     *
     * @param startTime 开始时间
     */
    public void setStartTime(Date startTime) {
        this.startTime = startTime;
    }
    /**
     * 设置父事务ID
     * 
     * @param parentTransactionId 父事务ID
     */
    public void setParentTransactionId(String parentTransactionId) {
        this.parentId = parentTransactionId;
    }

    /**
     * 设置事务协议
     *
     * @param protocol 事务协议
     */
    public void setProtocol(TransactionProtocol protocol) {
        this.protocol = protocol;
    }
    
    /**
     * 设置超时时间
     * 
     * @param timeout 超时时间
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    /**
     * 设置只读标志
     * 
     * @param readOnly 是否只读
     */
    public void setReadOnly(boolean readOnly) {
        setAttribute("readOnly", readOnly);
    }
    
    /**
     * 获取事务属性Map
     *
     * @return 事务属性Map
     */
    public Map<String, Object> getAttributes() {
        return attributes != null ? attributes : new HashMap<>();
    }
    
    /**
     * 设置事务名称
     *
     * @param transactionName 事务名称
     */
    public void setTransactionName(String transactionName) {
        setAttribute("transactionName", transactionName);
    }
    
    /**
     * 获取事务名称
     *
     * @return 事务名称
     */
    public String getTransactionName() {
        Object name = getAttribute("transactionName");
        return name != null ? name.toString() : null;
    }
    
    /**
     * 检查是否为只读事务
     *
     * @return true如果是只读事务
     */
    public boolean isReadOnly() {
        Object readOnly = getAttribute("readOnly");
        return readOnly instanceof Boolean && (Boolean) readOnly;
    }
    
    /**
     * 获取事务已执行时间（毫秒）
     *
     * @return 已执行时间
     */
    public long getElapsedTime() {
        return System.currentTimeMillis() - startTime.getTime();
    }
    
    /**
     * 获取事务剩余时间（毫秒）
     *
     * @return 剩余时间，如果已超时则返回0
     */
    public long getRemainingTime() {
        if (timeout <= 0) {
            return Long.MAX_VALUE; // 无超时限制
        }
        long remaining = timeout - getElapsedTime();
        return Math.max(0, remaining);
    }
    
    /**
     * 复制事务上下文（深拷贝）
     *
     * @return 新的事务上下文副本
     */
    public TransactionContext copy() {
        TransactionContext copy = new TransactionContext();
        copy.transactionId = this.transactionId;
        copy.parentId = this.parentId;
        copy.protocol = this.protocol;
        copy.status = this.status;
        copy.startTime = new Date(this.startTime.getTime());
        copy.timeout = this.timeout;
        copy.participants = new HashMap<>(this.participants);
        copy.participantList = new CopyOnWriteArrayList<>(this.participantList);
        copy.attributes = new HashMap<>(this.attributes);
        return copy;
    }
    
    /**
     * 验证事务上下文的有效性
     *
     * @throws IllegalStateException 如果上下文无效
     */
    public void validate() {
        if (transactionId == null || transactionId.trim().isEmpty()) {
            throw new IllegalStateException("事务ID不能为空");
        }
        
        if (protocol == null) {
            throw new IllegalStateException("事务协议不能为空");
        }
        
        if (status == null) {
            throw new IllegalStateException("事务状态不能为空");
        }
        
        if (startTime == null) {
            throw new IllegalStateException("事务开始时间不能为空");
        }
        
        if (timeout <= 0) {
            throw new IllegalStateException("事务超时时间必须大于0: " + timeout);
        }
    }
    
    /**
     * 获取事务的简要信息
     *
     * @return 简要信息字符串
     */
    public String getSummary() {
        return String.format("Transaction{id=%s, protocol=%s, status=%s, participants=%d, elapsed=%dms}",
                transactionId, protocol, status, 
                participants != null ? participants.size() : 0, 
                getElapsedTime());
    }
    
    @Override
    public String toString() {
        return getSummary();
    }

}