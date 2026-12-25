-- Portable baseline schema (SQLite WAL dev, migratable to MariaDB/PostgreSQL)
CREATE TABLE players (
    uuid CHAR(36) PRIMARY KEY,
    username VARCHAR(16) NOT NULL,
    first_seen BIGINT NOT NULL,
    last_seen BIGINT NOT NULL
);

CREATE TABLE kits (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    combat_style VARCHAR(16) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT 1,
    items_json TEXT NOT NULL,
    armor_json TEXT NOT NULL
);

CREATE TABLE arenas (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    combat_style VARCHAR(16) NOT NULL,
    world_name VARCHAR(64) NOT NULL,
    bounds_json TEXT NOT NULL,
    spawns_json TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT 1,
    reset_policy VARCHAR(32) NOT NULL DEFAULT 'DIFF_LOG'
);

CREATE TABLE player_statistics (
    uuid CHAR(36) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    kills INT NOT NULL DEFAULT 0,
    deaths INT NOT NULL DEFAULT 0,
    wins INT NOT NULL DEFAULT 0,
    losses INT NOT NULL DEFAULT 0,
    kill_streak INT NOT NULL DEFAULT 0,
    best_kill_streak INT NOT NULL DEFAULT 0,
    win_streak INT NOT NULL DEFAULT 0,
    best_win_streak INT NOT NULL DEFAULT 0,
    total_matches INT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (uuid, mode),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE rankings (
    uuid CHAR(36) NOT NULL,
    queue_type VARCHAR(32) NOT NULL,
    rating INT NOT NULL DEFAULT 1000,
    peak_rating INT NOT NULL DEFAULT 1000,
    provisional_matches INT NOT NULL DEFAULT 0,
    tier VARCHAR(16) NOT NULL DEFAULT 'BRONZE',
    last_rated_at BIGINT NOT NULL,
    PRIMARY KEY (uuid, queue_type),
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE TABLE matches (
    id CHAR(36) PRIMARY KEY,
    mode VARCHAR(32) NOT NULL,
    queue_type VARCHAR(32) NOT NULL,
    combat_style VARCHAR(16) NOT NULL,
    arena_id VARCHAR(64) NOT NULL,
    started_at BIGINT NOT NULL,
    ended_at BIGINT,
    duration_ticks INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    winner_side INT,
    result_reason VARCHAR(32),
    validation_flags TEXT
);

CREATE TABLE match_participants (
    id CHAR(36) PRIMARY KEY,
    match_id CHAR(36) NOT NULL,
    uuid CHAR(36) NOT NULL,
    team_id INT NOT NULL,
    kit_id VARCHAR(64),
    kills INT NOT NULL DEFAULT 0,
    deaths INT NOT NULL DEFAULT 0,
    damage_dealt INT NOT NULL DEFAULT 0,
    damage_taken INT NOT NULL DEFAULT 0,
    rating_before INT,
    rating_delta INT,
    rating_after INT,
    disconnected BOOLEAN NOT NULL DEFAULT 0,
    FOREIGN KEY (match_id) REFERENCES matches(id) ON DELETE CASCADE,
    FOREIGN KEY (uuid) REFERENCES players(uuid),
    FOREIGN KEY (kit_id) REFERENCES kits(id)
);

CREATE TABLE punishments (
    id CHAR(36) PRIMARY KEY,
    uuid CHAR(36) NOT NULL,
    type VARCHAR(32) NOT NULL,
    reason TEXT,
    issued_by VARCHAR(64) NOT NULL,
    issued_at BIGINT NOT NULL,
    expires_at BIGINT,
    active BOOLEAN NOT NULL DEFAULT 1,
    evidence_ref TEXT,
    FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
);

CREATE INDEX idx_matches_started_at ON matches(started_at);
CREATE INDEX idx_matches_mode_status ON matches(mode, status);
CREATE INDEX idx_participants_match_id ON match_participants(match_id);
CREATE INDEX idx_participants_uuid_match ON match_participants(uuid, match_id);
CREATE INDEX idx_rankings_board ON rankings(queue_type, rating DESC);
CREATE INDEX idx_punishments_uuid_active ON punishments(uuid, active);
