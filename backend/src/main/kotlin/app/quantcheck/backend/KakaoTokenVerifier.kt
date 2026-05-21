package app.quantcheck.backend

import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient

@Service
class KakaoTokenVerifier(
    private val props: QuantCheckProperties,
) {
    private val client = RestClient.builder()
        .baseUrl("https://kapi.kakao.com")
        .build()

    fun verify(accessToken: String): KakaoProfile {
        val tokenInfo = requestTokenInfo(accessToken)
        if (tokenInfo.appId != props.kakao.appId) {
            throw ApiException("INVALID_KAKAO_TOKEN", "QuantCheck 앱에서 발급된 Kakao 토큰이 아닙니다.", 401)
        }
        val user = requestUser(accessToken)
        val kakaoId = user.id?.toString()
            ?: throw ApiException("INVALID_KAKAO_TOKEN", "Kakao 사용자 식별값을 확인할 수 없습니다.", 401)
        val account = user.kakaoAccount
        val profile = account?.profile
        val email = account?.email
            ?.takeIf { account.isEmailValid != false && account.isEmailVerified != false }
        val nickname = profile?.nickname?.takeIf { it.isNotBlank() }
        val avatarUrl = profile?.profileImageUrl ?: profile?.thumbnailImageUrl
        return KakaoProfile(
            id = kakaoId,
            email = email,
            nickname = nickname,
            avatarUrl = avatarUrl,
        )
    }

    private fun requestTokenInfo(accessToken: String): KakaoAccessTokenInfo =
        client.get()
            .uri("/v1/user/access_token_info")
            .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
            .retrieve()
            .onStatus({ it.isError }) { _, _ ->
                throw ApiException("INVALID_KAKAO_TOKEN", "Kakao 토큰이 유효하지 않습니다.", 401)
            }
            .body(KakaoAccessTokenInfo::class.java)
            ?: throw ApiException("INVALID_KAKAO_TOKEN", "Kakao 토큰 정보를 확인할 수 없습니다.", 401)

    private fun requestUser(accessToken: String): KakaoUserInfo =
        client.get()
            .uri { builder ->
                builder
                    .path("/v2/user/me")
                    .queryParam("secure_resource", true)
                    .build()
            }
            .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
            .retrieve()
            .onStatus({ it.isError }) { _, _ ->
                throw ApiException("INVALID_KAKAO_TOKEN", "Kakao 사용자 정보를 확인할 수 없습니다.", 401)
            }
            .body(KakaoUserInfo::class.java)
            ?: throw ApiException("INVALID_KAKAO_TOKEN", "Kakao 사용자 정보를 확인할 수 없습니다.", 401)
}

data class KakaoProfile(
    val id: String,
    val email: String?,
    val nickname: String?,
    val avatarUrl: String?,
)

data class KakaoAccessTokenInfo(
    val id: Long? = null,
    @param:JsonProperty("expires_in") val expiresIn: Long? = null,
    @param:JsonProperty("app_id") val appId: Long? = null,
)

data class KakaoUserInfo(
    val id: Long? = null,
    @param:JsonProperty("kakao_account") val kakaoAccount: KakaoAccount? = null,
)

data class KakaoAccount(
    val email: String? = null,
    @param:JsonProperty("is_email_valid") val isEmailValid: Boolean? = null,
    @param:JsonProperty("is_email_verified") val isEmailVerified: Boolean? = null,
    val profile: KakaoAccountProfile? = null,
)

data class KakaoAccountProfile(
    val nickname: String? = null,
    @param:JsonProperty("thumbnail_image_url") val thumbnailImageUrl: String? = null,
    @param:JsonProperty("profile_image_url") val profileImageUrl: String? = null,
)
