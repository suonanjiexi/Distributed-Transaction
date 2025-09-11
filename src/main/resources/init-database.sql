-- 分布式事务示例数据库初始化脚本

-- 创建数据库
CREATE DATABASE IF NOT EXISTS dtx_example DEFAULT CHARACTER SET utf8mb4;
USE dtx_example;

-- 账户表
CREATE TABLE IF NOT EXISTS account (
    account_id VARCHAR(64) PRIMARY KEY COMMENT '账户ID',
    user_name VARCHAR(100) NOT NULL COMMENT '用户名',
    available_balance DECIMAL(15,2) NOT NULL DEFAULT 0.00 COMMENT '可用余额',
    frozen_balance DECIMAL(15,2) NOT NULL DEFAULT 0.00 COMMENT '冻结余额', 
    total_balance DECIMAL(15,2) GENERATED ALWAYS AS (available_balance + frozen_balance) COMMENT '总余额',
    version INT NOT NULL DEFAULT 0 COMMENT '版本号（乐观锁）',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_user_name (user_name),
    INDEX idx_update_time (update_time)
) ENGINE=InnoDB COMMENT='账户表';

-- 库存表
CREATE TABLE IF NOT EXISTS inventory (
    product_id VARCHAR(64) PRIMARY KEY COMMENT '商品ID',
    product_name VARCHAR(200) NOT NULL COMMENT '商品名称',
    available_quantity INT NOT NULL DEFAULT 0 COMMENT '可用库存',
    frozen_quantity INT NOT NULL DEFAULT 0 COMMENT '冻结库存',
    total_quantity INT GENERATED ALWAYS AS (available_quantity + frozen_quantity) COMMENT '总库存',
    unit_price DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '单价',
    version INT NOT NULL DEFAULT 0 COMMENT '版本号（乐观锁）',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_product_name (product_name),
    INDEX idx_update_time (update_time)
) ENGINE=InnoDB COMMENT='库存表';

-- 订单表
CREATE TABLE IF NOT EXISTS orders (
    order_id VARCHAR(64) PRIMARY KEY COMMENT '订单ID',
    user_id VARCHAR(64) NOT NULL COMMENT '用户ID',
    product_id VARCHAR(64) NOT NULL COMMENT '商品ID',
    quantity INT NOT NULL COMMENT '购买数量',
    unit_price DECIMAL(10,2) NOT NULL COMMENT '单价',
    total_amount DECIMAL(15,2) NOT NULL COMMENT '总金额',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '订单状态',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_user_id (user_id),
    INDEX idx_product_id (product_id),
    INDEX idx_status (status),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB COMMENT='订单表';

-- 分布式事务日志表
CREATE TABLE IF NOT EXISTS dtx_transaction_log (
    transaction_id VARCHAR(64) PRIMARY KEY COMMENT '事务ID',
    protocol VARCHAR(20) NOT NULL COMMENT '事务协议',
    status VARCHAR(20) NOT NULL COMMENT '事务状态',
    start_time TIMESTAMP NOT NULL COMMENT '开始时间',
    timeout_ms BIGINT NOT NULL COMMENT '超时时间（毫秒）',
    participants TEXT COMMENT '参与者信息',
    attributes TEXT COMMENT '事务属性',
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_protocol (protocol),
    INDEX idx_status (status),
    INDEX idx_start_time (start_time),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB COMMENT='分布式事务日志表';

-- 插入测试数据

-- 插入测试账户
INSERT INTO account (account_id, user_name, available_balance) VALUES 
('user001', '张三', 1000.00),
('user002', '李四', 2000.00),
('user003', '王五', 1500.00)
ON DUPLICATE KEY UPDATE 
available_balance = VALUES(available_balance),
update_time = CURRENT_TIMESTAMP;

-- 插入测试商品库存
INSERT INTO inventory (product_id, product_name, available_quantity, unit_price) VALUES 
('prod001', 'iPhone 15', 100, 5999.00),
('prod002', 'MacBook Pro', 50, 12999.00),
('prod003', 'AirPods Pro', 200, 1999.00)
ON DUPLICATE KEY UPDATE 
available_quantity = VALUES(available_quantity),
unit_price = VALUES(unit_price),
update_time = CURRENT_TIMESTAMP;

-- 查看初始化结果
SELECT '账户信息' as info_type;
SELECT account_id, user_name, available_balance, frozen_balance, total_balance FROM account;

SELECT '商品库存信息' as info_type;
SELECT product_id, product_name, available_quantity, frozen_quantity, total_quantity, unit_price FROM inventory;

SELECT '初始化完成' as status;