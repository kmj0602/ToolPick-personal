package toolpick.backend.batch;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import toolpick.backend.repository.GitHubCollectionRepository;
import toolpick.backend.service.GitHubCollectionService;
import toolpick.backend.service.BatchExecutionService;

/**
 * GitHub 저장소 정보와 날짜별 스타 수를 수집하는 수동 배치입니다.
 *
 * 수집 대상:
 * 최근 및 분야별 검색 결과에서 신규 저장소를 하루 최대 10개 선택합니다.
 * 기존에 저장된 저장소는 별도로 계속 추적합니다.
 *
 * 실행 조건:
 * toolpick.collection.enabled=true
 */
@Component
@ConditionalOnExpression("'${toolpick.collection.enabled:false}' == 'true' || '${toolpick.pipeline.enabled:false}' == 'true'")
public class GitHubCollectionBatch implements ApplicationRunner {

    private static final Logger log =
        LoggerFactory.getLogger(GitHubCollectionBatch.class);

    private static final ZoneId SEOUL =
        ZoneId.of("Asia/Seoul");

    // 선택 상한은 중복 제거 전 기준입니다.
    private static final int PAGE_SIZE = 100;
    private static final int POPULAR_LIMIT = 10;
    private static final int RECENT_LIMIT = 30;
    private static final int TOPIC_LIMIT = 100;

    // topic은 검색용 힌트이며, Gemini의 최종 분류와 다를 수 있습니다.
    private static final List<TopicGroup> DISCOVERY_TOPICS = List.of(
        new TopicGroup("ai-agent", "ai-agents"),
        new TopicGroup("dev-tools", "developer-tools"),
        new TopicGroup("frontend", "frontend"),
        new TopicGroup("backend", "backend"),
        new TopicGroup("data", "data-science"),
        new TopicGroup("devops", "devops"),
        new TopicGroup("security", "security"),
        new TopicGroup("productivity", "productivity")
    );

    // 신규 후보 검색 기본값은 일단 보수적으로 설정하며 필요할 때 조정합니다.
    @Value("${toolpick.collection.discovery.enabled:true}")
    private boolean discoveryEnabled;

    @Value("${toolpick.collection.discovery.created-within-days:90}")
    private int createdWithinDays;

    @Value("${toolpick.collection.discovery.pushed-within-days:30}")
    private int pushedWithinDays;

    @Value("${toolpick.collection.discovery.min-stars:30}")
    private int discoveryMinStars;

    @Value("${toolpick.collection.discovery.max-results:100}")
    private int discoveryMaxResults;

    // 같은 날짜의 첫 스냅샷을 기준으로 신규 등록량을 제한합니다.
    @Value("${toolpick.collection.discovery.daily-new-limit:10}")
    private int dailyNewLimit;

    // 기존 저장소는 GraphQL 요청 하나에 최대 50개씩 조회
    private static final int GRAPHQL_CHUNK_SIZE = 50;

    private final JdbcTemplate jdbcTemplate;
    private final RestClient restClient;

    private final GitHubCollectionRepository collectionRepository;
    private final GitHubCollectionService collectionService;
    private final BatchExecutionService executionService;

    @Value("${GITHUB_API_TOKEN:}")
    private String githubToken;

    public GitHubCollectionBatch(
        JdbcTemplate jdbcTemplate,
        GitHubCollectionRepository collectionRepository,
        GitHubCollectionService collectionService,
        BatchExecutionService executionService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.collectionRepository = collectionRepository;
        this.collectionService = collectionService;
        this.executionService = executionService;

        this.restClient = RestClient.create(
            "https://api.github.com"
        );
    }

    @Value("${toolpick.pipeline.enabled:false}")
    private boolean pipelineEnabled;

    @Override
    public void run(ApplicationArguments args) {
        // 통합 실행에서는 DailyPipelineBatch가 순서를 제어합니다.
        if (!pipelineEnabled) {
            execute();
        }
    }

