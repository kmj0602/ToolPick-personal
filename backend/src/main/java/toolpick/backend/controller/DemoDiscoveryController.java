package toolpick.backend.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 아직 정확한 7일 비교 기록이 없는 신규 발견 저장소를 조회합니다.
 *
 * 사용자에게는 AI 분석이 완료된 저장소만 표시합니다.
 */
@RestController
@RequestMapping("/api/demo")
public class DemoDiscoveryController {

    private final JdbcTemplate jdbcTemplate;

    public DemoDiscoveryController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/discovery")
    public DiscoveryResponse getDiscovery() {

        // 가장 최근에 스타 스냅샷을 수집한 날짜를 확인합니다.
        LocalDate latestDate = jdbcTemplate.queryForObject(
            "SELECT MAX(snapshot_date) FROM star_snapshot",
            LocalDate.class
        );

        // 아직 수집된 스냅샷이 없다면 빈 목록을 반환합니다.
        if (latestDate == null) {
            return new DiscoveryResponse(null, List.of());
        }

        List<DiscoveryItem> items = jdbcTemplate.query(
            """
            SELECT
                r.full_name,
                r.html_url,
                c.summary_ko,
                first_seen.first_date,
                current_snapshot.stars

            FROM star_snapshot AS current_snapshot

            JOIN repo AS r
                ON r.id = current_snapshot.repo_id

            -- AI 분석 결과가 존재하는 저장소만 연결합니다.
            JOIN demo_repo_classification AS c
                ON c.repo_id = r.id

            -- 저장소별 최초 스냅샷 수집일을 확인합니다.
            JOIN (
                SELECT
                    repo_id,
                    MIN(snapshot_date) AS first_date
                FROM star_snapshot
                GROUP BY repo_id
            ) AS first_seen
                ON first_seen.repo_id = r.id

            WHERE current_snapshot.snapshot_date = ?

              -- 분류 보류된 저장소는 사용자에게 표시하지 않습니다.
              AND c.category_slug <> 'unknown'

              -- 요약이 없거나 공백뿐인 결과는 표시하지 않습니다.
              AND c.summary_ko IS NOT NULL
              AND TRIM(c.summary_ko) <> ''

              -- 정확히 7일 전 스냅샷이 없는 저장소를 조회합니다.
              AND NOT EXISTS (
                  SELECT 1
                  FROM star_snapshot AS base
                  WHERE base.repo_id = r.id
                    AND base.snapshot_date = ? - 7
              )

            ORDER BY
                first_seen.first_date DESC,
                current_snapshot.stars DESC,
                r.full_name

            LIMIT 10
            """,
            (rs, rowNum) -> new DiscoveryItem(
                rs.getString("full_name"),
                rs.getString("html_url"),
                rs.getString("summary_ko"),
                rs.getObject("first_date", LocalDate.class),
                rs.getInt("stars")
            ),
            latestDate,
            latestDate
        );

        return new DiscoveryResponse(latestDate, items);
    }

    public record DiscoveryResponse(
        LocalDate latestDate,
        List<DiscoveryItem> repositories
    ) {}

    public record DiscoveryItem(
        String fullName,
        String htmlUrl,
        String summaryKo,
        LocalDate firstSeen,
        int stars
    ) {}
}