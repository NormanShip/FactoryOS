CREATE TABLE production_outbox (
    event_id BIGINT NOT NULL,
    production_id VARCHAR(40) NOT NULL,
    product_code VARCHAR(40) NOT NULL,
    product_pieces INT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    delivered_at TIMESTAMP(6) NULL,
    PRIMARY KEY (event_id),
    CONSTRAINT production_outbox_positive_pieces CHECK (product_pieces > 0),
    CONSTRAINT production_outbox_journal FOREIGN KEY (event_id)
        REFERENCES command_journal(sequence_number),
    INDEX production_outbox_pending (delivered_at, event_id)
) ENGINE=InnoDB;

CREATE TABLE production_completion_receipt (
    event_id BIGINT NOT NULL,
    production_id VARCHAR(40) NOT NULL,
    product_code VARCHAR(40) NOT NULL,
    product_pieces INT NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (event_id),
    CONSTRAINT production_receipt_positive_id CHECK (event_id > 0),
    CONSTRAINT production_receipt_positive_pieces CHECK (product_pieces > 0)
) ENGINE=InnoDB;