    public void execute() {

        validateGithubToken();

        String databaseName = jdbcTemplate.queryForObject(
            "SELECT current_database()",
            String.class
        );

        // 지정한 개인 DB에 연결된 경우에만 수집합니다.
        if (!"toolpick_DB".equals(databaseName)) {
            throw new IllegalStateException(
                "수집 대상 DB가 toolpick_DB가 아닙니다. "
                    + "현재 DB: " + databaseName
            );
        }

        LocalDate snapshotDate = LocalDate.now(SEOUL);
        long executionId = executionService.startCollection();
        CollectionResult result;
        try {
            log.info("GitHub 저장소 수집 시작: database={}, date={}", databaseName, snapshotDate);
            result = collect(snapshotDate);
        } catch (RuntimeException e) {
            executionService.recordFailure(executionId, e);
            log.error("GitHub 수집 중단: 오류 종류={}", e.getClass().getSimpleName());
            throw e;
        }
        // 수집이 성공해도 이력 DB 갱신 실패는 상위로 전달합니다.
        executionService.completeCollection(executionId, snapshotDate, result.searchedCount(), result.trackedCount());
        log.info("GitHub 저장소 수집 완료: date={}, 검색 저장={}개, 추가 추적={}개",
            snapshotDate, result.searchedCount(), result.trackedCount());
    }

