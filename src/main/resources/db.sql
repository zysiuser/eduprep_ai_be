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

-- ---------------------- assessment tables ----------------------
-- Run this once if assessment_answers already exists without the subject column.
-- If the table doesn't exist yet, the INSERT in InsightService will fail first —
-- create it manually or let the first assessment save trigger the column addition.
ALTER TABLE assessment_answers ADD COLUMN IF NOT EXISTS subject VARCHAR(50) NULL AFTER topic;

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

-- ------------------ topics ------------------
CREATE TABLE IF NOT EXISTS topics (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    subject           ENUM('CHEMISTRY','PHYSICS','BIOLOGY') NOT NULL,
    name              VARCHAR(255) NOT NULL,
    description       TEXT         DEFAULT NULL,
    difficulty_level  ENUM('EASY','MEDIUM','HARD') DEFAULT 'MEDIUM',
    total_mcqs        INT          DEFAULT 0,
    videos_available  INT          DEFAULT 0,
    video_url         VARCHAR(500) DEFAULT NULL,
    created_at        TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_topics_subject_name (subject, name),
    KEY idx_subject (subject)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Run this once if topics already existed before video_url was added.
ALTER TABLE topics ADD COLUMN IF NOT EXISTS video_url VARCHAR(500) DEFAULT NULL AFTER videos_available;

INSERT INTO topics (subject, name, description, difficulty_level, total_mcqs, videos_available) VALUES
('CHEMISTRY', 'Chemical Bonding',        'Ionic, covalent and metallic bonds, and molecular geometry.', 'MEDIUM', 120, 8),
('CHEMISTRY', 'Periodic Table',          'Trends in atomic properties across periods and groups.',       'EASY',   90,  6),
('CHEMISTRY', 'Organic Reactions',       'Mechanisms of substitution, addition and elimination.',        'HARD',   150, 10),
('CHEMISTRY', 'Thermodynamics',          'Enthalpy, entropy and free energy in chemical systems.',        'HARD',   110, 7),
('CHEMISTRY', 'Equilibrium',             'Chemical and ionic equilibrium, Le Chatelier''s principle.',    'MEDIUM', 100, 6),
('PHYSICS',   'Mechanics',               'Laws of motion, work, energy and power.',                       'MEDIUM', 140, 9),
('PHYSICS',   'Electromagnetism',        'Electric fields, magnetic fields and electromagnetic induction.','HARD',   130, 8),
('PHYSICS',   'Optics',                  'Reflection, refraction and wave nature of light.',              'EASY',   95,  6),
('PHYSICS',   'Thermodynamics',          'Heat, work and the laws of thermodynamics.',                    'MEDIUM', 105, 7),
('PHYSICS',   'Modern Physics',          'Photoelectric effect, atomic structure and nuclear physics.',   'HARD',   115, 8),
('BIOLOGY',   'Cell Biology',            'Structure and function of the cell and its organelles.',       'EASY',   100, 7),
('BIOLOGY',   'Genetics',                'Mendelian inheritance, DNA structure and gene expression.',     'HARD',   135, 9),
('BIOLOGY',   'Human Physiology',        'Organ systems and their regulatory mechanisms.',                'MEDIUM', 145, 10),
('BIOLOGY',   'Ecology',                 'Ecosystems, biodiversity and environmental interactions.',       'EASY',   85,  5),
('BIOLOGY',   'Plant Physiology',        'Photosynthesis, respiration and plant hormones.',               'MEDIUM', 95,  6)
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- Sample lecture videos. video_url stores just the filename, resolved from
-- src/main/resources/videos/ (NOT static/ — not directly web-accessible).
-- Served in chunks via GET /api/topics/{id}/video, see TopicService#streamVideo.
UPDATE topics SET video_url = 'optics.mp4' WHERE subject = 'PHYSICS' AND name = 'Optics';
UPDATE topics SET video_url = 'mechanics.mp4' WHERE subject = 'PHYSICS' AND name = 'Mechanics';
