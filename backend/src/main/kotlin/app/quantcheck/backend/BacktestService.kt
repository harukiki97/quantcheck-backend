package app.quantcheck.backend

import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

@Service
class BacktestService(
    private val strategyRepository: StrategyRepository,
    private val backtestRepository: BacktestRepository,
    private val marketDataService: MarketDataService,
    private val backtestEngine: BacktestEngine,
) {
    private val executor = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceAtLeast(2))
    private val progress = ConcurrentHashMap<String, ProgressDto>()

    fun run(userId: String, request: BacktestRequest): BacktestAcceptedDto {
        val strategy = strategyRepository.find(userId, request.strategyId)
            ?: throw ApiException("STRATEGY_NOT_FOUND", "전략을 찾을 수 없습니다.", 404)
        if (request.period.end <= request.period.start) {
            throw ApiException("INVALID_PERIOD", "종료일은 시작일보다 뒤여야 합니다.", 400)
        }
        val accepted = backtestRepository.createJob(userId, strategy, request)
        progress[accepted.jobId] = ProgressDto(0, "PENDING", "큐 대기 중", "작업을 준비하고 있습니다.")
        executor.submit { execute(userId, accepted.jobId, request.options) }
        return accepted
    }

    fun status(userId: String, jobId: String): JobStatusDto {
        val job = backtestRepository.findJob(userId, jobId)
            ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        val currentProgress = progress[jobId]
        return when (job.status) {
            "COMPLETED" -> JobStatusDto(
                jobId = job.id,
                status = job.status,
                progress = currentProgress ?: ProgressDto(100, "FINALIZING", "완료", "결과 저장을 마쳤습니다."),
                startedAt = job.startedAt,
                completedAt = job.completedAt,
                resultUrl = "/api/v1/backtests/${job.id}",
            )
            "FAILED" -> JobStatusDto(
                jobId = job.id,
                status = job.status,
                progress = currentProgress,
                startedAt = job.startedAt,
                completedAt = job.completedAt,
                error = ErrorBody(job.errorCode ?: "BACKTEST_FAILED", job.errorMessage ?: "백테스트가 실패했습니다."),
            )
            else -> JobStatusDto(
                jobId = job.id,
                status = job.status,
                progress = currentProgress,
                startedAt = job.startedAt,
                estimatedRemainingSeconds = currentProgress?.percent?.let { ((100 - it) * 0.6).toInt() },
            )
        }
    }

    private fun execute(userId: String, jobId: String, options: BacktestOptionsDto) {
        runCatching {
            backtestRepository.updateRunning(jobId)
            update(jobId, 7, "LOADING_DATA", "데이터 로딩", "시장 데이터를 동기화합니다.")
            val job = backtestRepository.findJob(userId, jobId)
                ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
            val candles = marketDataService.candles(job.symbol, job.periodStart, job.periodEnd)
            update(jobId, 35, "SIMULATION", "시뮬레이션 실행 중", "${candles.size} 거래일을 계산합니다.")
            val computation = backtestEngine.compute(job, candles, options)
            update(jobId, 72, "RISK_METRICS", "리스크 지표 계산", "Sharpe, MDD, Sortino, VaR를 계산합니다.")
            update(jobId, 88, "MONTE_CARLO", "Monte Carlo 시뮬레이션", "${options.monteCarloIterations} paths")
            backtestRepository.saveComputation(job, computation)
            update(jobId, 100, "FINALIZING", "완료", "결과 저장을 마쳤습니다.")
            backtestRepository.updateCompleted(jobId)
        }.onFailure { ex ->
            val code = (ex as? ApiException)?.code ?: "BACKTEST_FAILED"
            val message = ex.message ?: "백테스트가 실패했습니다."
            progress[jobId] = ProgressDto(100, "FAILED", "실패", message)
            backtestRepository.updateFailed(jobId, code, message)
        }
    }

    private fun update(jobId: String, percent: Int, stage: String, label: String, message: String) {
        progress[jobId] = ProgressDto(percent, stage, label, message)
    }
}