    private CollectionResult collect(LocalDate snapshotDate) {
        // 1. 후보 검색: 각 검색은 최대 한 페이지를 요청합니다.
        List<Map<String, Object>> popular = selectFirst(
            fetchRepositories("stars:>=100 archived:false fork:false", 1),
            POPULAR_LIMIT
        );
        if (popular.isEmpty()) {
            throw new IllegalStateException("인기 저장소 검색 결과가 비어 있습니다.");
        }

        List<Map<String, Object>> recent = List.of();
        if (discoveryEnabled) {
            if (createdWithinDays < 1 || pushedWithinDays < 1
                || discoveryMinStars < 1 || discoveryMaxResults < 1
                || discoveryMaxResults > 200) {
                throw new IllegalStateException(
                    "신규 후보 검색 설정을 확인하세요: 기간과 스타 수는 1 이상, "
                        + "최대 건수는 1~200이어야 합니다."
                );
            }
            String discoveryQuery =
                "stars:>=%d created:>=%s pushed:>=%s archived:false fork:false"
                    .formatted(discoveryMinStars,
                        snapshotDate.minusDays(createdWithinDays),
                        snapshotDate.minusDays(pushedWithinDays));
            // 기존 설정이 30보다 작으면 그 값을 존중합니다.
            recent = selectFirst(fetchRepositories(discoveryQuery, 1),
                Math.min(discoveryMaxResults, RECENT_LIMIT));
        }

        // 각 주제를 매일 한 번 검색합니다. 검색 결과가 20개 미만이어도
        // 다른 페이지나 조건으로 자동 보충하지 않습니다.
        // discovery.enabled=false면 신규 검색과 분야별 검색이 모두 꺼집니다.
        List<Map<String, Object>> topicCandidates = new ArrayList<>();
        List<List<Map<String, Object>>> candidateGroups = new ArrayList<>();
        candidateGroups.add(recent);
        if (discoveryEnabled) {
            for (TopicGroup group : DISCOVERY_TOPICS) {
                String topicQuery =
                    "topic:%s stars:>=%d created:>=%s pushed:>=%s archived:false fork:false"
                        .formatted(group.topic(), discoveryMinStars,
                            snapshotDate.minusDays(createdWithinDays),
                            snapshotDate.minusDays(pushedWithinDays));
                List<Map<String, Object>> selected = selectFirst(
                    fetchRepositories(topicQuery, 1), TOPIC_LIMIT
                );
                topicCandidates.addAll(selected);
                candidateGroups.add(selected);
                log.info("분야별 후보 검색: 분야={}, topic={}, 선택={}개",
                    group.category(), group.topic(), selected.size());
            }
        }

        if (dailyNewLimit < 0) {
            throw new IllegalStateException("일일 신규 저장소 상한은 0 이상이어야 합니다.");
        }

        // 기존 저장소와 새 후보를 GitHub ID로 구분합니다.
        Set<Long> existingIds = new HashSet<>();
        collectionRepository.findAllRepositories().forEach(row -> existingIds.add(row.githubId()));

        // 이미 오늘 처음 기록한 저장소도 상한에 포함합니다.
        Integer alreadyDiscovered = jdbcTemplate.queryForObject("""
            SELECT COUNT(*) FROM (
                SELECT repo_id
                FROM star_snapshot
                GROUP BY repo_id
                HAVING MIN(snapshot_date) = ?
            ) AS first_snapshots
            """, Integer.class, snapshotDate);
        int todayCount = alreadyDiscovered == null ? 0 : alreadyDiscovered;
        int remaining = Math.max(0, dailyNewLimit - todayCount);

        Map<Long, Map<String, Object>> unique = new LinkedHashMap<>();
        // 인기 후보 중 기존 저장소는 검색 결과를 이용해 갱신합니다.
        // 기존 저장소 전체는 뒤의 GraphQL 추적 경로에서 누락 없이 처리합니다.
        for (Map<String, Object> item : popular) {
            Map<Long, Map<String, Object>> one = new LinkedHashMap<>();
            putUniqueRepository(one, item);
            Long id = one.keySet().iterator().next();
            if (existingIds.contains(id)) {
                unique.putIfAbsent(id, item);
            }
        }

        // 최근 후보와 분야별 후보를 번갈아 살펴 편중을 줄입니다.
        // 이미 DB에 존재하거나 다른 검색에서 선택된 후보는 건너뜁니다.
        int selectedNew = 0;
        for (int index = 0; index < PAGE_SIZE && selectedNew < remaining; index++) {
            for (List<Map<String, Object>> group : candidateGroups) {
                if (index >= group.size() || selectedNew >= remaining) {
                    continue;
                }
                Map<String, Object> item = group.get(index);
                Map<Long, Map<String, Object>> one = new LinkedHashMap<>();
                putUniqueRepository(one, item);
                Long id = one.keySet().iterator().next();
                if (!existingIds.contains(id) && !unique.containsKey(id)) {
                    unique.put(id, item);
                    selectedNew++;
                }
            }
        }
        List<Map<String, Object>> repositories = new ArrayList<>(unique.values());
        log.info("신규 발견 상한: 오늘 기수집={}개, 이번 선택={}개, 목표={}개, 검색 저장={}개",
            todayCount, selectedNew, dailyNewLimit, repositories.size());
        // 신규 후보가 없더라도 기존 저장소 추적은 계속합니다.

        // 2. 이번 검색 결과의 GitHub 저장소 ID를 모읍니다.
        Set<Long> searchedGithubIds =
            extractGithubIds(repositories);

        // 3. 검색 결과에서 빠진 기존 DB 저장소를 찾습니다.
        List<TrackedRepository> missingRepositories =
            findMissingRepositories(searchedGithubIds);

        log.info(
            "기존 저장소 추가 추적 대상: {}개",
            missingRepositories.size()
        );

        // 4. 기존 저장소를 GraphQL로 조회합니다.
        // 외부 API 호출은 DB 트랜잭션 밖에서 수행합니다.
        List<TrackedSnapshot> trackedSnapshots =
            fetchTrackedSnapshots(missingRepositories);

        // 5. 검색 결과를 저장합니다.
        int searchedCount =
            collectionService.saveSearchResults(
                repositories,
                snapshotDate
            );

        // 6. 배치 내부 결과를 서비스가 사용하는 형식으로 변환합니다.
        List<GitHubCollectionService.TrackedSnapshot> snapshotsToSave =
            trackedSnapshots.stream()
                .map(snapshot ->
                    new GitHubCollectionService.TrackedSnapshot(
                        snapshot.repoId(),
                        snapshot.stars()
                    )
                )
                .toList();

        // 7. 검색에서 빠진 기존 저장소의 스타 기록을 저장합니다.
        int trackedCount =
            collectionService.saveTrackedSnapshots(
                snapshotsToSave,
                snapshotDate
            );

        return new CollectionResult(searchedCount, trackedCount);
    }

    private record CollectionResult(int searchedCount, int trackedCount) {
    }

    /**
     * GitHub 토큰이 설정되어 있는지 확인합니다.
     */
    private void validateGithubToken() {

        if (githubToken == null || githubToken.isBlank()) {
            throw new IllegalStateException(
                "GITHUB_API_TOKEN 환경변수가 설정되지 않았습니다."
            );
        }
    }

