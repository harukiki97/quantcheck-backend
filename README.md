# QuantCheck Backend

Kotlin Spring Boot 기반 QuantCheck API 서버입니다. Android 앱에서 전략 저장, 백테스트 실행, 결과 조회, OAuth 인증, 메일 인증 기능을 사용할 수 있도록 REST API를 제공합니다.

## 배포 주소

- 프로젝트 정리: [PROJECT_SUMMARY.md](PROJECT_SUMMARY.md)
- Cloud Run: https://quantcheck-api-salmhueoba-du.a.run.app
- API base URL: https://quantcheck-api-salmhueoba-du.a.run.app/api/v1/
- 개인정보처리방침: https://quantcheck-api-salmhueoba-du.a.run.app/legal/privacy
- 이용약관: https://quantcheck-api-salmhueoba-du.a.run.app/legal/terms

## 주요 기능

- 이메일 회원가입/로그인
- Google/Kakao ID token 검증 기반 OAuth 로그인
- JWT access/refresh token 발급
- 비밀번호 재설정 메일 코드 발송 및 검증
- 종목 검색
- 전략 생성/조회/삭제
- 실제 시장 데이터 기반 백테스트 실행
- 수익률, 비용, 리스크, Walk-forward, Monte Carlo, 거래내역 결과 API
- Cloud Run 기본 URL 기반 정책 문서 제공

## 기술 스택

- Kotlin
- Spring Boot
- Spring Security
- JDBC
- Flyway
- PostgreSQL / Cloud SQL
- Google Cloud Run
- Google Secret Manager
- Google Cloud Build / Artifact Registry

## 로컬 실행

Java 21과 Docker가 필요합니다.

```bash
./scripts/run-local.sh
```

또는 Gradle로 직접 실행할 수 있습니다.

```bash
./gradlew :backend:bootRun
```

## GCP 배포

```bash
export PROJECT_ID="project-77a5601a-7169-4dc9-992"
export REGION="asia-northeast3"
export DB_PASSWORD="..."
export JWT_SECRET="..."
./infra/gcp/deploy-cloud-run.sh
```

배포 스크립트는 Cloud SQL, Artifact Registry, Cloud Build, Secret Manager, Cloud Run을 사용합니다.

## 프로젝트 구조

- `backend/src/main/kotlin/app/quantcheck/backend`: API, 인증, 백테스트 엔진, 저장소, 메일, OAuth 검증 코드
- `backend/src/main/resources/db/migration`: Flyway DB 스키마와 seed 데이터
- `infra/gcp`: Cloud Run 배포용 Cloud Build 및 배포 스크립트
- `docker-compose.yml`: 로컬 PostgreSQL 실행 설정
