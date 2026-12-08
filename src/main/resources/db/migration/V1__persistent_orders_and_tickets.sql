CREATE TABLE as_orders (
  order_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  customer_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  product_name VARCHAR(200) NOT NULL,
  customized BOOLEAN NOT NULL,
  purchase_date DATE NOT NULL,
  received_date DATE NULL,
  status VARCHAR(24) NOT NULL,
  INDEX idx_orders_customer (customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 每个用户/会话有一行，所有草稿转换先锁这一行，保证多个应用实例之间的执行顺序。
CREATE TABLE as_conversation_state (
  customer_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  chat_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  latest_draft_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NULL,
  PRIMARY KEY (customer_id, chat_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE as_ticket_drafts (
  draft_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  customer_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  chat_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  order_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  product_name VARCHAR(200) NOT NULL,
  service_type VARCHAR(24) NOT NULL,
  problem_description VARCHAR(1000) NOT NULL,
  policy_note VARCHAR(1000) NOT NULL,
  status VARCHAR(24) NOT NULL,
  created_at BIGINT NOT NULL COMMENT 'UTC epoch milliseconds',
  expires_at BIGINT NOT NULL COMMENT 'UTC epoch milliseconds',
  ticket_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NULL,
  INDEX idx_drafts_scope (customer_id, chat_id),
  CONSTRAINT fk_draft_order FOREIGN KEY (order_id) REFERENCES as_orders(order_id),
  CONSTRAINT fk_draft_scope FOREIGN KEY (customer_id, chat_id) REFERENCES as_conversation_state(customer_id, chat_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE as_tickets (
  ticket_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  draft_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  customer_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  chat_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  order_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  product_name VARCHAR(200) NOT NULL,
  service_type VARCHAR(24) NOT NULL,
  problem_description VARCHAR(1000) NOT NULL,
  policy_note VARCHAR(1000) NOT NULL,
  status VARCHAR(24) NOT NULL,
  created_at BIGINT NOT NULL COMMENT 'UTC epoch milliseconds',
  CONSTRAINT uk_ticket_draft UNIQUE (draft_id),
  INDEX idx_tickets_scope_created (customer_id, chat_id, created_at),
  CONSTRAINT fk_ticket_draft FOREIGN KEY (draft_id) REFERENCES as_ticket_drafts(draft_id),
  CONSTRAINT fk_ticket_order FOREIGN KEY (order_id) REFERENCES as_orders(order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE as_ticket_events (
  event_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  customer_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  chat_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  draft_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  ticket_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NULL,
  event_type VARCHAR(32) NOT NULL,
  from_status VARCHAR(24) NULL,
  to_status VARCHAR(24) NOT NULL,
  created_at BIGINT NOT NULL COMMENT 'UTC epoch milliseconds',
  INDEX idx_events_draft_time (draft_id, created_at),
  CONSTRAINT fk_event_draft FOREIGN KEY (draft_id) REFERENCES as_ticket_drafts(draft_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
