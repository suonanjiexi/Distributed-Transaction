package com.dtx.test;

import com.dtx.core.*;
import com.dtx.coordinator.*;
import com.dtx.manager.DatabaseTransactionLogManager;
import com.dtx.monitor.TransactionMonitor;
import com.dtx.participant.DatabaseTransactionParticipant;
import com.dtx.datasource.MySqlDatabaseAdapter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 分布式事务框架综合测试
 */
public class DistributedTransactionFrameworkTest {
    
    @Mock
    private DataSource mockDataSource;
    
    @Mock
    private Connection mockConnection;
    
    private DefaultTransactionManager transactionManager;
    private TransactionMonitor monitor;
    
    @BeforeEach
    void setUp() throws SQLException {
        MockitoAnnotations.openMocks(this);
        
        // Mock数据库连接
        when(mockDataSource.getConnection()).thenReturn(mockConnection);
        when(mockConnection.isClosed()).thenReturn(false);
        when(mockConnection.getAutoCommit()).thenReturn(false);
        
        // 初始化事务管理器
        transactionManager = new DefaultTransactionManager();
        
        // 初始化监控器
        monitor = TransactionMonitor.getInstance();
        monitor.setVerboseLogging(true);
    }
    
    @AfterEach
    void tearDown() {
        if (transactionManager != null) {
            transactionManager.shutdown();
        }
    }
    
    /**
     * 测试两阶段提交协议
     */
    @Test
    void testTwoPhaseCommitProtocol() throws Exception {
        // 开始事务
        TransactionContext context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 30000);
        assertNotNull(context);
        assertEquals(TransactionStatus.INIT, context.getStatus());
        
        // 注册参与者
        DatabaseTransactionParticipant participant1 = new DatabaseTransactionParticipant(
                "participant1", mockDataSource, new MySqlDatabaseAdapter());
        DatabaseTransactionParticipant participant2 = new DatabaseTransactionParticipant(
                "participant2", mockDataSource, new MySqlDatabaseAdapter());
        
        transactionManager.registerParticipant(context, participant1);
        transactionManager.registerParticipant(context, participant2);
        
        assertEquals(2, context.getParticipants().size());
        
        // 提交事务
        transactionManager.commit(context);
        