    /**
     * 지정된 검색 조건에 맞는 저장소를 총 스타 수 내림차순으로 조회합니다.
     * 후보군별 선택 개수 제한은 호출하는 쪽에서 적용합니다.
     */
    private List<Map<String, Object>> fetchRepositories(String searchQuery, int maxPages) {

        List<Map<String, Object>> allItems =
            new ArrayList<>();

        for (int page = 1; page <= maxPages; page++) {

            final int requestedPage = page;

            @SuppressWarnings("unchecked")
            Map<String, Object> response = restClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/search/repositories")
                    .queryParam(
                        "q",
                        searchQuery
                    )
                    .queryParam("sort", "stars")
                    .queryParam("order", "desc")
                    .queryParam("per_page", PAGE_SIZE)
                    .queryParam("page", requestedPage)
                    .build())
                .header(
                    "Accept",
                    "application/vnd.github+json"
                )
                .header(
                    "User-Agent",
                    "ToolPick-Collector"
                )
                .header(
                    "Authorization",
                    "Bearer " + githubToken
                )
                .retrieve()
                .body(Map.class);

            if (response == null) {
                throw new IllegalStateException(
                    "GitHub API 응답이 비어 있습니다."
                );
            }

            if (Boolean.TRUE.equals(
                response.get("incomplete_results")
            )) {
                throw new IllegalStateException(
                    "GitHub 검색 결과가 불완전하여 "
                        + "저장을 중단합니다."
                );
            }

            Object itemsValue = response.get("items");

            if (!(itemsValue instanceof List<?> rawItems)) {
                throw new IllegalStateException(
                    "GitHub API 응답에 items 목록이 없습니다."
                );
            }

            for (Object item : rawItems) {

                if (!(item instanceof Map<?, ?> rawMap)) {
                    throw new IllegalStateException(
                        "GitHub 저장소 데이터 형식이 "
                            + "올바르지 않습니다."
                    );
                }

                @SuppressWarnings("unchecked")
                Map<String, Object> repository =
                    (Map<String, Object>) rawMap;

                allItems.add(repository);
            }

            log.info(
                "GitHub 검색 페이지 조회 완료: page={}, count={}",
                page,
                rawItems.size()
            );

            if (rawItems.size() < PAGE_SIZE) {
                break;
            }
        }

