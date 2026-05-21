package app.quantcheck.backend

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Service
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

@Service
class MailService(
    private val props: QuantCheckProperties,
    private val mapper: ObjectMapper,
) {
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .build()

    fun sendPasswordResetCode(to: String, code: String) {
        val apiKey = props.mail.resendApiKey.trim()
        if (apiKey.isBlank()) {
            throw ApiException("MAIL_NOT_CONFIGURED", "메일 발송 설정이 아직 준비되지 않았습니다.", 503)
        }

        val body = mapper.writeValueAsString(
            mapOf(
                "from" to props.mail.from,
                "to" to listOf(to),
                "subject" to "QuantCheck 비밀번호 재설정 코드",
                "text" to "QuantCheck 비밀번호 재설정 코드: $code\n이 코드는 15분 동안 유효합니다.",
                "html" to """
                    <div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;line-height:1.6;color:#1a1a1a">
                      <h1 style="font-size:22px">QuantCheck 비밀번호 재설정</h1>
                      <p>아래 인증 코드를 앱에 입력해 새 비밀번호를 설정하세요.</p>
                      <p style="font-size:28px;font-weight:700;letter-spacing:4px">$code</p>
                      <p style="color:#6b6b6b">이 코드는 15분 동안 유효합니다. 요청하지 않았다면 이 메일을 무시하셔도 됩니다.</p>
                    </div>
                """.trimIndent(),
            ),
        )

        val request = HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) {
            throw ApiException("MAIL_SEND_FAILED", "비밀번호 재설정 메일 발송에 실패했습니다.", 502)
        }
    }
}
