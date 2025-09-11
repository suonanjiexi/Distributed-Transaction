package com.dtx.management;

import com.dtx.monitor.EnhancedTransactionMonitor;
import com.dtx.monitor.TransactionMonitor;
import com.dtx.recovery.TransactionRecoveryService;
import com.dtx.audit.TransactionAuditLogger;
import com.dtx.manager.DatabaseTransactionLogManager;
import com.dtx.core.TransactionManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * 分布式事务管理控制器
 * 提供事务监控、统计、恢复等管理功能的REST接口
 */
@RestController
@RequestMapping("/dtx/management")
@ConditionalOnProperty(prefix = "dtx", name = "enable-management-api", havingValue = "true", matchIfMissing = false)
public class TransactionManagementController {
    
    private static final Logger logger = LoggerFactory.getLogger(TransactionManagementController.class);
    
    @Autowired(required = false)
    private EnhancedTransactionMonitor enhancedMonitor;
    
    @Autowired(required = false)
    private TransactionMonitor basicMonitor;
    
    @Autowired(required = false)
    private TransactionRecoveryService recoveryService;
    
    @Autowired(required = false)
    private TransactionAuditLogger auditLogger;
    
    @Autowired(required = false)
    private DatabaseTransactionLogManager logManager;
    
    @Autowired
    private TransactionManager transactionManager;
    
    /**
     * 获取事务统计信息
     */
    @GetMapping("/stats")
    public Map<String, Object> getTransactionStats() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            TransactionMonitor monitor = getActiveMonitor();
            if (monitor != null) {
                TransactionMonitor.TransactionStats stats = monitor.getTransactionStats();
                result.put("basicStats", stats);
                result.put("success", true);
            } else {
                result.put("error", "No monitor available");
                result.put("success", false);
            }
        } catch (Exception e) {
            logger.error("获取事务统计信息失败", e);
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
    
    /**
     * 获取增强的性能分析报告
     */
    @GetMapping("/performance-analysis")
    public Map<String, Object> getPerformanceAnalysis() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            if (enhancedMonitor != null) {
                EnhancedTransactionMonitor.PerformanceAnalysisReport report = 
                    enhancedMonitor.getPerformanceAnalysis();
                result.put("report", report);
                result.put("success", true);
            } else {
                result.put("error", "Enhanced monitor not available");
                result.put("success", false);
            }
        } catch (Exception e) {
            logger.error("获取性能分析报告失败", e);
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
    
    /**
     * 获取恢复服务统计信息
     */
    @GetMapping("/recovery-stats")
    public Map<String, Object> getRecoveryStats() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            if (recoveryService != null) {
                TransactionRecoveryService.RecoveryStatistics stats = 
                    recoveryService.getRecoveryStatistics();
                result.put("stats", stats);
                result.put("success", true);
            } else {
                result.put("error", "Recovery service not available");
                result.put("success", false);
            }
        } catch (Exception e) {
            logger.error("获取恢复统计信息失败", e);
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
    
    /**
     * 手动触发事务恢复
     */
    @PostMapping("/trigger-recovery")
    public Map<String, Object> triggerRecovery() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            if (recoveryService != null) {
                recoveryService.manualRecovery();
                result.put("message", "Recovery triggered successfully");
                result.put("success", true);
            } else {
                result.put("error", "Recovery service not available");
                result.put("success", false);
            }
        } catch (Exception e) {
            logger.error("触发恢复失败", e);
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
    
    /**
     * 获取系统健康状态
     */
    @GetMapping("/health")
    public Map<String, Object> getSystemHealth() {
        Map<String, Object> result = new HashMap<>();
        Map<String, Object> components = new HashMap<>();
        
        try {
            // 检查事务管理器
            components.put("transactionManager", 
                transactionManager != null ? "UP" : "DOWN");
            
            // 检查监控器
            TransactionMonitor monitor = getActiveMonitor();
            components.put("monitor", monitor != null ? "UP" : "DOWN");
            
            // 检查恢复服务
            if (recoveryService != null) {
                TransactionRecoveryService.RecoveryStatistics stats = 
                    recoveryService.getRecoveryStatistics();
                components.put("recoveryService", stats.isRunning ? "UP" : "DOWN");
            } else {
                components.put("recoveryService", "DISABLED");
            }
            
            // 检查日志管理器
            components.put("logManager", logManager != null ? "UP" : "DOWN");
            
            // 检查审计日志
            components.put("auditLogger", auditLogger != null ? "UP" : "DISABLED");
            
            // 总体状态
            boolean allUp = components.values().stream()
                .allMatch(status -> "UP".equals(status) || "DISABLED".equals(status));
            
            result.put("status", allUp ? "UP" : "DOWN");
            result.put("components", components);
            result.put("timestamp", LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            result.put("success", true);
            
        } catch (Exception e) {
            logger.error("获取系统健康状态失败", e);
            result.put("status", "ERROR");
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
    
    /**
     * 获取当前活跃的监控器
     */
    private TransactionMonitor getActiveMonitor() {
        return enhancedMonitor != null ? enhancedMonitor : basicMonitor;
    }
    
    /**
     * 获取系统信息
     */
    @GetMapping("/info")
    public Map<String, Object> getSystemInfo() {
        Map<String, Object> result = new HashMap<>();
        
        try {
            Map<String, Object> info = new HashMap<>();
            info.put("framework", "Distributed Transaction Framework");
            info.put("version", "1.0.0");
            info.put("enhancedMonitorEnabled", enhancedMonitor != null);
            info.put("recoveryServiceEnabled", recoveryService != null);
            info.put("auditLoggerEnabled", auditLogger != null);
            info.put("logManagerEnabled", logManager != null);
            
            result.put("info", info);
            result.put("success", true);
            
        } catch (Exception e) {
            logger.error("获取系统信息失败", e);
            result.put("error", e.getMessage());
            result.put("success", false);
        }
        
        return result;
    }
}