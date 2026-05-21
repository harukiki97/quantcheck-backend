package app.quantcheck.backend

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import java.time.LocalDate
import java.time.OffsetDateTime

data class SignupRequest(
    @field:Email val email: String,
    @field:NotBlank val password: String,
    @field:NotBlank val nickname: String,
)

data class LoginRequest(
    @field:Email val email: String,
    @field:NotBlank val password: String,
)

data class RefreshRequest(val refreshToken: String)

data class GoogleLoginRequest(
    @field:NotBlank val idToken: String,
    val nonce: String? = null,
)

data class KakaoLoginRequest(
    @field:NotBlank val accessToken: String,
)

data class UpdateProfileRequest(
    @field:NotBlank val nickname: String,
)

data class DeleteAccountRequest(
    val password: String? = null,
)

data class PasswordResetRequest(
    @field:Email val email: String,
)

data class PasswordResetConfirmRequest(
    @field:Email val email: String,
    @field:NotBlank val code: String,
    @field:NotBlank val newPassword: String,
)

data class MessageResponse(
    val message: String,
)

data class AuthResponse(
    val user: UserDto,
    val tokens: TokensDto,
)

data class TokensDto(
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresIn: Long,
)

data class AccessTokenDto(
    val accessToken: String,
    val accessExpiresIn: Long,
)

data class UserDto(
    val id: String,
    val email: String,
    val nickname: String,
    val authProvider: String = "EMAIL",
    val avatarUrl: String? = null,
    val createdAt: OffsetDateTime,
)

data class SymbolDto(
    val ticker: String,
    val name: String,
    val exchange: String,
    val sector: String?,
    val currency: String = "USD",
    val dataStart: LocalDate,
    val dataEnd: LocalDate,
    val currentPrice: Double? = null,
    val asOf: LocalDate? = null,
)

data class SearchResponse<T>(
    val items: List<T>,
    val total: Int,
)

data class PageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val total: Int,
)

data class StrategyDto(
    val id: String,
    val name: String,
    val symbol: String,
    val type: String,
    val params: Map<String, Double>,
    val lastBacktest: LastBacktestDto?,
    val createdAt: OffsetDateTime,
    val updatedAt: OffsetDateTime,
)

data class LastBacktestDto(
    val jobId: String,
    val totalReturn: Double?,
    val executedAt: OffsetDateTime?,
)

data class CreateStrategyRequest(
    @field:NotBlank val name: String,
    @field:NotBlank val symbol: String,
    @field:NotBlank val type: String,
    val params: Map<String, Double>,
)

data class UpdateStrategyRequest(
    @field:NotBlank val name: String,
    @field:NotBlank val type: String,
    val params: Map<String, Double>,
)

data class PeriodDto(
    val start: LocalDate,
    val end: LocalDate,
)

data class BacktestRequest(
    val strategyId: String,
    val period: PeriodDto,
    @field:Min(100) val initialCapital: Double,
    val options: BacktestOptionsDto = BacktestOptionsDto(),
)

data class BacktestOptionsDto(
    val includeWalkForward: Boolean = true,
    val includeMonteCarlo: Boolean = true,
    val monteCarloIterations: Int = 1000,
    val wfTrainYears: Int = 3,
    val wfTestYears: Int = 1,
)

data class BacktestAcceptedDto(
    val jobId: String,
    val status: String,
    val estimatedSeconds: Int,
    val createdAt: OffsetDateTime,
)

data class ProgressDto(
    val percent: Int,
    val stage: String,
    val stageLabel: String,
    val message: String,
)

data class JobStatusDto(
    val jobId: String,
    val status: String,
    val progress: ProgressDto? = null,
    val startedAt: OffsetDateTime? = null,
    val completedAt: OffsetDateTime? = null,
    val estimatedRemainingSeconds: Int? = null,
    val resultUrl: String? = null,
    val error: ErrorBody? = null,
)

data class ErrorBody(
    val code: String,
    val message: String,
)

data class BacktestDetailDto(
    val id: String,
    val status: String,
    val strategy: StrategySnapshotDto,
    val period: PeriodDto,
    val initialCapital: Double,
    val executedAt: OffsetDateTime?,
    val summary: SummaryDto,
    val costBreakdown: CostBreakdownDto,
    val riskMetrics: RiskMetricsDto,
)

