package app.quantcheck.backend

import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64

@Service
class AuthService(
    private val userRepository: UserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val passwordResetRepository: PasswordResetRepository,
    private val jwtService: JwtService,
    private val passwordEncoder: PasswordEncoder,
    private val googleTokenVerifier: GoogleTokenVerifier,
    private val kakaoTokenVerifier: KakaoTokenVerifier,
    private val mailService: MailService,
    private val props: QuantCheckProperties,
) {
    private val random = SecureRandom()

    fun signup(request: SignupRequest): AuthResponse {
        if (request.password.length < 8) {
            throw ApiException("VALIDATION_ERROR", "비밀번호는 8자 이상이어야 합니다.", 400)
        }
        val user = userRepository.create(
            email = request.email.trim().lowercase(),
            passwordHash = passwordEncoder.encode(request.password),
            nickname = request.nickname.trim(),
        )
        return issue(user)
    }

    fun login(request: LoginRequest): AuthResponse {
        val found = userRepository.findByEmail(request.email)
            ?: throw ApiException("INVALID_CREDENTIALS", "이메일 또는 비밀번호를 확인하세요.", 401)
        if (found.passwordHash == null || !passwordEncoder.matches(request.password, found.passwordHash)) {
            throw ApiException("INVALID_CREDENTIALS", "이메일 또는 비밀번호를 확인하세요.", 401)
        }
        return issue(found.user)
    }

    fun googleLogin(request: GoogleLoginRequest): AuthResponse {
        val profile = googleTokenVerifier.verify(request.idToken, request.nonce)
        val nickname = profile.name?.takeIf { it.isNotBlank() } ?: profile.email.substringBefore("@")
        val user = userRepository.upsertGoogle(
            email = profile.email,
            googleSub = profile.subject,
            nickname = nickname,
            avatarUrl = profile.pictureUrl,
        )
        return issue(user)
    }

    fun kakaoLogin(request: KakaoLoginRequest): AuthResponse {
        val profile = kakaoTokenVerifier.verify(request.accessToken)
        val nickname = profile.nickname?.takeIf { it.isNotBlank() }
            ?: profile.email?.substringBefore("@")
            ?: "Kakao 사용자"
        val user = userRepository.upsertKakao(
            email = profile.email,
            kakaoId = profile.id,
            nickname = nickname,
            avatarUrl = profile.avatarUrl,
        )
        return issue(user)
    }

    fun refresh(request: RefreshRequest): AccessTokenDto {
        val userId = refreshTokenRepository.validUserId(request.refreshToken)
            ?: throw ApiException("INVALID_REFRESH_TOKEN", "refresh token이 유효하지 않습니다.", 401)
        val user = userRepository.findById(userId)
            ?: throw ApiException("INVALID_REFRESH_TOKEN", "사용자를 찾을 수 없습니다.", 401)
        return AccessTokenDto(
            accessToken = jwtService.createAccessToken(user),
            accessExpiresIn = props.accessTokenMinutes * 60,
        )
    }

    fun me(userId: String): UserDto =
        userRepository.findById(userId) ?: throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)

    fun updateProfile(userId: String, request: UpdateProfileRequest): UserDto {
        val nickname = request.nickname.trim()
        if (nickname.length !in 2..30) {
            throw ApiException("VALIDATION_ERROR", "닉네임은 2~30자여야 합니다.", 400)
        }
        return userRepository.updateNickname(userId, nickname)
    }

    fun logout(request: RefreshRequest) {
        refreshTokenRepository.revoke(request.refreshToken)
    }

    fun requestPasswordReset(request: PasswordResetRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        val found = userRepository.findByEmail(email)
        if (found?.passwordHash != null) {
            val code = (random.nextInt(900000) + 100000).toString()
            passwordResetRepository.create(
                userId = found.user.id,
                code = code,
                expiresAt = OffsetDateTime.now().plusMinutes(15),
            )
            mailService.sendPasswordResetCode(found.user.email, code)
        }
        return MessageResponse("가입된 이메일이면 비밀번호 재설정 코드를 보냈습니다.")
    }

    fun confirmPasswordReset(request: PasswordResetConfirmRequest): MessageResponse {
        if (request.newPassword.length < 8) {
            throw ApiException("VALIDATION_ERROR", "새 비밀번호는 8자 이상이어야 합니다.", 400)
        }
        val found = userRepository.findByEmail(request.email.trim().lowercase())
            ?: throw ApiException("INVALID_RESET_CODE", "인증 코드가 유효하지 않습니다.", 400)
        if (found.passwordHash == null) {
            throw ApiException("INVALID_RESET_CODE", "인증 코드가 유효하지 않습니다.", 400)
        }
        if (!passwordResetRepository.consume(found.user.id, request.code)) {
            throw ApiException("INVALID_RESET_CODE", "인증 코드가 유효하지 않거나 만료되었습니다.", 400)
        }
        userRepository.updatePassword(found.user.id, passwordEncoder.encode(request.newPassword))
        refreshTokenRepository.revokeAll(found.user.id)
        return MessageResponse("비밀번호가 변경되었습니다. 새 비밀번호로 로그인하세요.")
    }

    fun deleteAccount(userId: String, request: DeleteAccountRequest) {
        val user = me(userId)
        val found = userRepository.findByEmail(user.email)
            ?: throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)
        if (found.passwordHash != null && !passwordEncoder.matches(request.password.orEmpty(), found.passwordHash)) {
            throw ApiException("INVALID_CREDENTIALS", "비밀번호를 확인하세요.", 401)
        }
        refreshTokenRepository.revokeAll(userId)
        userRepository.delete(userId)
    }

    private fun issue(user: UserDto): AuthResponse {
        val rawRefresh = newRefreshToken()
        refreshTokenRepository.create(
            userId = user.id,
            rawToken = rawRefresh,
            expiresAt = OffsetDateTime.now().plusDays(props.refreshTokenDays),
        )
        return AuthResponse(
            user = user,
            tokens = TokensDto(
                accessToken = jwtService.createAccessToken(user),
                refreshToken = rawRefresh,
                accessExpiresIn = props.accessTokenMinutes * 60,
            ),
        )
    }

    private fun newRefreshToken(): String {
        val bytes = ByteArray(48)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