        return allItems;
    }

    /** 검색 순서를 유지하면서 후보군 상한까지만 선택합니다. */
    private List<Map<String, Object>> selectFirst(
        List<Map<String, Object>> items, int limit
    ) {
        return new ArrayList<>(items.subList(0, Math.min(items.size(), limit)));
    }

    private void putUniqueRepository(
        Map<Long, Map<String, Object>> unique,
        Map<String, Object> repository
    ) {
        Object id = repository.get("id");
        if (!(id instanceof Number number) || number.longValue() <= 0) {
            throw new IllegalStateException("검색 결과의 GitHub ID가 올바르지 않습니다.");
        }
        unique.putIfAbsent(number.longValue(), repository);
    }

    /**
     * 검색 결과에서 GitHub 저장소 ID를 추출합니다.
     */
    private Set<Long> extractGithubIds(
        List<Map<String, Object>> repositories
    ) {

        Set<Long> githubIds = new HashSet<>();

        for (Map<String, Object> repository : repositories) {

            Object idValue = repository.get("id");

            if (!(idValue instanceof Number idNumber)) {
                throw new IllegalStateException(
                    "GitHub 검색 결과에 올바른 저장소 ID가 없습니다."
                );
            }

            githubIds.add(idNumber.longValue());
        }

        return githubIds;
    }

    /**
     * 기존 DB 저장소 중 이번 검색 결과에 없는 저장소를 찾습니다.
     */
    private List<TrackedRepository> findMissingRepositories(
        Set<Long> searchedGithubIds
    ) {
        return collectionRepository.findAllRepositories()
            .stream()
            .filter(repository ->
                !searchedGithubIds.contains(
                    repository.githubId()
                )
            )
            .map(repository ->
                new TrackedRepository(
                    repository.repoId(),
                    repository.githubId(),
                    repository.fullName()
                )
            )
            .toList();
    }

    /**
     * 검색 결과에서 빠진 기존 저장소를 GraphQL로 묶어 조회합니다.
     *
     * 응답의 GitHub ID가 DB에 저장된 ID와 일치할 때만
     * 스타 기록을 저장 대상으로 반환합니다.
     */
    private List<TrackedSnapshot> fetchTrackedSnapshots(
        List<TrackedRepository> repositories
    ) {

        List<TrackedSnapshot> snapshots =
            new ArrayList<>();

        for (
            int from = 0;
            from < repositories.size();
            from += GRAPHQL_CHUNK_SIZE
        ) {

            int to = Math.min(
                from + GRAPHQL_CHUNK_SIZE,
                repositories.size()
            );

            List<TrackedRepository> chunk =
                repositories.subList(from, to);

            StringBuilder query =
                new StringBuilder("query(");

            Map<String, Object> variables =
                new HashMap<>();

            // GraphQL 변수 선언 및 값 설정
            for (int i = 0; i < chunk.size(); i++) {

                if (i > 0) {
                    query.append(", ");
                }

                query.append("$owner")
                    .append(i)
                    .append(": String!, $name")
                    .append(i)
                    .append(": String!");

                TrackedRepository repository = chunk.get(i);
                String fullName = repository.fullName();

                if (fullName == null) {
                    throw new IllegalStateException(
                        "저장소 이름이 없습니다. repoId="
                            + repository.repoId()
                    );
                }

                String[] parts = fullName.split("/", -1);

                if (parts.length != 2
                    || parts[0].isBlank()
                    || parts[1].isBlank()) {

                    throw new IllegalStateException(
                        "저장소 이름 형식이 올바르지 않습니다. repoId="
                            + repository.repoId()
                    );
                }

                variables.put("owner" + i, parts[0]);
                variables.put("name" + i, parts[1]);
            }

            query.append(") {");

            // r0, r1 등의 별칭으로 여러 저장소를 조회합니다.
            for (int i = 0; i < chunk.size(); i++) {

                query.append(" r")
                    .append(i)
                    .append(": repository(owner: $owner")
                    .append(i)
                    .append(", name: $name")
                    .append(i)
                    .append(") { databaseId stargazerCount }");
            }

            query.append(" }");

            @SuppressWarnings("unchecked")
            Map<String, Object> response = restClient.post()
                .uri("/graphql")
                .header(
                    "Accept",
                    "application/vnd.github+json"
                )
                .header(
                    "User-Agent",
                    "ToolPick-Collector"
                )
                .header(
                    "Authorization",
                    "Bearer " + githubToken
                )
                .body(
                    Map.of(
                        "query", query.toString(),
                        "variables", variables
                    )
                )
                .retrieve()
                .body(Map.class);

            if (response == null) {
                throw new IllegalStateException(
                    "GitHub GraphQL 응답이 비어 있습니다."
                );
            }

            // data가 없는 전체 실패는 저장 전에 중단합니다.
            if (!(response.get("data") instanceof Map<?, ?> data)) {
                throw new IllegalStateException(
                    "GitHub GraphQL 응답에 유효한 data가 없어 "
                        + "수집을 중단합니다."
                );
            }

            // 특정 저장소의 NOT_FOUND만 부분 실패로 허용합니다.
            validateGraphQlErrors(
                response.get("errors"),
                data,
                chunk.size()
            );

            for (int i = 0; i < chunk.size(); i++) {

                TrackedRepository expected = chunk.get(i);
                String alias = "r" + i;
                if (!data.containsKey(alias)) {
                    throw new IllegalStateException(
                        "GitHub GraphQL 응답에 요청한 저장소가 누락되었습니다: "
                            + "repoId=" + expected.repoId() + ", alias=" + alias
                    );
                }

                Object value = data.get(alias);
                if (value == null) {
                    log.warn(
                        "기존 저장소를 조회하지 못해 건너뜁니다: "
                            + "repoId={}",
                        expected.repoId()
                    );
                    continue;
                }
                if (!(value instanceof Map<?, ?> repoData)) {
                    throw new IllegalStateException(
                        "GitHub GraphQL 저장소 응답 형식이 올바르지 않습니다: "
                            + "repoId=" + expected.repoId() + ", alias=" + alias
                    );
                }

                Object githubIdValue =
                    repoData.get("databaseId");

                Object starsValue =
                    repoData.get("stargazerCount");

                if (!(githubIdValue instanceof Number githubIdNumber)
                    || !(starsValue instanceof Number starsNumber)) {

                    throw new IllegalStateException(
                        "GitHub GraphQL 저장소 정보가 "
                            + "올바르지 않습니다. repoId="
                            + expected.repoId()
                    );
                }

                // 이름이 다른 저장소에 재사용된 경우를 방지합니다.
                if (githubIdNumber.longValue()
                    != expected.githubId()) {

                    log.warn(
                        "GitHub ID가 달라 저장하지 않습니다: "
                            + "repoId={}",
                        expected.repoId()
                    );
                    continue;
                }

                int stars = starsNumber.intValue();

                if (stars < 0) {
                    throw new IllegalStateException(
                        "스타 수가 올바르지 않습니다. repoId="
                            + expected.repoId()
                    );
                }

                snapshots.add(
                    new TrackedSnapshot(
                        expected.repoId(),
                        stars
                    )
                );
            }

            log.info(
                "기존 저장소 GraphQL 조회 완료: "
                    + "요청={}개, 누적 성공={}개",
                chunk.size(),
                snapshots.size()
            );
        }

        return snapshots;
    }

    /**
     * GraphQL 응답의 오류를 검사합니다.
     *
     * 특정 저장소 별칭에 대한 NOT_FOUND이고
     * 해당 저장소 데이터가 null인 경우에만 부분 실패로 허용합니다.
     *
     * 그 외 오류는 한도 초과·인증·쿼리 오류 등일 수 있으므로
     * 전체 수집을 중단합니다.
     */
    static void validateGraphQlErrors(
        Object errorsValue,
        Map<?, ?> data,
        int chunkSize
    ) {
        if (errorsValue == null) {
            return;
        }

        if (!(errorsValue instanceof List<?> errors)) {
            throw new IllegalStateException(
                "GitHub GraphQL 오류 응답 형식이 올바르지 않습니다."
            );
        }

        for (Object errorValue : errors) {

            if (!(errorValue instanceof Map<?, ?> error)) {
                throw new IllegalStateException(
                    "GitHub GraphQL 오류 항목 형식이 "
                        + "올바르지 않습니다."
                );
            }

            Object typeValue = error.get("type");

            if (typeValue == null
                && error.get("extensions")
                    instanceof Map<?, ?> extensions) {

                typeValue = extensions.get("type");
            }

            Object pathValue = error.get("path");

            if (!"NOT_FOUND".equals(typeValue)
                || !(pathValue instanceof List<?> path)
                || path.size() != 1
                || !(path.get(0) instanceof String alias)) {

                throw new IllegalStateException(
                    "GitHub GraphQL 요청 오류로 수집을 중단합니다. "
                        + "API 사용 제한과 인증 상태를 확인하세요."
                );
            }

            boolean knownAlias = false;

            for (int i = 0; i < chunkSize; i++) {

                if (("r" + i).equals(alias)) {
                    knownAlias = true;
                    break;
                }
            }

            if (!knownAlias
                || !data.containsKey(alias)
                || data.get(alias) != null) {

                throw new IllegalStateException(
                    "GitHub GraphQL 부분 오류의 대상이 명확하지 않아 "
                        + "수집을 중단합니다."
                );
            }

            log.warn(
                "기존 저장소를 찾지 못하거나 접근할 수 없습니다: "
                    + "alias={}",
                alias
            );
        }
    }

    /** GitHub 검색 주제와 ToolPick의 검색 경로 이름입니다. */
    private record TopicGroup(String category, String topic) {
    }

    /**
     * DB에 저장된 추적 대상 저장소 정보입니다.
     */
    private record TrackedRepository(
        long repoId,
        long githubId,
        String fullName
    ) {
    }

    /**
     * 기존 저장소에서 새로 조회한 스타 수입니다.
     */
    private record TrackedSnapshot(
        long repoId,
        int stars
    ) {
    }
}
