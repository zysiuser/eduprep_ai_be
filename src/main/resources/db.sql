-- ============================================================
--  BE — MySQL schema
--  Run this against MySQL 8.x before starting the app with the
--  default (MySQL) profile. With spring.jpa.hibernate.ddl-auto=update
--  Hibernate can also create these automatically.
-- ============================================================

CREATE DATABASE IF NOT EXISTS be_db
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE be_db;

-- ---------------------- users ----------------------
CREATE TABLE IF NOT EXISTS users (
    id              BIGINT          NOT NULL AUTO_INCREMENT,
    google_id       VARCHAR(255)    DEFAULT NULL,
    name            VARCHAR(255)    DEFAULT NULL,
    email           VARCHAR(255)    NOT NULL,
    profile_picture TEXT            DEFAULT NULL,
    role            VARCHAR(50)     DEFAULT 'USER',
    status          VARCHAR(50)     DEFAULT 'ACTIVE',
    created_at      TIMESTAMP       NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    created_by      VARCHAR(255)    DEFAULT NULL,
    updated_by      VARCHAR(255)    DEFAULT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ------------------ refresh_tokens ------------------
CREATE TABLE IF NOT EXISTS refresh_tokens (
    id          BIGINT          NOT NULL AUTO_INCREMENT,
    token       VARCHAR(512)    NOT NULL,
    user_id     BIGINT          NOT NULL,
    expiry_date TIMESTAMP       NOT NULL,
    revoked     TINYINT(1)      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_tokens_token (token),
    KEY idx_refresh_tokens_user (user_id),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
