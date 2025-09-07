package com.dtx.integration;

import com.dtx.core.TransactionContext;
import com.dtx.core.TransactionParticipant;
import com.dtx.core.TransactionProtocol;
import com.dtx.core.TransactionStatus;
import com.dtx.manager.DefaultTransactionManager;
import com.dtx.manager.TransactionManager;
import com.dtx.protocol.tcc.TccCoordinator;
import com.dtx.protocol.twopc.TwoPhaseCommitCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 分布式事务框架集成测试
 */
public class DistributedTransactionIntegrationTest {

    private TransactionManager transactionManager;
    
    @Mock
    private TransactionParticipant participant1;
    
    @Mock
    private TransactionParticipant participant2;
    
    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);
        
        // 初始化事务管理器
        transactionManager = new DefaultTransactionManager();
        
        // 设置参与者ID和资源URL
        when(participant1.getParticipantId()).thenReturn("participant1");
        when(participant1.getResourceUrl()).thenReturn("http://localhost:8080/resource1");
        
        when(participant2.getParticipantId()).thenReturn("participant2");
        when(participant2.getResourceUrl()).thenReturn("http://localhost:8080/resource2");
    }
    
    @Test
    public void testTwoPhaseCommitSuccess() {
        // 模拟参与者行为 - 成功场景
        when(participant1.prepare(any())).thenReturn(true);
        when(participant2.prepare(any())).thenReturn(true);
        
        when(participant1.commit(any())).thenReturn(true);
        when(participant2.commit(any())).thenReturn(true);
        
        // 开始事务
        String txId = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, "test-transaction");
        assertNotNull(txId, "Transaction ID should not be null");
        
        // 注册参与者
        transactionManager.registerParticipant(txId, participant1);
        transactionManager.registerParticipant(txId, participant2);
        
        // 提交事务
        boolean result = transactionManager.commit(txId);
        
        // 验证结果
        assertTrue(result, "Transaction commit should succeed");
        assertEquals(TransactionStatus.COMMITTED, transactionManager.getTransactionStatus(txId));
    }
    
    @Test
    public void testTwoPhaseCommitRollback() {
        // 模拟参与者行为 - 准备阶段失败场景
        when(participant1.prepare(any())).thenReturn(true);
        when(participant2.prepare(any())).thenReturn(false); // 第二个参与者准备失败
        
        when(participant1.rollback(any())).thenReturn(true);
        when(participant2.rollback(any())).thenReturn(true);
        
        // 开始事务
        String txId = transactionManager.begin(TransactionProtocol.TWO_PHASE_COMMIT, "test-transaction-rollback");
        assertNotNull(txId, "Transaction ID should not be null");
        
        // 注册参与者
        transactionManager.registerParticipant(txId, participant1);
        transactionManager.registerParticipant(txId, participant2);
        
        // 提交事务（应该会回滚）
        boolean result = transactionManager.commit(txId);
        
        // 验证结果
        assertFalse(result, "Transaction commit should fail");
        assertEquals(TransactionStatus.ROLLED_BACK, transactionManager.getTransactionStatus(txId));
    }
    
    @Test
    public void testTccSuccess() {
        // 模拟TCC参与者
        TestTccParticipant tccParticipant1 = new TestTccParticipant("tcc1", true, true, true);
        TestTccParticipant tccParticipant2 = new TestTccParticipant("tcc2", true, true, true);
        
        // 开始事务
        String txId = transactionManager.begin(TransactionProtocol.TCC, "test-tcc-transaction");
        assertNotNull(txId, "Transaction ID should not be null");
        
        // 注册参与者
        transactionManager.registerParticipant(txId, tccParticipant1);
        transactionManager.registerParticipant(txId, tccParticipant2);
        
        // 提交事务
        boolean result = transactionManager.commit(txId);
        
        // 验证结果
        assertTrue(result, "Transaction commit should succeed");
        assertEquals(TransactionStatus.COMMITTED, transactionManager.getTransactionStatus(txId));
        
        // 验证TCC各阶段是否被调用
        assertTrue(tccParticipant1.isTryInvoked(), "Try phase should be invoked");
        assertTrue(tccParticipant1.isConfirmInvoked(), "Confirm phase should be invoked");
        assertFalse(tccParticipant1.isCancelInvoked(), "Cancel phase should not be invoked");
        
        assertTrue(tccParticipant2.isTryInvoked(), "Try phase should be invoked");
        assertTrue(tccParticipant2.isConfirmInvoked(), "Confirm phase should be invoked");
        assertFalse(tccParticipant2.isCancelInvoked(), "Cancel phase should not be invoked");
    }
    
    @Test
    public void testTccRollback() {
        // 模拟TCC参与者 - 第二个参与者Try阶段失败
        TestTccParticipant tccParticipant1 = new TestTccParticipant("tcc1", true, true, true);
        TestTccParticipant tccParticipant2 = new TestTccParticipant("tcc2", false, true, true); // Try阶段返回false
        
        // 开始事务
        String txId = transactionManager.begin(TransactionProtocol.TCC, "test-tcc-transaction-rollback");
        assertNotNull(txId, "Transaction ID should not be null");
        
        // 注册参与者
        transactionManager.registerParticipant(txId, tccParticipant1);
        transactionManager.registerParticipant(txId, tccParticipant2);
        
        // 提交事务（应该会回滚）
        boolean result = transactionManager.commit(txId);
        
        // 验证结果
        assertFalse(result, "Transaction commit should fail");
        assertEquals(TransactionStatus.ROLLED_BACK, transactionManager.getTransactionStatus(txId));
        
        // 验证TCC各阶段是否被调用
        assertTrue(tccParticipant1.isTryInvoked(), "Try phase should be invoked");
        assertFalse(tccParticipant1.isConfirmInvoked(), "Confirm phase should not be invoked");
        assertTrue(tccParticipant1.isCancelInvoked(), "Cancel phase should be invoked");
        
        assertTrue(tccParticipant2.isTryInvoked(), "Try phase should be invoked");
        assertFalse(tccParticipant2.isConfirmInvoked(), "Confirm phase should not be invoked");
        assertTrue(tccParticipant2.isCancelInvoked(), "Cancel phase should be invoked");
    }
    
    /**
     * 测试用TCC参与者实现
     */
    private static class TestTccParticipant implements TransactionParticipant {
        private final String id;
        private final boolean trySuccess;
        private final boolean confirmSuccess;
        private final boolean cancelSuccess;
        
        private boolean tryInvoked;
        private boolean confirmInvoked;
        private boolean cancelInvoked;
        
        public TestTccParticipant(String id, boolean trySuccess, boolean confirmSuccess, boolean cancelSuccess) {
            this.id = id;
            this.trySuccess = trySuccess;
            this.confirmSuccess = confirmSuccess;
            this.cancelSuccess = cancelSuccess;
        }
        
        @Override
        public String getParticipantId() {
            return id;
        }
        
        @Override
        public String getResourceUrl() {
            return "http://localhost:8080/" + id;
        }
        
        @Override
        public boolean prepare(TransactionContext context) {
            tryInvoked = true;
            return trySuccess;
        }
        
        @Override
        public boolean commit(TransactionContext context) {
            confirmInvoked = true;
            return confirmSuccess;
        }
        
        @Override
        public boolean rollback(TransactionContext context) {
            cancelInvoked = true;
            return cancelSuccess;
        }
        
        public boolean isTryInvoked() {
            return tryInvoked;
        }
        
        public boolean isConfirmInvoked() {
            return confirmInvoked;
        }
        
        public boolean isCancelInvoked() {
            return cancelInvoked;
        }
    }
}