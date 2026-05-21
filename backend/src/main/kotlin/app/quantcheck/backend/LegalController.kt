package app.quantcheck.backend

import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDate

@RestController
class LegalController {
    private val updated = LocalDate.of(2026, 5, 12)

    @GetMapping("/", produces = [MediaType.TEXT_HTML_VALUE])
    fun index(): String =
        page(
            title = "QuantCheck API",
            body = """
                <p>QuantCheck API is running.</p>
                <ul>
                  <li><a href="/actuator/health">Health check</a></li>
                  <li><a href="/legal/privacy">Privacy Policy</a></li>
                  <li><a href="/legal/terms">Terms of Service</a></li>
                </ul>
            """.trimIndent(),
        )

    @GetMapping("/legal/privacy", produces = [MediaType.TEXT_HTML_VALUE])
    fun privacy(): String =
        page(
            title = "QuantCheck 개인정보처리방침",
            body = """
                <p>시행일: $updated</p>
                <h2>1. 수집하는 정보</h2>
                <p>QuantCheck는 계정 생성과 서비스 제공을 위해 이메일, 닉네임, 로그인 제공자 정보, 전략 설정, 백테스트 실행 기록과 결과를 저장합니다. Google 또는 Kakao 로그인을 사용하는 경우 해당 제공자가 전달하는 식별자, 이메일, 프로필 이미지가 저장될 수 있습니다.</p>
                <h2>2. 이용 목적</h2>
                <p>수집한 정보는 로그인, 전략 저장, 백테스트 실행, 결과 조회, 고객 지원, 보안 유지 및 서비스 개선에 사용됩니다.</p>
                <h2>3. 보관 및 삭제</h2>
                <p>회원 탈퇴 시 계정, 전략, 백테스트 기록은 삭제됩니다. 법령상 보관 의무가 있는 정보는 해당 기간 동안 분리 보관될 수 있습니다.</p>
                <h2>4. 제3자 제공</h2>
                <p>QuantCheck는 사용자의 개인정보를 판매하지 않습니다. 인증, 이메일 발송, 클라우드 운영을 위해 Google Cloud, Google OAuth, Kakao, Resend 등 필요한 처리 위탁 서비스를 사용할 수 있습니다.</p>
                <h2>5. 문의</h2>
                <p>개인정보 관련 문의는 앱 설정 화면에 표시된 지원 이메일 또는 프로젝트 관리자를 통해 접수할 수 있습니다.</p>
                <p class="note">이 문서는 무료 개발/검증 단계의 기본 정책 문서이며, 상용 출시 전 법률 검토와 회사/사업자 정보 반영이 필요합니다.</p>
            """.trimIndent(),
        )

    @GetMapping("/legal/terms", produces = [MediaType.TEXT_HTML_VALUE])
    fun terms(): String =
        page(
            title = "QuantCheck 이용약관",
            body = """
                <p>시행일: $updated</p>
                <h2>1. 서비스 목적</h2>
                <p>QuantCheck는 사용자가 투자 전략을 실거래 전에 검증할 수 있도록 시장 데이터 조회, 전략 저장, 백테스트 및 리스크 분석 기능을 제공합니다.</p>
                <h2>2. 투자 유의사항</h2>
                <p>앱의 백테스트 결과는 과거 데이터 기반 시뮬레이션이며 미래 수익을 보장하지 않습니다. 모든 투자 판단과 책임은 사용자 본인에게 있습니다.</p>
                <h2>3. 계정 관리</h2>
                <p>사용자는 본인 계정의 인증 수단과 비밀번호를 안전하게 관리해야 합니다. 비정상적인 접근이 의심되는 경우 즉시 비밀번호를 변경하거나 계정을 삭제할 수 있습니다.</p>
                <h2>4. 금지 행위</h2>
                <p>서비스 장애를 유발하는 과도한 요청, 무단 크롤링, 타인의 계정 접근, 법령 위반 행위는 금지됩니다.</p>
                <h2>5. 서비스 변경</h2>
                <p>무료 개발/검증 단계에서는 기능, 데이터 제공 방식, 배포 주소가 사전 고지 없이 변경될 수 있습니다.</p>
                <p class="note">이 문서는 무료 개발/검증 단계의 기본 약관이며, 상용 출시 전 법률 검토와 회사/사업자 정보 반영이 필요합니다.</p>
            """.trimIndent(),
        )

    private fun page(title: String, body: String): String =
        """
        <!doctype html>
        <html lang="ko">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>$title</title>
          <style>
            body { margin: 0; background: #fff; color: #1a1a1a; font-family: -apple-system, BlinkMacSystemFont, "Pretendard", "Segoe UI", sans-serif; line-height: 1.65; }
            main { max-width: 760px; margin: 0 auto; padding: 48px 24px 80px; }
            h1 { font-size: 34px; line-height: 1.2; margin: 0 0 24px; }
            h2 { font-size: 20px; margin: 28px 0 8px; }
            p, li { color: #555; font-size: 16px; }
            a { color: #1d9e75; }
            .note { border-left: 3px solid #bfa517; padding-left: 14px; color: #6b6b6b; }
          </style>
        </head>
        <body><main><h1>$title</h1>$body</main></body>
        </html>
        """.trimIndent()
}