data class BacktestHistoryItemDto(
    val id: String,
    val status: String,
    val strategy: StrategySnapshotDto,
    val period: PeriodDto,
    val initialCapital: Double,
    val totalReturn: Double?,
    val mdd: Double?,
    val sharpe: Double?,
    val finalCapital: Double?,
    val createdAt: OffsetDateTime,
    val completedAt: OffsetDateTime?,
    val error: ErrorBody?,
)

data class StrategySnapshotDto(
    val id: String?,
    val name: String,
    val symbol: String,
    val type: String,
    val params: Map<String, Double>,
)

data class SummaryDto(
    val totalReturn: Double,
    val annualizedReturn: Double,
    val mdd: Double,
    val mddPeriod: PeriodDto?,
    val sharpe: Double,
    val volatilityAnnualized: Double,
    val winRate: Double,
    val tradeCount: Int,
    val finalCapital: Double,
)

data class CostBreakdownDto(
    val noCost: CostStageDto,
    val feeOnly: CostStageDto,
    val withSlippage: CostStageDto,
    val withTax: CostStageDto,
)

data class CostStageDto(
    val totalReturn: Double,
    val finalCapital: Double,
    val feeRate: Double? = null,
    val slippageRate: Double? = null,
    val taxRateOnProfit: Double? = null,
)

data class RiskMetricsDto(
    val sortino: Double,
    val calmar: Double,
    val var95Daily: Double,
    val var99Daily: Double,
    val skewness: Double,
    val kurtosis: Double,
    val bestDay: DayReturnDto?,
    val worstDay: DayReturnDto?,
)

data class DayReturnDto(
    val date: LocalDate,
    val returnValue: Double,
)

data class TimeseriesDto(
    val dates: List<LocalDate>,
    val cumulativeReturn: List<Double>,
    val drawdown: List<Double>,
    val benchmarkCumulativeReturn: List<Double>,
)

data class WalkForwardDto(
    val config: WalkForwardConfigDto,
    val windows: List<WalkForwardWindowDto>,
    val summary: WalkForwardSummaryDto,
)

data class WalkForwardConfigDto(
    val trainYears: Int,
    val testYears: Int,
    val stepMonths: Int,
)

data class WalkForwardWindowDto(
    val windowId: Int,
    val isPeriod: PeriodDto,
    val oosPeriod: PeriodDto,
    val isReturn: Double,
    val oosReturn: Double,
    val isSharpe: Double,
    val oosSharpe: Double,
    val bestParams: Map<String, Double>,
)

data class WalkForwardSummaryDto(
    val avgIsReturn: Double,
    val avgOosReturn: Double,
    val overfitRatio: Double,
    val interpretation: String,
)

data class MonteCarloDto(
    val iterations: Int,
    val method: String,
    val quantileCurves: MonteCarloCurvesDto,
    val finalReturnDistribution: MonteCarloDistributionDto,
    val interpretation: MonteCarloInterpretationDto,
)

data class MonteCarloCurvesDto(
    val dates: List<LocalDate>,
    val p5: List<Double>,
    val p25: List<Double>,
    val p50: List<Double>,
    val p75: List<Double>,
    val p95: List<Double>,
)

data class MonteCarloDistributionDto(
    val p5: Double,
    val p25: Double,
    val p50: Double,
    val p75: Double,
    val p95: Double,
    val histogram: List<HistogramBinDto>,
)

data class HistogramBinDto(
    val binStart: Double,
    val binEnd: Double,
    val count: Int,
)

data class MonteCarloInterpretationDto(
    val best5PctFloor: Double,
    val negativeOutcomeProbability: Double,
    val messageCode: String,
)

data class TradesPageDto(
    val items: List<TradeDto>,
    val page: Int,
    val size: Int,
    val total: Int,
)

data class TradeDto(
    val tradeId: Int,
    val side: String,
    val date: LocalDate,
    val price: Double,
    val shares: Double,
    val amount: Double,
    val fee: Double,
    val slippage: Double,
    val tax: Double,
    val signal: String?,
    val portfolioValueAfter: Double,
)

data class Candle(
    val ticker: String,
    val date: LocalDate,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val adjustedClose: Double,
    val volume: Long,
)

data class JobRecord(
    val id: String,
    val userId: String,
    val strategyId: String?,
    val strategySnapshot: StrategySnapshotDto,
    val symbol: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val initialCapital: Double,
    val status: String,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAt: OffsetDateTime,
    val startedAt: OffsetDateTime?,
    val completedAt: OffsetDateTime?,
)
