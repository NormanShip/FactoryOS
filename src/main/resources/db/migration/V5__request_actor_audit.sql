ALTER TABLE request_result
    ADD COLUMN actor_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'local-teaching',
    ADD COLUMN actor_role VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'LOCAL_TEACHING';

CREATE TABLE request_audit (
    audit_id BIGINT NOT NULL AUTO_INCREMENT,
    actor_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_role VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    command_text VARCHAR(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    outcome_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    is_retry BOOLEAN NOT NULL,
    result_text VARCHAR(1024) NULL,
    error_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    error_message VARCHAR(1024) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (audit_id),
    INDEX request_audit_actor (actor_id, audit_id),
    CONSTRAINT request_audit_outcome CHECK (
        (result_text IS NOT NULL AND error_code IS NULL AND error_message IS NULL)
        OR (result_text IS NULL AND error_code IS NOT NULL AND error_message IS NOT NULL)
    )
) ENGINE=InnoDB;
