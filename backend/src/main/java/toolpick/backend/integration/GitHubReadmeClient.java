package toolpick.backend.integration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
public class GitHubReadmeClient {

    // Gemini에 보낼 README 길이를 제한합니다.
    private static final int MAX_README_CHARS = 12_000;

    private final RestClient restClient;
    private final String githubToken;

    public GitHubReadmeClient(
        @Value("${GITHUB_API_TOKEN:}") String githubToken
    ) {
        this.restClient = RestClient.create("https://api.github.com");
        this.githubToken = githubToken;
    }

    /**
     * GitHub 저장소의 README 앞부분을 가져옵니다.
     *
     * @param fullName owner/repository 형식의 저장소 이름
     * @return README 내용. GitHub가 404를 반환하면 빈 문자열
     */
    public String fetchReadme(String fullName) {

        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException(
                "저장소 이름이 비어 있습니다."
            );
        }

        String[] parts = fullName.split("/", -1);

        if (parts.length != 2
            || parts[0].isBlank()
            || parts[1].isBlank()) {
            throw new IllegalArgumentException(
                "저장소 이름은 owner/repository 형식이어야 합니다."
            );
        }

        try {
            RestClient.RequestHeadersSpec<?> request = restClient.get()
                .uri(
                    "/repos/{owner}/{repo}/readme",
                    parts[0],
                    parts[1]
                )
                .header(
                    HttpHeaders.ACCEPT,
                    "application/vnd.github.raw+json"
                )
                .header(
                    HttpHeaders.USER_AGENT,
                    "ToolPick-Readme-Client"
                );

            // 토큰이 설정된 경우 인증 요청을 보냅니다.
            if (githubToken != null && !githubToken.isBlank()) {
                request.header(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + githubToken
                );
            }

            String readme = request.retrieve().body(String.class);

            if (readme == null) {
                return "";
            }

            return readme.substring(
                0,
                Math.min(readme.length(), MAX_README_CHARS)
            );

        } catch (HttpClientErrorException.NotFound e) {
            return "";
        }
    }
}