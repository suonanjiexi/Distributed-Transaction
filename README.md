# 分布式事务框架

一个支持2PC、3PC和TCC模式的分布式事务框架，适用于SpringBoot 3、MyBatis、MySQL和PostgreSQL等。

## 特性

- 支持多种分布式事务协议：
  - 两阶段提交协议（2PC）
  - 三阶段提交协议（3PC）
  - Try-Confirm-Cancel（TCC）模式
- 与SpringBoot 3无缝集成
- 支持多种数据库：MySQL、PostgreSQL等
- 支持MyBatis集成
- 提供简单易用的注解和API
- 灵活的事务管理和监控

## 快速开始

### 添加依赖

```xml
<dependency>
    <groupId>com.dtx</groupId>
    <artifactId>distributed-transaction</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

### 配置

在`application.properties`或`application.yml`中添加配置：

```properties
# 分布式事务配置
dtx.transaction.timeout=30000
dtx.transaction.default-protocol=tcc
```

### 使用示例

#### 使用TCC模式

```java
@Service
public class OrderService {

    @Autowired
    private AccountService accountService;
    
    @Autowired
    private InventoryService inventoryService;
    
    @DistributedTransaction(protocol = TransactionProtocol.TCC)
    public void createOrder(Order order) {
        // 本地事务
        orderRepository.save(order);
        
        // 远程事务参与者
        accountService.deductBalance(order.getUserId(), order.getAmount());
        inventoryService.reduceStock(order.getProductId(), order.getQuantity());
    }
}

@Service
public class AccountService {

    @TccTransaction(confirmMethod = "confirmDeductBalance", cancelMethod = "cancelDeductBalance")
    public void deductBalance(Long userId, BigDecimal amount) {
        // Try 阶段：冻结金额
        accountRepository.freezeAmount(userId, amount);
    }
    
    public void confirmDeductBalance(Long userId, BigDecimal amount) {
        // Confirm 阶段：确认扣款
        accountRepository.confirmDeduct(userId, amount);
    }
    
    public void cancelDeductBalance(Long userId, BigDecimal amount) {
        // Cancel 阶段：取消冻结
        accountRepository.unfreezeAmount(userId, amount);
    }
}
```

#### 使用2PC模式

```java
@Service
public class TransferService {

    @DistributedTransaction(protocol = TransactionProtocol.TWO_PHASE_COMMIT)
    public void transfer(Long fromAccount, Long toAccount, BigDecimal amount) {
        // 执行转账操作
        // 框架会自动协调2PC协议的执行
    }
}
```

## 架构设计

该框架主要包含以下核心组件：

- **事务管理器**：负责事务的创建、提交和回滚
- **事务协调器**：协调分布式事务的各个参与者
- **资源管理器**：管理数据库连接和事务资源
- **协议实现**：2PC、3PC和TCC协议的具体实现
- **Spring集成**：与SpringBoot的集成支持

## 贡献指南

欢迎提交问题和功能请求。对于重大更改，请先开issue讨论您想要更改的内容。

## 许可证

[MIT](LICENSE)