        // 验证监控数据
        TransactionMonitor.TransactionStats stats = monitor.getTransactionStats();
        assertTrue(stats.protocolCounts.get(TransactionProtocol.TWO_PHASE_COMMIT) > 0);
    }
    
    /**
     * 测试三阶段提交协议
     */
    @Test
    void testThreePhaseCommitProtocol() throws Exception {
        TransactionContext context = transactionManager.begin(TransactionProtocol.THREE_PHASE_COMMIT, 30000);
        assertNotNull(context);
        
        DatabaseTransactionParticipant participant = new DatabaseTransactionParticipant(
                "participant1", mockDataSource, new MySqlDatabaseAdapter());
        
        transactionManager.registerParticipant(context, participant);
        transactionManager.commit(context);
        
        // 验证事务完成
        TransactionMonitor.TransactionStats stats = monitor.getTransactionStats();
        assertTrue(stats.totalCompletedTransactions > 0);
    }
    
    /**
     * 测试TCC协议
     */
    @Test
    void testTccProtocol() throws Exception {
        TransactionContext context = transactionManager.begin(TransactionProtocol.TCC, 30000);
        assertNotNull(context);
        
        // 创建TCC参与者
        TccTransactionParticipant tccParticipant = new TccTransactionParticipant();
        transactionManager.registerParticipant(context, tccParticipant);
        
        // 提交事务
        transactionManager.commit(context);
        
        // 验证TCC协议执行
        assertTrue(tccParticipant.isTryExecuted());
        assertTrue(tccParticipant.isConfirmExecuted());
    }
    
    /**
     * 测试事务回滚
     */
    @Test
    void testTransactionRollback() throws Exception {
        TransactionContext context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 30000);
        
        // 注册一个会失败的参与者
        FailingTransactionParticipant failingParticipant = new FailingTransactionParticipant();
        transactionManager.registerParticipant(context, failingParticipant);
        
        // 尝试提交，应该失败并回滚
        try {
            transactionManager.commit(context);
            fail("事务应该失败");
        } catch (Exception e) {
            // 预期的异常
        }
        
        // 验证回滚
        assertTrue(failingParticipant.isRollbackExecuted());
    }
    
    /**
     * 测试事务超时
     */
    @Test
    void testTransactionTimeout() throws Exception {
        // 创建一个很短超时时间的事务
        TransactionContext context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 100);
        
        SlowTransactionParticipant slowParticipant = new SlowTransactionParticipant();
        transactionManager.registerParticipant(context, slowParticipant);
        
        // 等待超时
        Thread.sleep(200);
        
        // 尝试提交，应该因为超时而失败
        try {
            transactionManager.commit(context);
            fail("事务应该因为超时而失败");
        } catch (Exception e) {
            // 预期的异常
        }
    }
    
    /**
     * 测试并发事务
     */
    @Test
    void testConcurrentTransactions() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(10);
        CompletableFuture<Void>[] futures = new CompletableFuture[20];
        
        for (int i = 0; i < 20; i++) {
            final int index = i;
            futures[i] = CompletableFuture.runAsync(() -> {
                try {
                    TransactionContext context = transactionManager.begin(
                            TransactionProtocol.TWO_PHASE_COMMIT, 30000);
                    
                    DatabaseTransactionParticipant participant = new DatabaseTransactionParticipant(
                            "participant" + index, mockDataSource, new MySqlDatabaseAdapter());
                    
                    transactionManager.registerParticipant(context, participant);
                    transactionManager.commit(context);
                    
                } catch (Exception e) {
                    fail("并发事务执行失败: " + e.getMessage());
                }
            }, executor);
        }
        
        // 等待所有事务完成
        CompletableFuture.allOf(futures).get(30, TimeUnit.SECONDS);
        
        // 验证并发执行结果
        TransactionMonitor.TransactionStats stats = monitor.getTransactionStats();
        assertTrue(stats.totalCompletedTransactions >= 20);
        
        executor.shutdown();
    }
    
    /**
     * 测试事务暂停和恢复
     */
    @Test
    void testTransactionSuspendAndResume() throws Exception {
        TransactionContext context = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, 30000);
        
        // 验证当前事务
        assertEquals(context, transactionManager.getCurrentTransaction());
        
        // 暂停事务
        TransactionContext suspendedContext = transactionManager.suspend();
        assertEquals(context, suspendedContext);
        assertNull(transactionManager.getCurrentTransaction());
        
        // 恢复事务
        transactionManager.resume(context);
        assertEquals(context, transactionManager.getCurrentTransaction());
        
        // 提交事务
        transactionManager.commit(context);
    }
    
    // 测试用的TCC参与者实现
    private static class TccTransactionParticipant implements TransactionParticipant {
        private boolean tryExecuted = false;
        private boolean confirmExecuted = false;
        private boolean cancelExecuted = false;
        
        @Override
        public String getParticipantId() {
            return "tcc-participant";
        }
        
        @Override
        public String getResourceUrl() {
            return "tcc://test";
        }
        
        @Override
        public boolean prepare(TransactionContext context) {
            // TCC的Try阶段
            tryExecuted = true;
            return true;
        }
        
        @Override
        public boolean commit(TransactionContext context) {
            // TCC的Confirm阶段
            confirmExecuted = true;
            return true;
        }
        
        @Override
        public boolean rollback(TransactionContext context) {
            // TCC的Cancel阶段
            cancelExecuted = true;
            return true;
        }
        
        public boolean isTryExecuted() { return tryExecuted; }
        public boolean isConfirmExecuted() { return confirmExecuted; }
        public boolean isCancelExecuted() { return cancelExecuted; }
    }
    
    // 测试用的失败参与者
    private static class FailingTransactionParticipant implements TransactionParticipant {
        private boolean rollbackExecuted = false;
        
        @Override
        public String getParticipantId() {
            return "failing-participant";
        }
        
        @Override
        public String getResourceUrl() {
            return "test://failing";
        }
        
        @Override
        public boolean prepare(TransactionContext context) {
            return false; // 总是失败
        }
        
        @Override
        public boolean commit(TransactionContext context) {
            return false; // 总是失败
        }
        
        @Override
        public boolean rollback(TransactionContext context) {
            rollbackExecuted = true;
            return true;
        }
        
        public boolean isRollbackExecuted() { return rollbackExecuted; }
    }
    
    // 测试用的慢速参与者
    private static class SlowTransactionParticipant implements TransactionParticipant {
        @Override
        public String getParticipantId() {
            return "slow-participant";
        }
        
        @Override
        public String getResourceUrl() {
            return "test://slow";
        }
        
        @Override
        public boolean prepare(TransactionContext context) {
            try {
                Thread.sleep(1000); // 模拟慢速操作
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return true;
        }
        
        @Override
        public boolean commit(TransactionContext context) {
            return true;
        }
        
        @Override
        public boolean rollback(TransactionContext context) {
            return true;
        }
    }
}