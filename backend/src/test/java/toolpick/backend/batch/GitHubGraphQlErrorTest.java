package toolpick.backend.batch;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * GitHub GraphQL 응답 오류 처리 테스트입니다.
 *
 * 실제 GitHub API와 DB는 사용하지 않습니다.
 */
class GitHubGraphQlErrorTest {

    @Test
    void noErrors_allowsResponse() {
        Map<String, Object> data = Map.of(
            "r0",
            Map.of(
                "databaseId", 123L,
                "stargazerCount", 100
            )
        );

        assertDoesNotThrow(() ->
            GitHubCollectionBatch.validateGraphQlErrors(
                null,
                data,
                1
            )
        );
    }

    @Test
    void repositoryNotFound_allowsOtherResults() {
        // Map.of는 null 값을 허용하지 않으므로 HashMap을 사용합니다.
        Map<String, Object> data = new HashMap<>();

        data.put(
            "r0",
            Map.of(
                "databaseId", 123L,
                "stargazerCount", 100
            )
        );

        data.put("r1", null);

        List<Map<String, Object>> errors = List.of(
            Map.of(
                "type", "NOT_FOUND",
                "path", List.of("r1")
            )
        );

        assertDoesNotThrow(() ->
            GitHubCollectionBatch.validateGraphQlErrors(
                errors,
                data,
                2
            )
        );
    }

    @Test
    void rateLimitError_stopsCollection() {
        Map<String, Object> data = new HashMap<>();
        data.put("r0", null);

        List<Map<String, Object>> errors = List.of(
            Map.of(
                "type", "RATE_LIMITED",
                "path", List.of("r0")
            )
        );

        assertThrows(
            IllegalStateException.class,
            () -> GitHubCollectionBatch.validateGraphQlErrors(
                errors,
                data,
                1
            )
        );
    }

    @Test
    void unknownAlias_stopsCollection() {
        Map<String, Object> data = new HashMap<>();
        data.put("r5", null);

        List<Map<String, Object>> errors = List.of(
            Map.of(
                "type", "NOT_FOUND",
                "path", List.of("r5")
            )
        );

        // 요청한 저장소가 1개라면 유효한 별칭은 r0뿐입니다.
        assertThrows(
            IllegalStateException.class,
            () -> GitHubCollectionBatch.validateGraphQlErrors(
                errors,
                data,
                1
            )
        );
    }

    @Test
    void notFoundWithNonNullData_stopsCollection() {
        Map<String, Object> data = Map.of(
            "r0",
            Map.of(
                "databaseId", 123L,
                "stargazerCount", 100
            )
        );

        List<Map<String, Object>> errors = List.of(
            Map.of(
                "type", "NOT_FOUND",
                "path", List.of("r0")
            )
        );

        assertThrows(
            IllegalStateException.class,
            () -> GitHubCollectionBatch.validateGraphQlErrors(
                errors,
                data,
                1
            )
        );
    }
}