CREATE TABLE IF NOT EXISTS calls (
  id VARCHAR(64) NOT NULL COMMENT 'FreeSWITCH channel UUID',
  direction VARCHAR(16) NOT NULL COMMENT 'inbound / outbound',
  caller_number VARCHAR(32) DEFAULT NULL,
  callee_number VARCHAR(32) DEFAULT NULL,
  state VARCHAR(24) NOT NULL DEFAULT 'GREETING',
  status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
  greeting TEXT,
  instructions TEXT,
  voice VARCHAR(64) DEFAULT NULL,
  started_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  answered_at DATETIME(3) DEFAULT NULL,
  ended_at DATETIME(3) DEFAULT NULL,
  end_reason VARCHAR(64) DEFAULT NULL,
  transfer_count INT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  KEY idx_calls_started_at (started_at),
  KEY idx_calls_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS turns (
  id BIGINT NOT NULL AUTO_INCREMENT,
  call_id VARCHAR(64) NOT NULL,
  seq INT NOT NULL DEFAULT 0,
  role VARCHAR(16) NOT NULL COMMENT 'user / assistant / tool / system',
  text TEXT,
  tool_name VARCHAR(64) DEFAULT NULL,
  tool_result_json TEXT,
  playback_status VARCHAR(24) DEFAULT NULL,
  barge_in TINYINT(1) NOT NULL DEFAULT 0,
  asr_ms INT DEFAULT NULL,
  llm_ms INT DEFAULT NULL,
  tts_ms INT DEFAULT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_turns_call_seq (call_id, seq),
  CONSTRAINT fk_turns_call FOREIGN KEY (call_id) REFERENCES calls (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS app_config (
  config_key VARCHAR(64) NOT NULL,
  config_value TEXT,
  is_secret TINYINT(1) NOT NULL DEFAULT 0,
  category VARCHAR(32) NOT NULL DEFAULT 'general',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS orders (
  order_no VARCHAR(32) NOT NULL,
  customer_phone VARCHAR(32) DEFAULT NULL,
  status VARCHAR(32) NOT NULL,
  amount DECIMAL(10, 2) DEFAULT NULL,
  product VARCHAR(128) DEFAULT NULL,
  eta VARCHAR(64) DEFAULT NULL,
  PRIMARY KEY (order_no),
  KEY idx_orders_phone (customer_phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
