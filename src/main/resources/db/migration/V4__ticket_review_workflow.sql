ALTER TABLE as_tickets
  ADD COLUMN version INT NOT NULL DEFAULT 0,
  ADD COLUMN review_note VARCHAR(1000) NULL;

CREATE TABLE as_ticket_actions (
  action_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  ticket_id VARCHAR(38) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  request_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  actor_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  actor_name VARCHAR(100) NOT NULL,
  action VARCHAR(24) NOT NULL,
  from_status VARCHAR(24) NOT NULL,
  to_status VARCHAR(24) NOT NULL,
  expected_version INT NOT NULL,
  note VARCHAR(1000) NOT NULL,
  created_at BIGINT NOT NULL COMMENT 'UTC epoch milliseconds',
  CONSTRAINT uk_action_request UNIQUE (ticket_id, request_id),
  CONSTRAINT uk_action_version UNIQUE (ticket_id, expected_version),
  CONSTRAINT fk_action_ticket FOREIGN KEY (ticket_id) REFERENCES as_tickets(ticket_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
