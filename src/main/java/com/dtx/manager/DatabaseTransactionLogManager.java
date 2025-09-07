package com.dtx.manager;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.datasource.DatabaseAdapter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于数据库的事务日志管理器实现
 */
@Component
public class DatabaseTransactionLogManager implements TransactionLogManager {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseTransactionLogManager.class);

    @Autowired
    private DatabaseAdapter databaseAdapter;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean logTransactionBegin(TransactionContext context) {
        if (context == null) {
            return false;
        }

        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "INSERT INTO " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "(transaction_id, name, protocol, status, start_time, timeout, read_only, participants, attributes) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {

            stmt.setString(1, context.getTransactionId());
            stmt.setString(2, context.getName());
            stmt.setString(3, context.getProtocol().name());
            stmt.setString(4, context.getStatus().name());
            stmt.setTimestamp(5, new Timestamp(context.getStartTime()));
            stmt.setLong(6, context.getTimeout());
            stmt.setBoolean(7, context.isReadOnly());
            stmt.setString(8, serializeParticipants(context.getParticipants()));
            stmt.setString(9, serializeAttributes(context.getAttributes()));

            int rows = stmt.executeUpdate();
            return rows > 0;

        } catch (SQLException e) {
            logger.error("Error logging transaction begin: {}", context.getTransactionId(), e);
            return false;
        }
    }

    @Override
    public boolean logTransactionStatusChange(TransactionContext context) {
        if (context == null) {
            return false;
        }

        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "UPDATE " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "SET status = ?, participants = ?, attributes = ? " +
                     "WHERE transaction_id = ?")) {

            stmt.setString(1, context.getStatus().name());
            stmt.setString(2, serializeParticipants(context.getParticipants()));
            stmt.setString(3, serializeAttributes(context.getAttributes()));
            stmt.setString(4, context.getTransactionId());

            int rows = stmt.executeUpdate();
            return rows > 0;

        } catch (SQLException e) {
            logger.error("Error logging transaction status change: {}", context.getTransactionId(), e);
            return false;
        }
    }

    @Override
    public boolean logTransactionEnd(TransactionContext context) {
        if (context == null) {
            return false;
        }

        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "UPDATE " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "SET status = ?, end_time = ?, participants = ?, attributes = ? " +
                     "WHERE transaction_id = ?")) {

            stmt.setString(1, context.getStatus().name());
            stmt.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
            stmt.setString(3, serializeParticipants(context.getParticipants()));
            stmt.setString(4, serializeAttributes(context.getAttributes()));
            stmt.setString(5, context.getTransactionId());

            int rows = stmt.executeUpdate();
            return rows > 0;

        } catch (SQLException e) {
            logger.error("Error logging transaction end: {}", context.getTransactionId(), e);
            return false;
        }
    }

    @Override
    public TransactionContext getTransactionContext(String transactionId) {
        if (transactionId == null || transactionId.isEmpty()) {
            return null;
        }

        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "SELECT * FROM " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "WHERE transaction_id = ?")) {

            stmt.setString(1, transactionId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return buildTransactionContext(rs);
                }
            }

        } catch (SQLException e) {
            logger.error("Error retrieving transaction context: {}", transactionId, e);
        }

        return null;
    }

    @Override
    public List<TransactionContext> getUnfinishedTransactions() {
        List<TransactionContext> unfinishedTransactions = new ArrayList<>();

        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "SELECT * FROM " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "WHERE status NOT IN (?, ?) AND start_time > ?")) {

            // 查询未完成的事务（非COMMITTED和ROLLED_BACK状态）
            stmt.setString(1, TransactionStatus.COMMITTED.name());
            stmt.setString(2, TransactionStatus.ROLLED_BACK.name());
            
            // 只恢复最近24小时内的未完成事务
            long oneDayAgo = System.currentTimeMillis() - (24 * 60 * 60 * 1000);
            stmt.setTimestamp(3, new Timestamp(oneDayAgo));

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    TransactionContext context = buildTransactionContext(rs);
                    unfinishedTransactions.add(context);
                }
            }

        } catch (SQLException e) {
            logger.error("Error retrieving unfinished transactions", e);
        }

        return unfinishedTransactions;
    }

    @Override
    public int cleanupTransactionLogs(long beforeTime) {
        try (Connection conn = databaseAdapter.getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                     "DELETE FROM " + databaseAdapter.getTablePrefix() + "transaction_log " +
                     "WHERE (status = ? OR status = ?) AND start_time < ?")) {

            // 只清理已完成的事务（COMMITTED或ROLLED_BACK状态）
            stmt.setString(1, TransactionStatus.COMMITTED.name());
            stmt.setString(2, TransactionStatus.ROLLED_BACK.name());
            stmt.setTimestamp(3, new Timestamp(beforeTime));

            int rows = stmt.executeUpdate();
            logger.info("Cleaned up {} transaction logs before {}", rows, new Timestamp(beforeTime));
            return rows;

        } catch (SQLException e) {
            logger.error("Error cleaning up transaction logs", e);
            return 0;
        }
    }

    /**
     * 从ResultSet构建事务上下文
     *
     * @param rs ResultSet
     * @return 事务上下文
     * @throws SQLException SQL异常
     */
    private TransactionContext buildTransactionContext(ResultSet rs) throws SQLException {
        TransactionContext context = new TransactionContext();
        context.setTransactionId(rs.getString("transaction_id"));
        context.setName(rs.getString("name"));
        context.setProtocol(TransactionProtocol.valueOf(rs.getString("protocol")));
        context.setStatus(TransactionStatus.valueOf(rs.getString("status")));
        context.setStartTime(rs.getTimestamp("start_time").getTime());
        context.setTimeout(rs.getLong("timeout"));
        context.setReadOnly(rs.getBoolean("read_only"));

        Timestamp endTime = rs.getTimestamp("end_time");
        if (endTime != null) {
            context.setEndTime(endTime.getTime());
        }

        // 反序列化参与者信息
        String participantsJson = rs.getString("participants");
        if (participantsJson != null && !participantsJson.isEmpty()) {
            try {
                Map<String, String> participants = objectMapper.readValue(participantsJson, 
                        objectMapper.getTypeFactory().constructMapType(HashMap.class, String.class, String.class));
                for (Map.Entry<String, String> entry : participants.entrySet()) {
                    context.addParticipant(entry.getKey(), entry.getValue());
                }
            } catch (JsonProcessingException e) {
                logger.error("Error deserializing participants for transaction: {}", context.getTransactionId(), e);
            }
        }

        // 反序列化属性信息
        String attributesJson = rs.getString("attributes");
        if (attributesJson != null && !attributesJson.isEmpty()) {
            try {
                Map<String, String> attributes = objectMapper.readValue(attributesJson, 
                        objectMapper.getTypeFactory().constructMapType(HashMap.class, String.class, String.class));
                context.setAttributes(attributes);
            } catch (JsonProcessingException e) {
                logger.error("Error deserializing attributes for transaction: {}", context.getTransactionId(), e);
            }
        }

        return context;
    }

    /**
     * 序列化参与者信息为JSON
     *
     * @param participants 参与者信息
     * @return JSON字符串
     */
    private String serializeParticipants(Map<String, String> participants) {
        if (participants == null || participants.isEmpty()) {
            return "{}";
        }

        try {
            return objectMapper.writeValueAsString(participants);
        } catch (JsonProcessingException e) {
            logger.error("Error serializing participants", e);
            return "{}";
        }
    }

    /**
     * 序列化属性信息为JSON
     *
     * @param attributes 属性信息
     * @return JSON字符串
     */
    private String serializeAttributes(Map<String, String> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return "{}";
        }

        try {
            return objectMapper.writeValueAsString(attributes);
        } catch (JsonProcessingException e) {
            logger.error("Error serializing attributes", e);
            return "{}";
        }
    }
}