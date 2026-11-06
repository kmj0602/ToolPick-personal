package toolpick.backend.repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import toolpick.backend.dto.DemoRankingResponse;

/**
 * 저장소 순위 조회에 필요한 SQL을 실행합니다.
 *
 * SQL 파일:
 * - db/demo_ranking.sql
 * - db/demo_category_ranking.sql
 */
@Repository
public class DemoRankingRepository {

    /**
     * SQL 결과 한 행을 순위 응답 DTO 한 건으로 변환합니다.
     */
    private static final RowMapper<DemoRankingResponse> RANKING_ROW_MAPPER =
        DemoRankingRepository::mapRankingRow;

    private final JdbcTemplate jdbcTemplate;
    private final String rankingSql;
    private final String categoryRankingSql;

    public DemoRankingRepository(
        JdbcTemplate jdbcTemplate
    ) throws IOException {

        this.jdbcTemplate = jdbcTemplate;

        this.rankingSql = new ClassPathResource(
            "db/demo_ranking.sql"
        ).getContentAsString(StandardCharsets.UTF_8);

        this.categoryRankingSql = new ClassPathResource(
            "db/demo_category_ranking.sql"
        ).getContentAsString(StandardCharsets.UTF_8);
    }

    /**
     * 전체 저장소 순위를 조회합니다.
     */
    public List<DemoRankingResponse> findRankings() {
        return jdbcTemplate.query(
            rankingSql,
            RANKING_ROW_MAPPER
        );
    }

    /**
     * 특정 카테고리의 저장소 순위를 조회합니다.
     *
     * SQL의 ? 자리에 categorySlug를 바인딩합니다.
     */
    public List<DemoRankingResponse> findRankingsByCategory(
        String categorySlug
    ) {
        return jdbcTemplate.query(
            categoryRankingSql,
            RANKING_ROW_MAPPER,
            categorySlug
        );
    }

    /**
     * SQL 결과의 컬럼 이름과 DTO 필드를 연결합니다.
     */
    private static DemoRankingResponse mapRankingRow(
        ResultSet resultSet,
        int rowNumber
    ) throws SQLException {

        return new DemoRankingResponse(
            resultSet.getString("full_name"),
            resultSet.getString("category_slug"),
            resultSet.getString("summary_ko"),
            resultSet.getString("html_url"),
            resultSet.getString("start_date"),
            resultSet.getString("end_date"),
            resultSet.getInt("comparison_days"),
            resultSet.getInt("start_stars"),
            resultSet.getInt("end_stars"),
            resultSet.getInt("star_change")
        );
    }
}