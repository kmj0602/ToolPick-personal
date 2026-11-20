package toolpick.backend.dto;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/** 필드명은 기존 웹 상세 API의 응답 형식을 따릅니다. */
public record DemoRepositoryDetail(
    String fullName,
    String htmlUrl,
    @Schema(nullable = true) String categorySlug,
    @Schema(nullable = true) String summaryKo,
    @Schema(nullable = true) LocalDate firstSeen,
    @Schema(nullable = true) LocalDate latestDate,
    @Schema(nullable = true) LocalDate startDate,
    @Schema(nullable = true) Integer currentStars,
    @Schema(nullable = true) Integer weeklyChange
) {}
