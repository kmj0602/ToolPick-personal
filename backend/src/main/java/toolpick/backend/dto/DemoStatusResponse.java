package toolpick.backend.dto;

/**
 * 개인 개발 환경의 수집·분석·순위 현황입니다.
 */
public record DemoStatusResponse(
    String latest_snapshot_date,
    long total_repositories,
    long latest_snapshot_count,
    long analysis_record_count,
    long pending_analysis_count,
    long unknown_count,
    long ranking_eligible_count,
    long stale_batch_count,
    Long oldest_stale_batch_id
) {
}
