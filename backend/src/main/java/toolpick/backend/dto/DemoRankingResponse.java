package toolpick.backend.dto;

/**
 * 저장소 순위 API 응답 한 건입니다.
 *
 * 필드명은 기존 프론트엔드와의 호환을 위해
 * 현재 API의 snake_case 형식을 유지합니다.
 */
public record DemoRankingResponse(
    String full_name,
    String category_slug,
    String summary_ko,
    String html_url,
    String start_date,
    String end_date,
    int comparison_days,
    int start_stars,
    int end_stars,
    int star_change
) {
}