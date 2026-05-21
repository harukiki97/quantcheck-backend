package app.quantcheck.backend

import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import org.springframework.stereotype.Service

@Service
class GoogleTokenVerifier(
    private val props: QuantCheckProperties,
) {
    private val verifier: GoogleIdTokenVerifier by lazy {
        val clientId = props.google.webClientId.trim()
        if (clientId.isBlank()) {
            throw ApiException("GOOGLE_OAUTH_NOT_CONFIGURED", "Google OAuth 클라이언트 ID가 설정되지 않았습니다.", 500)
        }
        GoogleIdTokenVerifier.Builder(GoogleNetHttpTransport.newTrustedTransport(), GsonFactory.getDefaultInstance())
            .setAudience(listOf(clientId))
            .build()
    }

    fun verify(idToken: String, nonce: String?): GoogleProfile {
        val token = runCatching { verifier.verify(idToken) }.getOrNull()
            ?: throw ApiException("INVALID_GOOGLE_TOKEN", "Google 로그인 토큰이 유효하지 않습니다.", 401)
        val payload = token.payload
        if (nonce != null && payload["nonce"] != nonce) {
            throw ApiException("INVALID_GOOGLE_TOKEN", "Google 로그인 요청 검증에 실패했습니다.", 401)
        }
        if (payload.email.isNullOrBlank() || payload.emailVerified != true) {
            throw ApiException("UNVERIFIED_GOOGLE_EMAIL", "검증되지 않은 Google 이메일입니다.", 401)
        }
        return GoogleProfile(
            subject = payload.subject,
            email = payload.email.lowercase(),
            name = payload["name"] as? String,
            pictureUrl = payload["picture"] as? String,
        )
    }
}

data class GoogleProfile(
    val subject: String,
    val email: String,
    val name: String?,
    val pictureUrl: String?,
)
