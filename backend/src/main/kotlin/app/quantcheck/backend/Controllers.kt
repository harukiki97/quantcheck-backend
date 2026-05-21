package app.quantcheck.backend

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val authService: AuthService,
) {
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    fun signup(@Valid @RequestBody request: SignupRequest): AuthResponse = authService.signup(request)

    @PostMapping("/login")
    fun login(@Valid @RequestBody request: LoginRequest): AuthResponse = authService.login(request)

    @PostMapping("/google")
    fun google(@Valid @RequestBody request: GoogleLoginRequest): AuthResponse = authService.googleLogin(request)

    @PostMapping("/kakao")
    fun kakao(@Valid @RequestBody request: KakaoLoginRequest): AuthResponse = authService.kakaoLogin(request)

    @PostMapping("/refresh")
    fun refresh(@RequestBody request: RefreshRequest): AccessTokenDto = authService.refresh(request)

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun logout(@RequestBody request: RefreshRequest) = authService.logout(request)

    @PostMapping("/password-reset/request")
    fun requestPasswordReset(@Valid @RequestBody request: PasswordResetRequest): MessageResponse =
        authService.requestPasswordReset(request)

    @PostMapping("/password-reset/confirm")
    fun confirmPasswordReset(@Valid @RequestBody request: PasswordResetConfirmRequest): MessageResponse =
        authService.confirmPasswordReset(request)

    @GetMapping("/me")
    fun me(authentication: Authentication): UserDto = authService.me(authentication.name)

    @PatchMapping("/me")
    fun updateMe(
        authentication: Authentication,
        @Valid @RequestBody request: UpdateProfileRequest,
    ): UserDto = authService.updateProfile(authentication.name, request)

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteMe(
        authentication: Authentication,
        @Valid @RequestBody request: DeleteAccountRequest,
    ) = authService.deleteAccount(authentication.name, request)
}

@RestController
@RequestMapping("/api/v1/symbols")
class SymbolController(
    private val marketDataService: MarketDataService,
) {
    @GetMapping
    fun search(
        @RequestParam q: String,
        @RequestParam(defaultValue = "10") limit: Int,
    ): SearchResponse<SymbolDto> = marketDataService.searchSymbols(q, limit)

    @GetMapping("/{ticker}")
    fun detail(@PathVariable ticker: String): SymbolDto = marketDataService.symbol(ticker)
}

@RestController
@RequestMapping("/api/v1/strategies")
class StrategyController(
    private val strategyRepository: StrategyRepository,
    private val marketDataService: MarketDataService,
) {
    @GetMapping
    fun list(
        authentication: Authentication,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<StrategyDto> = strategyRepository.list(authentication.name, page, size)

    @PostMapping
    fun create(
        authentication: Authentication,
        @Valid @RequestBody request: CreateStrategyRequest,
    ): ResponseEntity<StrategyDto> {
        marketDataService.symbol(request.symbol)
        val created = strategyRepository.create(authentication.name, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(created)
    }

    @GetMapping("/{id}")
    fun detail(authentication: Authentication, @PathVariable id: String): StrategyDto =
        strategyRepository.find(authentication.name, id) ?: throw ApiException("STRATEGY_NOT_FOUND", "전략을 찾을 수 없습니다.", 404)

    @PatchMapping("/{id}")
    fun update(
        authentication: Authentication,
        @PathVariable id: String,
        @Valid @RequestBody request: UpdateStrategyRequest,
    ): StrategyDto = strategyRepository.update(authentication.name, id, request)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(authentication: Authentication, @PathVariable id: String) {
        strategyRepository.delete(authentication.name, id)
    }
}

@RestController
@RequestMapping("/api/v1/backtests")
class BacktestController(
    private val backtestService: BacktestService,
    private val backtestRepository: BacktestRepository,
) {
    @GetMapping
    fun list(
        authentication: Authentication,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): PageResponse<BacktestHistoryItemDto> = backtestRepository.list(authentication.name, page, size)

    @PostMapping
    fun run(authentication: Authentication, @Valid @RequestBody request: BacktestRequest): ResponseEntity<BacktestAcceptedDto> =
        ResponseEntity.status(HttpStatus.ACCEPTED).body(backtestService.run(authentication.name, request))

    @GetMapping("/{id}/status")
    fun status(authentication: Authentication, @PathVariable id: String): JobStatusDto =
        backtestService.status(authentication.name, id)

    @GetMapping("/{id}")
    fun detail(authentication: Authentication, @PathVariable id: String): BacktestDetailDto =
        backtestRepository.detail(authentication.name, id)

    @GetMapping("/{id}/timeseries")
    fun timeseries(authentication: Authentication, @PathVariable id: String): TimeseriesDto =
        backtestRepository.timeseries(authentication.name, id)

    @GetMapping("/{id}/walkforward")
    fun walkForward(authentication: Authentication, @PathVariable id: String): WalkForwardDto =
        backtestRepository.walkForward(authentication.name, id)

    @GetMapping("/{id}/montecarlo")
    fun monteCarlo(authentication: Authentication, @PathVariable id: String): MonteCarloDto =
        backtestRepository.monteCarlo(authentication.name, id)

    @GetMapping("/{id}/trades")
    fun trades(
        authentication: Authentication,
        @PathVariable id: String,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "50") size: Int,
    ): TradesPageDto = backtestRepository.trades(authentication.name, id, page, size)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(authentication: Authentication, @PathVariable id: String) {
        backtestRepository.delete(authentication.name, id)
    }
}
