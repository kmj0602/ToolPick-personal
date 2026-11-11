-- 저장소별 마지막 실패와 자동 재시도 상태. 기존 분석 결과는 변경하지 않습니다.
CREATE TABLE analysis_retry (
    repo_id BIGINT PRIMARY KEY REFERENCES repo(id) ON DELETE CASCADE,
    failure_count INTEGER NOT NULL CHECK (failure_count >= 1),
    error_type VARCHAR(40) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('WAITING', 'EXHAUSTED', 'RESOLVED')),
    last_failed_at TIMESTAMPTZ NOT NULL,
    next_retry_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((status = 'WAITING' AND next_retry_at IS NOT NULL)
        OR (status IN ('EXHAUSTED', 'RESOLVED') AND next_retry_at IS NULL))
);
CREATE INDEX idx_analysis_retry_waiting ON analysis_retry (next_retry_at)
    WHERE status = 'WAITING';
