# Spec: postgres-migration

## 基线

MVP 使用 MySQL 8.0 四表（calls、turns、app_config、orders）、compose 中的 mysql 服务、H2 测试库与 mysql-connector-j 驱动，见 `src/main/resources/schema.sql` 与 `docker-compose.yml`。

## SHALL 行为

1. 系统 SHALL 以 PostgreSQL 及 pgvector 扩展替代 MySQL 8.0 作为唯一关系与向量存储，移除 MySQL 驱动与连接配置。
2. calls、turns、app_config、orders 四表 SHALL 改写为 PostgreSQL 方言并全表增加 tenant_id 非空列，建立 (tenant_id, created_at) 复合索引。
3. MyBatis-Plus SHALL 配置 PostgreSQL 分页方言与租户拦截器，测试库与运行库使用等价 DDL。
4. 迁移 SHALL 提供可重复执行的初始化脚本与回滚说明；MVP 演示数据采用一次性重建，不保留 MySQL 双写兼容期。
5. Elasticsearch SHALL 以独立容器部署，单节点模式并限定 JVM 堆，仅承载可从 PostgreSQL 重建的检索索引。
6. docker-compose SHALL 编排 postgres、elasticsearch、freeswitch、app 四个常驻服务，Redis 保持可选关闭。

## WHEN-THEN 验收

| # | WHEN | THEN |
|---|---|---|
| 1 | 启动 compose 并等待健康检查通过 | postgres、elasticsearch、freeswitch、app 四项健康，pgvector 扩展可用 |
| 2 | 执行初始化脚本后查询四张业务表 | 表结构与tenant_id 列存在，复合索引生效，SQL 方言兼容 |
| 3 | 运行 Spring 上下文冒烟与分页查询 | MyBatis-Plus 使用 PostgreSQL 方言，分页结果与总条数正确 |
| 4 | 执行回滚说明中的容器重建步骤 | 回到已归档 MVP 的 mysql 配置并可重放既有验收证据 |
| 5 | 检查 Elasticsearch 容器内存配置 | 单节点模式生效，JVM 堆上限受 .env 约束 |
