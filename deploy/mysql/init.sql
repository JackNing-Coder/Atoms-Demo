-- Atoms Demo 数据库初始化脚本（MySQL 8.0，库名 atoms）
-- 说明：本地开发与 Docker Compose 首次启动时自动执行；表结构与 design.md D7 对齐。

CREATE DATABASE IF NOT EXISTS atoms DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE atoms;

CREATE TABLE IF NOT EXISTS anonymous_user (
  token VARCHAR(64) NOT NULL COMMENT '匿名 Token（随机 32 字节的十六进制串）',
  created_at DATETIME NOT NULL,
  last_seen_at DATETIME NOT NULL,
  PRIMARY KEY (token)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='匿名身份';

CREATE TABLE IF NOT EXISTS project (
  id VARCHAR(32) NOT NULL,
  anon_id VARCHAR(64) NOT NULL,
  name VARCHAR(120) NOT NULL,
  framework VARCHAR(16) NOT NULL DEFAULT 'VUE' COMMENT 'VUE/REACT；存量行为 VUE，新建由服务端按 atoms.default-framework 显式写入',
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/READY',
  current_version_id VARCHAR(32) NULL,
  preview_version_id VARCHAR(32) NULL,
  active_build_job_id VARCHAR(64) NULL,
  created_at DATETIME NOT NULL,
  updated_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_project_anon (anon_id, updated_at),
  KEY idx_project_updated (updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='项目与版本指针';

CREATE TABLE IF NOT EXISTS project_file (
  id BIGINT NOT NULL AUTO_INCREMENT,
  project_id VARCHAR(32) NOT NULL,
  path VARCHAR(300) NOT NULL,
  content MEDIUMTEXT NOT NULL,
  updated_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_project_path (project_id, path)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='当前工作文件树';

CREATE TABLE IF NOT EXISTS message (
  id VARCHAR(32) NOT NULL,
  project_id VARCHAR(32) NOT NULL,
  role VARCHAR(16) NOT NULL COMMENT 'USER/ASSISTANT',
  content MEDIUMTEXT NULL,
  status VARCHAR(16) NOT NULL COMMENT 'STREAMING/BUILDING/DONE/FAILED',
  model VARCHAR(64) NULL,
  msg_type VARCHAR(16) NOT NULL DEFAULT 'CHAT' COMMENT 'CHAT/GEN/PATCH/REPAIR/ROLLBACK',
  version_id VARCHAR(32) NULL,
  build_job_id VARCHAR(64) NULL,
  parent_id VARCHAR(32) NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_message_project (project_id, created_at),
  KEY idx_message_build_job (build_job_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='对话与生成状态';

CREATE TABLE IF NOT EXISTS build_job (
  id VARCHAR(32) NOT NULL,
  project_id VARCHAR(32) NOT NULL,
  version_key VARCHAR(128) NOT NULL COMMENT '幂等键：同一 key 只构建一次',
  candidate_tree MEDIUMTEXT NOT NULL COMMENT '候选文件树 JSON 快照',
  status VARCHAR(16) NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED/BUILDING/BUILT/FAILED/CANCELLED',
  attempt INT NOT NULL DEFAULT 0,
  error_summary VARCHAR(1000) NULL,
  log_text MEDIUMTEXT NULL,
  artifact_rel_path VARCHAR(300) NULL,
  source VARCHAR(16) NOT NULL COMMENT 'GEN/PATCH/REPAIR/ROLLBACK/REBUILD',
  created_at DATETIME NOT NULL,
  started_at DATETIME NULL,
  finished_at DATETIME NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_build_version_key (version_key),
  KEY idx_build_project (project_id, created_at),
  KEY idx_build_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='构建真源状态机';

CREATE TABLE IF NOT EXISTS `version` (
  id VARCHAR(32) NOT NULL,
  project_id VARCHAR(32) NOT NULL,
  seq INT NOT NULL COMMENT '项目内递增版本号',
  name VARCHAR(120) NOT NULL,
  summary VARCHAR(2000) NULL,
  model VARCHAR(64) NULL,
  file_snapshot MEDIUMTEXT NOT NULL COMMENT '构建成功时的文件树快照 JSON',
  artifact_rel_path VARCHAR(300) NULL COMMENT '相对 /data/atoms 的产物路径',
  build_job_id VARCHAR(32) NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_version_project_seq (project_id, seq),
  KEY idx_version_build_job (build_job_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='版本快照';

CREATE TABLE IF NOT EXISTS publish (
  id VARCHAR(32) NOT NULL,
  project_id VARCHAR(32) NOT NULL,
  slug VARCHAR(32) NOT NULL,
  version_id VARCHAR(32) NOT NULL,
  active TINYINT(1) NOT NULL DEFAULT 1,
  published_at DATETIME NOT NULL,
  updated_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_publish_project (project_id),
  UNIQUE KEY uk_publish_slug (slug)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布记录';

CREATE TABLE IF NOT EXISTS repair_attempt (
  id VARCHAR(32) NOT NULL,
  build_job_id VARCHAR(32) NOT NULL,
  attempt_no INT NOT NULL,
  status VARCHAR(16) NOT NULL COMMENT 'IN_PROGRESS/SUCCESS/FAILED',
  patch_summary VARCHAR(2000) NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_repair_job (build_job_id, attempt_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 修复尝试记录';

CREATE TABLE IF NOT EXISTS usage_daily (
  anon_id VARCHAR(64) NOT NULL,
  stat_date DATE NOT NULL,
  gen_count INT NOT NULL DEFAULT 0,
  PRIMARY KEY (anon_id, stat_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='每日配额审计（Redis 为准，异步落库）';
