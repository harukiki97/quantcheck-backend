package app.quantcheck.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableAsync

@SpringBootApplication
@EnableAsync
@EnableConfigurationProperties(QuantCheckProperties::class)
class BackendApplication

fun main(args: Array<String>) {
    runApplication<BackendApplication>(*args)
}

@ConfigurationProperties(prefix = "quantcheck")
data class QuantCheckProperties(
    val jwtSecret: String,
    val accessTokenMinutes: Long = 30,
    val refreshTokenDays: Long = 14,
    val google: GoogleOAuthProperties = GoogleOAuthProperties(),
    val kakao: KakaoOAuthProperties = KakaoOAuthProperties(),
    val mail: MailProperties = MailProperties(),
    val marketData: MarketDataProperties = MarketDataProperties(),
)

data class GoogleOAuthProperties(
    val webClientId: String = "",
)

data class KakaoOAuthProperties(
    val appId: Long = 1454440,
)

data class MailProperties(
    val resendApiKey: String = "",
    val from: String = "onboarding@resend.dev",
)

data class MarketDataProperties(
    val provider: String = "stooq",
    val stooqBaseUrl: String = "https://stooq.com/q/d/l/",
)
