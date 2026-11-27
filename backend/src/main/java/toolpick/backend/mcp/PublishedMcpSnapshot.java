package toolpick.backend.mcp;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import toolpick.backend.dto.DemoRankingResponse;
import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.service.DemoRankingService;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class PublishedMcpSnapshot {
    private static final Logger log = LoggerFactory.getLogger(PublishedMcpSnapshot.class);
    private static final long CACHE_NANOS = Duration.ofMinutes(1).toNanos();
    private static final int MAX_BYTES = 1_000_000;
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private final RestClient client;
    private final URI snapshotUri;
    private Snapshot cached;
    private long refreshAt = System.nanoTime();

    PublishedMcpSnapshot(URI snapshotUri) {
        this.snapshotUri = snapshotUri;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    List<DemoRankingResponse> rankings(String category) {
        if (!"all".equals(category) && !DemoRankingService.RANKED_CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("지원하지 않는 카테고리입니다.");
        }
        return snapshot().rankings().get(category);
    }

    Optional<DemoRepositoryDetail> detail(String fullName) {
        return Optional.ofNullable(snapshot().details().get(fullName));
    }

    private synchronized Snapshot snapshot() {
        if (System.nanoTime() - refreshAt >= 0) {
            try {
                cached = fetch();
            } catch (RestClientException | JacksonException error) {
                cached = null;
                log.warn("공개 MCP 게시본 조회 실패: {}", error.getClass().getSimpleName());
            }
            refreshAt = System.nanoTime() + CACHE_NANOS;
        }
        if (cached == null) {
            throw new IllegalStateException("공개 게시본을 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
        return cached;
    }

    private Snapshot fetch() {
        return client.get().uri(snapshotUri).exchange((request, response) -> {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new RestClientException("공개 게시본 HTTP 응답 오류");
            }
            byte[] bytes = response.getBody().readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new RestClientException("공개 게시본 크기 초과");
            Snapshot data = MAPPER.readValue(bytes, Snapshot.class);
            if (data == null || data.rankings() == null || data.details() == null
                || data.rankings().get("all") == null
                || DemoRankingService.RANKED_CATEGORIES.stream().anyMatch(key -> data.rankings().get(key) == null)) {
                throw new RestClientException("공개 게시본 형식 오류");
            }
            return data;
        });
    }

    private record Snapshot(Map<String, List<DemoRankingResponse>> rankings, Map<String, DemoRepositoryDetail> details) {}
}
