# ToolPick (툴픽)

GitHub 오픈소스 도구를 수집하고 Gemini로 분류·요약하는 웹 서비스입니다. 카테고리별 주간 스타 증가량 상위 10개, 저장소 탐색, 한국어 요약과 수집·분석 현황을 제공합니다.

현재 Spring Boot에서 API와 웹 화면을 함께 제공합니다. GitHub Actions의 일일 배치가 GitHub 저장소를 수집하고 분석한 결과를 Neon PostgreSQL에 저장합니다. 로컬 웹 화면은 연결한 PostgreSQL의 데이터를 조회합니다.

## 주요 기능

| 영역 | 구현 내용 |
| --- | --- |
| GitHub 데이터 수집 | 인기·최근·토픽 검색으로 후보를 찾고, 이미 추적 중인 저장소의 스타 수도 갱신합니다. 저장소와 일별 스타 스냅샷을 한국 시간 기준 날짜로 기록합니다. 일일 배치 설정의 최근 저장소 검색 조건은 생성 90일 이내, 마지막 푸시 30일 이내, 스타 30개 이상입니다. |
| AI 분류·요약 | README와 저장소 설명을 바탕으로 주된 용도를 분류하고 한국어 요약을 저장합니다. 가이드나 다른 도구의 설치 안내가 주된 저장소는 `unknown`으로 보류하도록 모델에 지시합니다. 두 자료가 모두 비어 있으면 모델 호출 없이 보류합니다. |
| 분석 실패 복구 | Gemini의 일시적 503 응답은 재시도합니다. 분석 오류는 후속 처리에 사용할 수 있도록 기록합니다. |
| 주간 순위 | 최신 스냅샷 날짜와 정확히 7일 전의 스냅샷을 비교합니다. 스타가 늘었고, 카테고리가 `unknown`이 아니며, 한국어 요약이 저장된 저장소를 대상으로 카테고리별 상위 10개를 표시합니다. |
| 저장소 탐색·상세 | 분석이 완료된 저장소를 탐색하고 상세 화면에서 스타 변화, 카테고리, 한국어 요약, GitHub 링크를 확인합니다. |
| 데이터 현황 | 최신 수집일, 스냅샷 수, 분석 대기·보류 건수, 순위 후보 수 등을 표시합니다. 종료 시각 없이 60분 이상 `RUNNING` 상태인 배치는 확인이 필요한 상태로 표시합니다. |

## GitHub Actions

| 워크플로 | 실행 시점 | 역할 |
| --- | --- | --- |
| [ToolPick CI](.github/workflows/ci.yml) | 브랜치 푸시, Pull Request | Java 21로 빌드하고 지정된 테스트를 실행합니다. 이 테스트에는 Neon 접속 정보와 실제 GitHub·Gemini API 키가 필요 없습니다. |
| [배포 이미지 확인](.github/workflows/ci.yml) | 브랜치 푸시, Pull Request | 배포용 Docker 이미지를 빌드하고, 임시 PostgreSQL에 읽기 전용 계정으로 연결해 상태·홈·순위 API를 검증합니다. |
| [일일 통합 배치](.github/workflows/daily-pipeline.yml) | 매일 오전 3시 17분으로 예약(한국 시간), Actions 탭에서 수동 실행 가능 | 테스트를 생략하고 실행용 JAR를 빌드한 뒤, 웹 서버 없이 GitHub 수집 → Gemini 분석을 실행합니다. |

일일 배치는 같은 Neon DB에 쓰는 예약 실행과 수동 실행이 겹치지 않도록 동시 실행을 제한합니다. 배치 건수와 결과는 Actions 실행의 **Summary**에서 확인할 수 있습니다. 배치에서 사용하는 인증 정보는 GitHub Actions Secrets에서 관리합니다.

## 로컬 실행

**기술 스택** · Java 21, Spring Boot 4.1.2, Maven Wrapper, Spring MVC, PostgreSQL(Neon), Flyway, HTML·CSS·JavaScript

처음이라면 GitHub에서 이 저장소를 클론하고, PowerShell을 클론한 폴더에서 엽니다. 로컬 PostgreSQL 또는 개발용 Neon DB를 준비한 뒤 같은 PowerShell 창에서 연결 정보를 설정합니다. 아래 예시는 로컬 PostgreSQL 기준입니다.

