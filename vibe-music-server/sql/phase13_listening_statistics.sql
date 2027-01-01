-- MySQL 8.0. Additive and safe to run again. No historical time is estimated.
-- One cumulative receipt per user, playback attempt and Asia/Shanghai calendar day,
-- rather than one row per heartbeat. Retrying an older snapshot cannot add time.
CREATE TABLE IF NOT EXISTS tb_listening_session (
    user_id          BIGINT      NOT NULL,
    listen_date      DATE        NOT NULL COMMENT '北京时间自然日',
    play_id          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    song_id          BIGINT      NOT NULL,
    listened_seconds INT         NOT NULL DEFAULT 0,
    effective_play   TINYINT     NOT NULL DEFAULT 0 COMMENT '本次播放在当天达到有效门槛时为 1',
    updated_at       DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, listen_date, play_id),
    KEY idx_listening_session_song (song_id),
    CONSTRAINT fk_listening_session_user FOREIGN KEY (user_id) REFERENCES tb_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_listening_session_song FOREIGN KEY (song_id) REFERENCES tb_song(id) ON DELETE CASCADE,
    CONSTRAINT ck_listening_seconds CHECK (listened_seconds BETWEEN 0 AND 86400),
    CONSTRAINT ck_listening_effective CHECK (effective_play IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人听歌统计的累计播放回执';
