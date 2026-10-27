# ToolPick
GitHub의 유용한 개발 도구를 AI로 분석하고 카테고리별 Top 10을 제공하는 한국어 서비스
# ToolPick (툴픽)

GitHub 오픈소스 도구를 수집·분석해 카테고리별 **인기 Top 10**과 **한국어 요약**을 제공하는 웹 서비스입니다.

> **개발 초기 단계** — 현재는 Spring Boot 기본 프로젝트만 생성되어 있습니다. 아래 확장 폴더와 서비스 기능은 아직 구현되지 않았습니다.

## 기술 스택

| 구분 | 기술 | 현재 상태 |
| --- | --- | --- |
| 백엔드 | Java 21, Spring Boot **4.1.2**, Maven 3.10.0 | 기본 프로젝트 생성 |
| API·DB | Spring Web MVC, Spring Data JPA, PostgreSQL, Flyway | 의존성 추가, DB 연결 전 |
| 프론트엔드 | Next.js, TypeScript, Tailwind CSS | 개발 예정 |
| 외부 연동 | GitHub API, Gemini API, Spring AI MCP | 개발 예정 |
| 인증·자동화 | Spring Security, GitHub 로그인, GitHub Actions | 개발 예정 |

※ 최초 기획의 Spring Boot 3과 달리, **현재 `pom.xml`은 Spring Boot 4.1.2**입니다. 팀원 모두 실제 프로젝트 버전을 기준으로 환경을 맞춰 주세요.

## 폴더 구조

**아래는 앞으로 만들 목표 구조**입니다. `controller` 이하 패키지, `db/migration`, `frontend`는 아직 없는 상태입니다.

```text
ToolPick/
├── backend/
│   ├── pom.xml
│   ├── mvnw
│   ├── mvnw.cmd
│   ├── .mvn/wrapper/
│   └── src/
│       ├── main/
│       │   ├── java/toolpick/backend/
│       │   │   ├── BackendApplication.java  # 현재 존재
│       │   │   ├── controller/            # REST API
│       │   │   ├── service/               # 비즈니스 로직
│       │   │   ├── repository/            # DB 접근
│       │   │   ├── entity/                # JPA 엔티티
│       │   │   ├── dto/                   # 요청·응답 객체
│       │   │   ├── config/                # 공통 설정
│       │   │   ├── batch/                 # 정기 수집 작업
│       │   │   └── integration/           # GitHub·Gemini 연동
│       │   └── resources/
│       │       ├── application.properties # 현재 존재
│       │       └── db/migration/          # Flyway SQL
│       └── test/                          # 기본 테스트 존재
├── frontend/                              # 추후 Next.js 생성
├── .gitignore
└── README.md
```

### Eclipse에서 하위 패키지 생성

1. `src/main/java` 아래 **`toolpick.backend` 패키지 우클릭** → **New → Package**
2. 다음 이름으로 각각 생성합니다. (폴더명이 아니라 Java의 **전체 패키지명**으로 입력)

   - `toolpick.backend.controller`
   - `toolpick.backend.service`
   - `toolpick.backend.repository`
   - `toolpick.backend.entity`
   - `toolpick.backend.dto`
   - `toolpick.backend.config`
   - `toolpick.backend.batch`
   - `toolpick.backend.integration`

3. Flyway는 Java 패키지가 아닙니다. **`src/main/resources` 우클릭 → New → Folder → `db/migration`** 경로로 만듭니다.

Eclipse가 `toolpick.backend.controller`처럼 점으로 연결해 표시해도 정상입니다. 실제 디렉터리는 `toolpick/backend/controller/`입니다. **Git은 빈 폴더를 추적하지 않으므로**, 클래스나 SQL 파일이 추가되기 전에는 GitHub ZIP에서 새 폴더가 보이지 않을 수 있습니다.

## 팀원 개발 시작 방법

### 1. GitHub에서 가져오기

**지속적인 공동 개발은 ZIP보다 Git Clone을 권장**합니다. 아래 주소는 실제 저장소 URL로 변경해야 합니다.

```powershell
cd C:\ToolPick
git clone https://github.com/<OWNER>/<REPOSITORY>.git
```

ZIP으로 다운로드해도 Eclipse 개발은 가능하지만, ZIP에는 `.git` 이력이 없으므로 `git pull`·`git push`를 바로 사용할 수 없습니다. 또한 현재 코드가 개인 브랜치에만 있다면 `main`에도 반영되어 있는지 확인하세요.

### 2. Eclipse Import

1. **JDK 21** 설치 확인: `java -version`
2. Eclipse → **File → Import → Maven → Existing Maven Projects**
3. Clone/압축 해제한 프로젝트의 **`backend` 폴더** 선택 (`pom.xml`이 있는 경로)
4. **Finish** → 프로젝트 우클릭 → **Maven → Update Project**

새 Spring Boot 프로젝트를 다시 생성할 필요는 없습니다.

### 3. PostgreSQL 설정 후 실행

현재 `application.properties`에는 `spring.application.name=backend`만 있으므로 **DB 연결 정보를 추가로 설정해야 실행할 수 있습니다.** 로컬 PostgreSQL DB(`toolpick` 예시)를 준비한 후 PowerShell에서 다음과 같이 설정할 수 있습니다.

```powershell
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/toolpick"
$env:SPRING_DATASOURCE_USERNAME = "<DB_USER>"
$env:SPRING_DATASOURCE_PASSWORD = "<DB_PASSWORD>"
```

`backend` 폴더에서 실행:

```powershell
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

기본 포트는 `8080`, 상태 확인 주소는 `http://localhost:8080/actuator/health`입니다. 일반 API Controller가 아직 없으므로 `/`의 **404 응답은 정상적인 현상**입니다. 서버 실행 및 테스트 성공은 아직 검증되지 않았습니다.

※ Eclipse에서 실행한다면 PowerShell 환경변수 대신 **Run Configuration → Environment**에도 DB 변수를 설정해야 합니다.

## GitHub 협업 규칙

**개인 브랜치 개발 → Commit → Push → Pull Request → 검토 → `main` Merge**

`main`에 초기 코드가 반영된 이후 각자 기능 브랜치를 생성합니다.

```powershell
git switch main
git pull origin main
git switch -c feature/github-api
```

개발 후:

```powershell
git add .
git commit -m "feat: add GitHub API feature"
git push -u origin feature/github-api
```

- API 키, DB 비밀번호 등 **비밀정보는 Git에 올리지 않습니다.**
- 프론트엔드 추가 전 `.gitignore`에 `node_modules/`, `.next/`, `.env` 등 제외 규칙을 보완합니다.
- 브랜치와 파일 담당을 정하고, 다른 팀원의 변경 사항은 Pull Request로 검토합니다.

## 다음 개발 순서

1. [ ] Eclipse 하위 패키지 구성 및 팀 개발환경 통일
2. [ ] PostgreSQL 연결과 Flyway 초기 마이그레이션
3. [ ] Entity → Repository → Service → Controller 순서로 첫 API 구현
4. [ ] GitHub API 데이터 수집·순위 계산
5. [ ] Gemini 분석 및 Next.js 화면 연동
6. [ ] 인증·배치·MCP·테스트·배포 확장

**핵심 결론:** 현재 프로젝트를 그대로 가져와 이어서 개발할 수 있습니다. 위 패키지는 기능을 구현할 때 순서대로 만들면 되며, 팀 협업은 **Git Clone + 개인 브랜치 + Pull Request**를 사용합니다.
