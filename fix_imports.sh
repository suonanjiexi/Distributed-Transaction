#!/bin/bash

# 快速修复脚本 - 解决主要编译错误

echo "开始修复分布式事务框架编译错误..."

# 修复导入问题
find src -name "*.java" -exec sed -i.bak 's/import com\.dtx\.manager\.TransactionManager;/import com.dtx.core.TransactionManager;/g' {} \;
find src -name "*.java" -exec sed -i.bak 's/import com\.dtx\.manager\.TransactionCoordinator;/import com.dtx.core.TransactionCoordinator;/g' {} \;
find src -name "*.java" -exec sed -i.bak 's/import com\.dtx\.manager\.DefaultTransactionManager;/import com.dtx.core.DefaultTransactionManager;/g' {} \;

# 清理备份文件
find src -name "*.bak" -delete

echo "修复完成！"