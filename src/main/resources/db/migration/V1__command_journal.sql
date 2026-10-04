CREATE TABLE command_journal (
    sequence_number BIGINT NOT NULL AUTO_INCREMENT,
    command_text VARCHAR(512) NOT NULL,
    PRIMARY KEY (sequence_number)
) ENGINE=InnoDB;
