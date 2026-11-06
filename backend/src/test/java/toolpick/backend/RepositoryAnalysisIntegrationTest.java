package toolpick.backend;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import toolpick.backend.service.RepositoryAnalysisService;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE
)
class RepositoryAnalysisIntegrationTest {

    @Autowired
    private RepositoryAnalysisService analysisService;
    
    @Test
    @EnabledIfEnvironmentVariable(
        named = "TOOLPICK_RUN_GEMINI_CHECK",
        matches = "true"
    )
    void summarizeRepositoryFromDevelopmentDb() {

        long repoId = 1L;

        String summary = analysisService.summarizeRepository(repoId);

        assertNotNull(summary);
        assertFalse(summary.isBlank());

        System.out.println("===== Gemini 저장소 요약 =====");
        System.out.println(summary);
        System.out.println("============================");
    }
    
    @Test
    @EnabledIfEnvironmentVariable(
        named = "TOOLPICK_RUN_GEMINI_CHECK",
        matches = "true"
    )
    void classifyRepositoryFromDevelopmentDb() {
        long repoId = 1L;

        String category = analysisService.classifyRepository(repoId);

        assertNotNull(category);
        assertFalse(category.isBlank());

        System.out.println("===== Gemini 카테고리 분류 =====");
        System.out.println("저장소 ID: " + repoId);
        System.out.println("분류 결과: " + category);
        System.out.println("==============================");
    }
    
    @Test
    @EnabledIfEnvironmentVariable(
        named = "TOOLPICK_RUN_GEMINI_CHECK",
        matches = "true"
    )
    void classifyPendingRepositories() {
        int completed = analysisService.classifyPendingRepositories(2);

        System.out.println("===== 미분류 저장소 분석 =====");
        System.out.println("분석 및 저장 완료: " + completed + "개");
        System.out.println("============================");
    }
    
    @Autowired
    private toolpick.backend.integration.GitHubReadmeClient gitHubReadmeClient;

    @Test
    void checkReadmeForRepository() {
        String readme = gitHubReadmeClient.fetchReadme(
            "codecrafters-io/build-your-own-x"
        );

        assertNotNull(readme);
        assertFalse(readme.isBlank());

        System.out.println("===== GitHub README 조회 =====");
        System.out.println("README 조회 성공");
        System.out.println("가져온 글자 수: " + readme.length());
        System.out.println("============================");
    }
}