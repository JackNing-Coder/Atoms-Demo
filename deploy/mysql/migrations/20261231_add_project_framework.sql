-- 存量库迁移：project 表新增生成框架列（2026-12-31，变更 react-default-framework）
-- 说明：全新环境直接使用 deploy/mysql/init.sql（已含该列）；已有环境执行本脚本一次即可。
-- 存量行由 DEFAULT 'VUE' 自动归属 Vue，零回归；新建项目由服务端显式写入框架。
-- 执行：docker exec -i atoms-mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" atoms < deploy/mysql/migrations/20261231_add_project_framework.sql

ALTER TABLE project
  ADD COLUMN framework VARCHAR(16) NOT NULL DEFAULT 'VUE'
  COMMENT 'VUE/REACT；存量行为 VUE，新建由服务端按 atoms.default-framework 显式写入' AFTER name;
