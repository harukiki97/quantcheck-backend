# QuantCheck 프로젝트 최종 정리

작성일: 2026-05-22

## 1. 프로젝트 개요

QuantCheck는 실거래 전에 투자 전략을 검증할 수 있도록 만든 모바일 백테스트 앱입니다. 사용자는 전략을 만들고, 실제 시장 데이터 기반 백테스트를 실행한 뒤 수익률, 비용, 리스크, Walk-forward, Monte Carlo, 거래 내역을 앱에서 확인할 수 있습니다.

핵심 목표는 단순 수익률만 보여주는 백테스트가 아니라 거래비용, 낙폭, 과최적화 가능성, 미래 경로 불확실성까지 함께 확인하는 전략 검증 도구를 만드는 것이었습니다.

## 2. 최종 제출 위치

- 모바일 GitHub Classroom: https://github.com/AutoEver-Mobility-WebApp-DevCamp-3rd/project-3-mobile-harukiki97
- 백엔드 GitHub Classroom: https://github.com/AutoEver-Mobility-WebApp-DevCamp-3rd/project-3-backend-harukiki97
- 시연 영상: https://drive.google.com/file/d/1A_0vKe6DdcgHgA43srNA0Y06wDJHHxzC/view?usp=sharing
- 발표 자료 PDF: https://drive.google.com/file/d/1_XUlPtPixjGzO1fiLwK6KmDdu1rgBvuf/view?usp=sharing
- Cloud Run API: https://quantcheck-api-salmhueoba-du.a.run.app/api/v1/

## 3. 모바일 구현

Android 앱은 Kotlin 기반 네이티브 앱으로 구현했습니다. UI는 WebView 없이 Jetpack Compose와 Material 3로 만들었고, 제공된 HTML/PNG 디자인 시안의 미니멀한 흑백 톤, 카드, 탭, 차트, 진행 화면을 Compose 컴포넌트로 재구성했습니다.

주요 구현 내용:

- 이메일 회원가입/로그인
- Google/Kakao OAuth 로그인
- JWT access/refresh token 저장
- 전략 목록, 전략 생성, 백테스트 실행, 결과 상세 화면
- 수익률, 비용, 리스크, 신뢰도, 거래 내역 탭
- 학습/기록/설정 탭
- 하단 시스템 네비게이션과 겹치지 않도록 insets 대응
- Cloud Run 백엔드 API 직접 연동

## 4. 백엔드 구현

백엔드는 Kotlin Spring Boot로 구현했습니다. REST API를 통해 인증, 전략 저장, 백테스트 실행, 결과 조회를 제공합니다.

주요 구현 내용:

- 이메일 회원가입/로그인
- Google ID token 검증
- Kakao token 검증
- JWT 발급 및 인증 필터
- 비밀번호 재설정 이메일 코드 플로우
- 전략 CRUD
- 종목 검색
- 백테스트 실행 및 결과 저장
- Walk-forward, Monte Carlo, 리스크, 거래 내역 API
- 개인정보처리방침/이용약관 페이지 제공

## 5. GCP 연동

서버는 GCP 기반으로 배포했습니다.

사용한 GCP 기능:

- Cloud Run: Spring Boot 백엔드 컨테이너 실행
- Cloud SQL PostgreSQL: 사용자, 전략, 백테스트 결과 저장
- Artifact Registry: Docker 이미지 저장
- Secret Manager: DB 비밀번호, JWT secret, Resend API key 관리
- Cloud Build: 컨테이너 빌드 및 배포 자동화
- IAM: Cloud Run 서비스 계정에 필요한 권한만 부여

무료 완성본 기준으로 커스텀 도메인과 Play Store 출시는 보류했고, 정책 문서는 Cloud Run 기본 URL에서 제공하도록 구성했습니다.

## 6. 인증과 보안

앱은 로그인 후 받은 JWT를 암호화된 저장소에 보관합니다. 일반 SharedPreferences에 평문으로 저장하지 않고 AndroidX Security Crypto 기반 EncryptedSharedPreferences를 사용했습니다.

OAuth 처리에서는 앱에서 받은 Google/Kakao 토큰을 그대로 신뢰하지 않고 백엔드에서 검증합니다.

- Google: issuer, audience, expiry, signature, nonce를 검증
- Kakao: token info API로 app ID를 확인하고 사용자 정보를 조회
- Refresh token은 서버 저장값과 대조해 재발급에 사용
- 로그아웃/탈퇴/토큰 탈취 의심 상황에서는 refresh token 폐기 흐름으로 대응 가능

## 7. 백테스트 엔진

백테스트는 OHLCV 가격 데이터를 기반으로 전략 신호를 계산하고, 매수/매도 시점의 포트폴리오 가치를 시뮬레이션합니다.

구현한 전략 유형:

- Moving Average Cross: 단기 이동평균이 장기 이동평균을 상향 돌파하면 매수, 하향 돌파하면 매도
- Momentum: 일정 기간 수익률이 기준을 넘으면 매수
- Volatility Breakout: 변동성 돌파 기준 가격을 넘으면 진입

결과 계산:

- 누적 수익률
- Buy & Hold 대비 수익률
- 최대 낙폭(MDD)
- Sharpe ratio
- Sortino ratio
- Calmar ratio
- 변동성
- 승률
- 거래 횟수
- 수수료, 슬리피지, 세금 반영 후 수익률

## 8. 신뢰도 검증

단순 백테스트 결과가 좋아 보여도 실제 거래에서 재현되지 않을 수 있으므로 두 가지 신뢰도 검증을 추가했습니다.

Walk-forward:

- 전체 기간을 여러 구간으로 나눔
- In-sample 구간에서 전략 성능을 보고 Out-of-sample 구간에서 재검증
- OOS/IS 비율이 낮으면 과최적화 가능성을 경고

Monte Carlo:

- 과거 일간 수익률을 무작위로 재표본추출
- 여러 미래 경로를 시뮬레이션
- p5, p50, p95 경로와 95% 신뢰구간을 제공
- 최악 5% 시나리오에서도 양의 수익이 가능한지 확인

## 9. 발표 및 제출 자료

발표용으로 앱 실사용 스크린샷과 PPT 제작 가이드, 발표 대본, 현직자 검토용 설명서, 기술 스택 설명 문서를 준비했습니다. 최종 발표 자료는 PDF로 변환해 Google Drive에 업로드했고, 모바일 README에 링크를 첨부했습니다.

시연 영상은 2분 제한에 맞춰 약 50초 분량의 모바일 앱 시연 MP4로 제작했습니다.

## 10. 검증 결과

제출 전 확인한 빌드:

- 모바일: `./gradlew :android-app:assembleDebug` 성공
- 백엔드: `./gradlew :backend:bootJar` 성공

최종 제출 커밋:

- 모바일: `06b55e2`
- 백엔드: `7ac6b9c`

## 11. 남은 고도화 항목

상용 출시급으로 확장하려면 아래 작업이 추가로 필요합니다.

- Play Console 등록 및 release signing
- release OAuth SHA-1/key hash 등록
- 커스텀 도메인 연결
- 개인정보처리방침/이용약관 사업자 정보 확정
- 시장 데이터 제공자 계약 검토
- 장애 모니터링, 로그, 알림 체계 강화
- 결제/구독 또는 사용량 제한 정책
- 자동화 테스트 확대
- 백테스트 엔진 성능 최적화