```powershell
java -version
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/toolpick"
$env:SPRING_DATASOURCE_USERNAME = "<DB_USER>"
$env:SPRING_DATASOURCE_PASSWORD = "<DB_PASSWORD>"

Set-Location backend
.\mvnw.cmd spring-boot:run
```

Neon을 사용한다면 JDBC 주소와 해당 DB 계정 정보로 바꿉니다. 빈 개발용 DB에서 Flyway를 사용하면 시작할 때 마이그레이션을 적용합니다. Eclipse에서는 `backend`를 **Existing Maven Projects**로 가져오고 **Run Configurations → Environment**에 같은 값을 설정합니다. 실행을 종료하려면 서버를 띄운 PowerShell에서 `Ctrl+C`를 누릅니다.

| 화면 | 주소 |
| --- | --- |
| 홈 · 개발 도구 찾기 | [http://localhost:8080/](http://localhost:8080/) |
| 주간 순위 | [http://localhost:8080/rankings.html](http://localhost:8080/rankings.html) |
| 저장소 탐색 | [http://localhost:8080/discovery.html](http://localhost:8080/discovery.html) |
| 데이터 현황 | [http://localhost:8080/status.html](http://localhost:8080/status.html) |
| 저장소 상세 | 순위나 탐색에서 저장소 이름을 선택 |

웹 화면 조회에는 DB 연결이 필요합니다. 개발용 DB가 비어 있으면 목록과 순위도 비어 있을 수 있습니다. GitHub 토큰과 Gemini 키는 수집·분석 배치 실행에 사용합니다.

## Render에 웹 배포하기

[render.yaml](render.yaml)은 `myungjun`을 대상으로 Render Docker 웹 서비스를 구성합니다. 서비스는 Render의 `PORT` 값을 사용하고, `/actuator/health`에서 HTTP와 DB 연결 상태를 확인합니다. 홈, 주간 순위, 신규 발견, 저장소 상세, 데이터 현황을 공개 주소에서 열 수 있습니다.

1. Neon에서 이미 마이그레이션이 적용된 DB를 선택합니다. 배포 웹용으로 별도의 로그인 역할을 생성하고, 해당 데이터베이스 연결과 아래 네 테이블에 대한 조회 권한을 부여합니다.

   ```sql
   CREATE ROLE toolpick_web LOGIN PASSWORD '<별도의 강한 비밀번호>';
   GRANT CONNECT ON DATABASE "toolpick_DB" TO toolpick_web;
   GRANT USAGE ON SCHEMA public TO toolpick_web;
   GRANT SELECT ON public.repo, public.star_snapshot,
       public.demo_repo_classification, public.batch_execution TO toolpick_web;
   ```

   예시의 DB 이름은 실제 이름에 맞게 바꿉니다. 이 역할의 접속 정보는 배포 웹 서비스에서 사용합니다. [Neon 역할 관리](https://neon.com/docs/manage/roles)

2. Render Dashboard에서 **New → Blueprint**를 선택하고, GitHub 연결을 통해 `ToolPick-personal`의 `myungjun` 브랜치를 선택합니다.
3. Blueprint가 요청하는 환경변수에 Neon의 JDBC 연결 정보를 입력합니다.

   | 환경변수 | 값 |
   | --- | --- |
   | `SPRING_DATASOURCE_URL` | Neon에서 확인한 `jdbc:postgresql://`로 시작하는 JDBC URL과 SSL 옵션 |
   | `SPRING_DATASOURCE_USERNAME` | 웹 배포용 읽기 역할 이름 |
   | `SPRING_DATASOURCE_PASSWORD` | 해당 역할의 비밀번호 |

4. 배포가 완료되면 Render에서 발급한 HTTPS 주소의 홈과 `/rankings.html`을 엽니다. `/actuator/health`가 `UP`인지 확인합니다.

배포 컨테이너는 `deploy` 프로필로 조회 화면을 제공합니다. 수집과 분석은 GitHub Actions 일일 통합 배치에서 실행합니다. AI 질문과 MCP 연결은 아래 절차에 따라 각각 활성화할 수 있습니다. [Render Blueprint](https://render.com/docs/blueprint-spec)

## 무료 정적 사이트로 순위, 저장소 상세, 데이터 현황 제공하기

Blueprint 동기화 뒤 Render의 **Resources**에서 정적 서비스 `toolpick-public`을 엽니다. 공개 사이트의 홈, 주간 순위, 신규 발견, 목록에 게시된 저장소 상세와 데이터 현황은 같은 수집일의 JSON을 읽습니다. 이전에 저장한 상세 링크의 저장소가 최신 게시본에 없으면 상세 화면에 **기존 웹에서 저장소 보기** 링크가 나타납니다.

공개 홈의 **개발 도구 검색**은 주간 순위와 신규 발견에 게시된 저장소의 이름과 한국어 요약을 검색합니다. 결과에서 상세를 연 뒤 **검색 결과로 돌아가기**를 누르면 같은 검색어로 목록을 다시 볼 수 있습니다.

공개 데이터 현황에는 게시본 수집일과 수집·분석·순위 집계 6개를 표시합니다. **게시본 다시 불러오기**는 현재 배포된 JSON을 다시 읽습니다. 배치 종료 경고와 Neon 이력 번호는 기존 웹 서비스의 데이터 현황에서 확인합니다.

1. Render에서 정적 서비스 `toolpick-public`의 **Deploys**를 열어 첫 배포가 성공했는지 확인합니다. 배포가 실패했다면 기존 API 주소를 가리키는 `TOOLPICK_SNAPSHOT_ORIGIN`과 빌드 로그를 확인합니다.
2. 같은 정적 서비스의 **Settings → Deploy Hook**에서 훅을 복사합니다.
3. GitHub 개인 저장소의 **Settings → Secrets and variables → Actions → New repository secret**에 `RENDER_STATIC_DEPLOY_HOOK` 이름으로 등록합니다. 다음 일일 통합 배치가 성공하면 정적 사이트의 갱신을 요청합니다. [Render 배포 훅 안내](https://render.com/docs/deploy-hooks)

일일 통합 배치의 **Summary**에서 배포 요청 접수와 공개 게시 결과를 확인할 수 있습니다. 게시 확인은 공개 JSON의 수집일과 데이터 현황 날짜가 배치 수집일과 일치하고, 게시본이 배포 요청 이후에 생성됐을 때 성공합니다. 기본 확인 주소는 `https://toolpick-public.onrender.com`이며, 주소를 바꾼 경우 GitHub Actions 저장소 변수 `TOOLPICK_PUBLIC_SITE_URL`에 새 HTTPS 사이트 주소를 설정합니다.

7분 안에 확인할 수 없으면 **게시 지연 또는 실패**로 표시됩니다. Render **Deploys**에서 해당 요청의 배포 상태와 빌드 로그를 확인하세요. 이후 배포가 완료된 경우 공개 사이트의 **데이터 현황**에서 게시본 수집일을 확인할 수 있습니다.

빌드 시 기존 웹 서비스의 공개 API에서 최신 수집일과 집계, 전체·카테고리별 순위, 신규 발견, 각 목록에 포함된 저장소 상세를 읽습니다. 응답이 누락되거나 빌드 도중 집계가 바뀌거나 목록과 상세의 수집일 또는 스타 수가 다르면 빌드가 실패하고, Render는 직전 성공 게시본을 계속 제공합니다. 최초 성공 배포부터 공개 주소를 사용할 수 있습니다. [Render 정적 배포](https://render.com/docs/static-sites#immediate-cache-invalidation)

## MCP로 조회하기

MCP를 연결하면 AI 클라이언트에서 ToolPick의 주간 순위와 저장소 상세 정보를 조회할 수 있습니다. 두 도구는 웹 API와 같은 조회 로직을 사용합니다.

### ChatGPT와 Claude 웹 채팅에서 사용하기

공개 서버 주소는 `https://toolpick-personal.onrender.com/public-mcp`이고 별도 인증 없이 연결합니다. ChatGPT의 **Plugins → Add custom MCP server**에서 **No authentication**을, Claude의 **Customize → Connectors → Add custom connector**에서 필요하면 **No sign-in**을 선택합니다. ChatGPT에서 커스텀 MCP를 추가할 수 있는지는 계정과 워크스페이스 설정에 따라 달라집니다. [ChatGPT 설정 문서](https://developers.openai.com/api/docs/guides/custom-mcp-server) · [Claude 설정 문서](https://claude.com/docs/connectors/custom/add-unlisted)

공개 MCP는 공개 사이트와 같은 일일 게시본 JSON에서 순위와 상세를 읽습니다. Codex CLI나 Claude Code에서도 같은 공개 주소를 사용할 수 있습니다. 공개 사이트의 **MCP 연결 안내**에서 등록 명령과 첫 질문을 확인할 수 있습니다. [ToolPick MCP 연결 안내](https://toolpick-public.onrender.com/mcp.html)

### 로컬에서 확인하기

1. 위의 로컬 실행 방법대로 DB 환경변수를 설정합니다. 마이그레이션이 적용된 개발용 DB를 사용합니다.
2. `backend` 폴더에서 MCP 프로필을 켜고 실행합니다.

   ```powershell
   .\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=mcp'
   ```

3. 새 PowerShell 창에서 `npx.cmd -y @modelcontextprotocol/inspector`를 실행하고, 출력에 표시된 브라우저 주소를 엽니다.
4. **Streamable HTTP**를 선택하고 `http://127.0.0.1:8080/mcp`에 연결한 뒤 **Tools → List Tools**에서 도구를 확인합니다.

| 도구 | 입력 예시 | 응답 |
| --- | --- | --- |
| `toolpick_weekly_rankings` | `{"category":"security"}` 또는 전체 순위를 위한 `{}` | 상위 10개 후보, 비교 날짜, 스타 증가량, 한국어 요약, GitHub 링크. 조건을 충족한 후보가 없으면 `items`는 빈 목록입니다. |
| `toolpick_repository_detail` | `{"fullName":"owner/repository"}` | 저장소의 카테고리, 한국어 요약, 스타 정보, GitHub 링크. 순위 응답의 `full_name` 값을 입력하면 같은 저장소를 조회할 수 있습니다. |

로컬 `mcp` 프로필은 서버를 `127.0.0.1`에 바인딩합니다. Eclipse에서 실행하려면 같은 DB 환경변수와 `SPRING_PROFILES_ACTIVE=mcp`를 설정합니다.

### 토큰으로 최신 DB를 조회하는 원격 연결 활성화하기

1. 비밀번호 관리자에서 무작위 토큰을 만듭니다. 32~128자의 영문·숫자·밑줄·하이픈을 사용할 수 있습니다. Render의 `toolpick-personal` 웹 서비스 **Environment**에서 `TOOLPICK_REMOTE_MCP_TOKEN`에 토큰을 저장하고, `TOOLPICK_REMOTE_MCP_ENABLED`를 `true`로 설정한 뒤 웹 서비스를 배포합니다.
2. MCP Inspector에서 서버를 **Streamable HTTP**로 추가합니다. 주소는 `https://toolpick-personal.onrender.com/mcp`입니다. Inspector의 로컬 프록시를 사용하고 서버 설정의 사용자 지정 헤더에 `Authorization`을 추가합니다. 값에는 `Bearer ` 뒤에 같은 토큰을 붙입니다. 토큰은 GitHub 파일이나 내보낸 설정에 저장하지 마세요. [MCP Inspector 서버 설정](https://github.com/modelcontextprotocol/inspector/blob/main/docs/mcp-server-configuration.md)
3. **Tools → List Tools**에서 두 읽기 전용 도구가 보이는지 확인합니다. `toolpick_weekly_rankings`에 `security`를 입력하고, 결과의 `full_name`을 `toolpick_repository_detail`의 `fullName`에 넣어 한국어 요약·스타 변화·날짜를 확인합니다.

원격 연결은 기본적으로 비활성입니다. 활성화하면 사용자 지정 `Authorization` 헤더를 지원하는 클라이언트에서 연결할 수 있습니다. 키 누락 또는 불일치는 401로 응답하고 서버에 토큰이 등록되지 않았으면 503으로 응답합니다. 원격 MCP는 Neon의 최신 조회 결과를 사용하므로 정적 게시가 진행 중일 때 공개 화면과 수집일이 다를 수 있습니다.

## 웹에서 AI에게 주간 순위 묻기

### 공개 사이트에서 활성화하기

1. Render의 Docker 웹 서비스 `toolpick-personal`의 **Environment**에 `TOOLPICK_PUBLIC_GEMINI_API_KEY`를 등록하고 웹 서비스를 배포합니다. AI Studio의 프로젝트 단위 할당량을 분리하려면 배치와 다른 프로젝트에서 공개 질문용 키를 만듭니다. [Gemini API 키](https://ai.google.dev/gemini-api/docs/api-key) · [Gemini API 할당량](https://ai.google.dev/gemini-api/docs/rate-limits)
2. `toolpick-public` 홈의 **AI에게 주간 순위 묻기**에서 “이번 주 보안 도구 순위는?”을 입력합니다. 기본 공개 주소를 바꾼 경우 Docker 웹 서비스 환경변수 `TOOLPICK_PUBLIC_SITE_URL`에 경로를 제외한 공개 사이트의 HTTPS 주소를 등록합니다.

Gemini는 질문에 맞는 순위 카테고리만 분류합니다. 순위와 비교 기간, 스타 변화, GitHub 링크, 도구 설명은 공개 게시본에서 가져옵니다. 공개 질문은 서버 인스턴스당 분당 5회까지 Gemini를 호출하며, 키가 아직 설정되지 않았거나 한도에 도달했을 때도 홈 검색과 주간 순위를 이용할 수 있습니다.

### 로컬 MCP로 확인하기

DB 환경변수에 더해 `GEMINI_API_KEY`를 설정하고 위와 같이 `mcp` 프로필로 시작합니다. Eclipse에서는 기존 실행 설정의 **Environment** 탭에 키를 추가한 뒤 서버를 다시 실행합니다.

홈의 **AI에게 주간 순위 묻기**에 “이번 주 보안 도구 중 스타가 많이 늘어난 저장소는?”을 입력합니다. 카테고리에 마우스를 올리거나 키보드로 이동하면 설명을 확인할 수 있고, 선택하면 입력창에 예시 질문이 채워집니다. Gemini가 질문을 카테고리로 분류하면 ToolPick이 로컬 MCP 순위 도구를 호출해 저장소, 스타 증가량, 비교 날짜, GitHub 링크를 표시합니다.

답변에서 저장소 옆의 **도구 설명**을 누르면 MCP 상세 조회 결과가 같은 목록 안에서 열립니다. 저장된 한국어 요약, 카테고리, 마지막 스타 수, 주간 변화와 관측 날짜를 확인할 수 있습니다.

질문 입력과 예시는 [Vercel AI Chatbot](https://github.com/vercel/chatbot), 카테고리 미리보기는 [shadcn/ui Hover Card](https://ui.shadcn.com/docs/components/base/hover-card), 저장소 목록의 정보 배치는 [Primer ActionList](https://primer.style/product/components/action-list/)의 패턴을 참고했습니다. 화면은 Spring Boot가 제공하는 HTML, CSS, JavaScript로 구성합니다.

## 개선 이력

| PR | 변경 내용 |
| --- | --- |
| [#1](https://github.com/kmj0602/ToolPick-personal/pull/1) | PR과 푸시에서 Java 빌드·테스트를 검증하는 CI 추가 |
| [#2](https://github.com/kmj0602/ToolPick-personal/pull/2) | 일일 배치 동시 실행 제한 |
| [#3](https://github.com/kmj0602/ToolPick-personal/pull/3) | GitHub Actions 실행 결과에 배치 요약 추가 |
| [#4](https://github.com/kmj0602/ToolPick-personal/pull/4) | 데이터 현황에서 장시간 종료되지 않은 배치 표시 |
| [#5](https://github.com/kmj0602/ToolPick-personal/pull/5) | 메인 화면과 데이터 현황의 스타일 통일 및 공통 메뉴 연결 |
| [#6](https://github.com/kmj0602/ToolPick-personal/pull/6) | 주간 순위와 데이터 현황이 동일한 순위 후보 기준 사용 |
| [#7](https://github.com/kmj0602/ToolPick-personal/pull/7) | AI 추천·분류·요약 기준 개선, 입력 누락 처리, 회귀 테스트 추가 |

## 개인 저장소 개발 흐름

`myungjun`을 기준으로 작업 브랜치를 만들고, 변경을 커밋·푸시한 후 `myungjun` 대상 PR을 엽니다. GitHub Actions에서 CI 결과와 변경 파일을 확인한 뒤 병합합니다. DB 접속 정보와 API 키는 커밋하지 않습니다.

## 다음 개발 과제

1. 실제 Gemini 응답을 대표 표본으로 검토해 도구·가이드 구분, 카테고리 정확도, 한국어 요약의 사실성을 평가합니다. 기존 저장 결과의 재분류 범위는 평가 결과를 바탕으로 정합니다.
2. Render에서 읽기 전용 웹 서비스를 연결하고 실제 Neon 데이터로 공개 URL을 확인합니다.
