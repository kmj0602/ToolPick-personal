package toolpick.backend.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BatchExecutionRepository {
    private final JdbcTemplate jdbcTemplate;

    public BatchExecutionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public long start(String jobName) {
        Long id = jdbcTemplate.queryForObject(
            "INSERT INTO batch_execution (job_name, status, analyzed_count) "
                + "VALUES (?, 'RUNNING', CASE WHEN ? = 'AI_ANALYSIS' THEN 0 ELSE NULL END) RETURNING id",
            Long.class, jobName, jobName
        );
        if (id == null) throw new IllegalStateException("배치 실행 이력 ID를 확인할 수 없습니다.");
        return id;
    }

    public void complete(long id, Integer searchedCount, Integer trackedCount, Integer analyzedCount) {
        int changed = jdbcTemplate.update("""
            UPDATE batch_execution
            SET status = 'SUCCESS', finished_at = CURRENT_TIMESTAMP,
                searched_count = ?, tracked_count = ?, analyzed_count = ?
            WHERE id = ? AND status = 'RUNNING'
            """, searchedCount, trackedCount, analyzedCount, id);
        if (changed != 1) throw new IllegalStateException("배치 성공 이력 갱신 실패: id=" + id);
    }

    /** 분석 결과 저장과 같은 트랜잭션에서 호출해야 합니다. */
    public void incrementAnalysisCount(long id) {
        int changed = jdbcTemplate.update("""
            UPDATE batch_execution
            SET analyzed_count = COALESCE(analyzed_count, 0) + 1
            WHERE id = ? AND job_name = 'AI_ANALYSIS' AND status = 'RUNNING'
            """, id);
        if (changed != 1) throw new IllegalStateException("분석 진행 이력 갱신 실패: id=" + id);
    }

    public Integer fail(long id, String errorType) {
        List<Integer> analyzedCounts = jdbcTemplate.queryForList("""
            UPDATE batch_execution
            SET status = 'FAILED', finished_at = CURRENT_TIMESTAMP, error_type = ?
            WHERE id = ? AND status = 'RUNNING'
            RETURNING analyzed_count
            """, Integer.class, errorType, id);
        if (analyzedCounts.size() != 1) throw new IllegalStateException("배치 실패 이력 갱신 실패: id=" + id);
        return analyzedCounts.getFirst();
    }
}
