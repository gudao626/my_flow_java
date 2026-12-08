-- MySQL 8.0 / utf8mb4_bin。seq 保留 SQLite rowid 的历史顺序，后续插入由 MySQL 自增。
CREATE TABLE IF NOT EXISTS executions (
  id VARCHAR(128) PRIMARY KEY, source_url VARCHAR(1000), finish_reason VARCHAR(100),
  payload LONGTEXT NOT NULL, seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS reviews (
  id VARCHAR(128) PRIMARY KEY, source_url VARCHAR(1000), finish_reason VARCHAR(100),
  payload LONGTEXT NOT NULL, seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS ci_diagnoses (
  id VARCHAR(128) PRIMARY KEY, source_url VARCHAR(1000) NOT NULL, head_sha VARCHAR(100),
  diagnosis_status VARCHAR(100) NOT NULL, created_at VARCHAR(40) NOT NULL,
  payload LONGTEXT NOT NULL, seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_ci_diagnoses_source (source_url(191))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS issue_triages (
  id VARCHAR(128) PRIMARY KEY, source_url VARCHAR(1000) NOT NULL,
  triage_status VARCHAR(100) NOT NULL, issue_updated_at VARCHAR(40),
  created_at VARCHAR(40) NOT NULL, payload LONGTEXT NOT NULL,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_issue_triages_source (source_url(191))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS knowledge_documents (
  id VARCHAR(128) PRIMARY KEY,title VARCHAR(200) NOT NULL,repo_url VARCHAR(300) NOT NULL DEFAULT '',source_ref VARCHAR(300) NOT NULL,
  content_hash VARCHAR(64) NOT NULL,content LONGTEXT NOT NULL,created_at VARCHAR(40) NOT NULL,
  chunk_count INT NOT NULL,seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_knowledge_repo_source (repo_url,source_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS knowledge_chunks (
  id VARCHAR(128) PRIMARY KEY,document_id VARCHAR(128) NOT NULL,chunk_index INT NOT NULL,
  start_line INT NOT NULL,end_line INT NOT NULL,content TEXT NOT NULL,embedding_json LONGTEXT NULL,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  UNIQUE KEY uq_knowledge_chunk (document_id,chunk_index)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
-- Java 分出的中文双字词/英文词保存在 MySQL 倒排表，不再依赖 SQLite FTS5。
CREATE TABLE IF NOT EXISTS knowledge_terms (
  term VARCHAR(100) NOT NULL,chunk_id VARCHAR(128) NOT NULL,frequency INT NOT NULL,
  PRIMARY KEY (term,chunk_id),INDEX idx_knowledge_term_chunk (chunk_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS knowledge_sources (
  repo_url VARCHAR(300) NOT NULL DEFAULT '',source_ref VARCHAR(300) NOT NULL,
  active_document_id VARCHAR(128) NOT NULL,PRIMARY KEY(repo_url,source_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS workflow_runs (
  id VARCHAR(128) PRIMARY KEY,source_url VARCHAR(1000) NOT NULL,status VARCHAR(100) NOT NULL,
  created_at VARCHAR(40) NOT NULL,payload LONGTEXT NOT NULL,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS agent_runs (
  id VARCHAR(128) PRIMARY KEY,agent_type VARCHAR(80) NOT NULL,session_id VARCHAR(128),
  status VARCHAR(40) NOT NULL,input_summary VARCHAR(1000),output_summary VARCHAR(1000),
  started_at VARCHAR(40) NOT NULL,finished_at VARCHAR(40),duration_ms BIGINT,error_kind VARCHAR(120),
  metadata LONGTEXT,seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_agent_runs_started (started_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS workflow_run_traces (
  id VARCHAR(128) PRIMARY KEY,agent_run_id VARCHAR(128) NOT NULL,workflow_type VARCHAR(80) NOT NULL,
  source_url VARCHAR(1000),status VARCHAR(40) NOT NULL,started_at VARCHAR(40) NOT NULL,
  finished_at VARCHAR(40),duration_ms BIGINT,metadata LONGTEXT,seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_workflow_trace_agent (agent_run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS task_runs (
  id VARCHAR(128) PRIMARY KEY,agent_run_id VARCHAR(128) NOT NULL,workflow_run_id VARCHAR(128),
  task_type VARCHAR(60) NOT NULL,task_name VARCHAR(120) NOT NULL,sequence_no INT NOT NULL,
  status VARCHAR(40) NOT NULL,started_at VARCHAR(40) NOT NULL,finished_at VARCHAR(40),duration_ms BIGINT,
  input_summary VARCHAR(1000),output_summary VARCHAR(1000),error_kind VARCHAR(120),metadata LONGTEXT,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_task_runs_agent (agent_run_id),INDEX idx_task_runs_workflow (workflow_run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS run_events (
  id VARCHAR(128) PRIMARY KEY,agent_run_id VARCHAR(128) NOT NULL,workflow_run_id VARCHAR(128),
  task_run_id VARCHAR(128),event_type VARCHAR(60) NOT NULL,task_name VARCHAR(120),status VARCHAR(40),
  message VARCHAR(500),occurred_at VARCHAR(40) NOT NULL,payload LONGTEXT,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_run_events_agent_seq (agent_run_id,seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS repo_health_snapshots (
  id VARCHAR(128) PRIMARY KEY,source_url VARCHAR(1000) NOT NULL,status VARCHAR(100) NOT NULL,
  created_at VARCHAR(40) NOT NULL,payload LONGTEXT NOT NULL,
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS action_drafts (
  id VARCHAR(128) PRIMARY KEY,issue_url VARCHAR(1000) NOT NULL,body LONGTEXT NOT NULL,
  status VARCHAR(100) NOT NULL,created_at VARCHAR(40) NOT NULL,updated_at VARCHAR(40) NOT NULL,
  comment_url VARCHAR(1000),seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS project_memories (
  id VARCHAR(128) PRIMARY KEY,repo_url VARCHAR(300) NOT NULL,content TEXT NOT NULL,
  source_ref VARCHAR(1000) NOT NULL,status VARCHAR(100) NOT NULL,
  created_at VARCHAR(40) NOT NULL,decided_at VARCHAR(40),
  seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_project_memories_repo (repo_url,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS project_memory_terms (
  term VARCHAR(100) NOT NULL,memory_id VARCHAR(128) NOT NULL,frequency INT NOT NULL,
  PRIMARY KEY (term,memory_id),INDEX idx_memory_term_memory (memory_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS weekly_reports (
  id VARCHAR(128) PRIMARY KEY,repo_url VARCHAR(300) NOT NULL,week_start VARCHAR(10) NOT NULL,
  created_at VARCHAR(40) NOT NULL,status VARCHAR(100) NOT NULL,payload LONGTEXT NOT NULL,
  knowledge_document_id VARCHAR(128),seq BIGINT NOT NULL AUTO_INCREMENT UNIQUE,
  INDEX idx_weekly_reports_repo_week (repo_url,week_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS weekly_report_schedule (
  repo_url VARCHAR(300) NOT NULL,week_start VARCHAR(10) NOT NULL,status VARCHAR(100) NOT NULL,
  started_at VARCHAR(40) NOT NULL,finished_at VARCHAR(40),report_id VARCHAR(128),
  PRIMARY KEY(repo_url,week_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
