package app.quantcheck.backend

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.OffsetDateTime

@Repository
class BacktestRepository(
    private val jdbc: JdbcTemplate,
    private val mapper: ObjectMapper,
) {
    private val snapshotType = object : TypeReference<StrategySnapshotDto>() {}
    private val paramsType = object : TypeReference<Map<String, Double>>() {}
    private val histogramType = object : TypeReference<List<HistogramBinDto>>() {}

    fun createJob(userId: String, strategy: StrategyDto, request: BacktestRequest): BacktestAcceptedDto {
        val id = newId("j_")
        val snapshot = StrategySnapshotDto(strategy.id, strategy.name, strategy.symbol, strategy.type, strategy.params)
        jdbc.update(
            """
            INSERT INTO backtest_jobs(
              id, user_id, strategy_id, strategy_snapshot, symbol_snapshot,
              period_start, period_end, initial_capital, options, status
            )
            VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?::jsonb, 'PENDING')
            """.trimIndent(),
            id,
            userId,
            strategy.id,
            mapper.writeValueAsString(snapshot),
            strategy.symbol,
            request.period.start,
            request.period.end,
            request.initialCapital.bd(),
            mapper.writeValueAsString(request.options),
        )
        val createdAt = jdbc.queryForObject(
            "SELECT created_at FROM backtest_jobs WHERE id = ?",
            OffsetDateTime::class.java,
            id,
        ) ?: OffsetDateTime.now()
        return BacktestAcceptedDto(id, "PENDING", 45, createdAt)
    }

    fun findJob(userId: String, jobId: String): JobRecord? =
        jdbc.query(
            "SELECT * FROM backtest_jobs WHERE user_id = ? AND id = ?",
            { rs, _ ->
                JobRecord(
                    id = rs.getString("id"),
                    userId = rs.getString("user_id"),
                    strategyId = rs.getString("strategy_id"),
                    strategySnapshot = mapper.readValue(rs.getString("strategy_snapshot"), snapshotType),
                    symbol = rs.getString("symbol_snapshot"),
                    periodStart = rs.getObject("period_start", LocalDate::class.java),
                    periodEnd = rs.getObject("period_end", LocalDate::class.java),
                    initialCapital = rs.getBigDecimal("initial_capital").toDouble(),
                    status = rs.getString("status"),
                    errorCode = rs.getString("error_code"),
                    errorMessage = rs.getString("error_message"),
                    createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
                    startedAt = rs.getObject("started_at", OffsetDateTime::class.java),
                    completedAt = rs.getObject("completed_at", OffsetDateTime::class.java),
                )
            },
            userId,
            jobId,
        ).firstOrNull()

    fun updateRunning(jobId: String) {
        jdbc.update("UPDATE backtest_jobs SET status = 'RUNNING', started_at = now() WHERE id = ?", jobId)
    }

    fun updateCompleted(jobId: String) {
        jdbc.update("UPDATE backtest_jobs SET status = 'COMPLETED', completed_at = now() WHERE id = ?", jobId)
    }

    fun updateFailed(jobId: String, code: String, message: String) {
        jdbc.update(
            "UPDATE backtest_jobs SET status = 'FAILED', error_code = ?, error_message = ?, completed_at = now() WHERE id = ?",
            code,
            message,
            jobId,
        )
    }

    fun list(userId: String, page: Int, size: Int): PageResponse<BacktestHistoryItemDto> {
        val safeSize = size.coerceIn(1, 50)
        val offset = (page.coerceAtLeast(1) - 1) * safeSize
        val total = jdbc.queryForObject("SELECT count(*) FROM backtest_jobs WHERE user_id = ?", Int::class.java, userId) ?: 0
        val items = jdbc.query(
            """
            SELECT j.*,
              r.total_return,
              r.mdd,
              r.sharpe,
              r.final_capital
            FROM backtest_jobs j
            LEFT JOIN backtest_results r ON r.backtest_job_id = j.id
            WHERE j.user_id = ?
            ORDER BY j.created_at DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ ->
                BacktestHistoryItemDto(
                    id = rs.getString("id"),
                    status = rs.getString("status"),
                    strategy = mapper.readValue(rs.getString("strategy_snapshot"), snapshotType),
                    period = PeriodDto(
                        rs.getObject("period_start", LocalDate::class.java),
                        rs.getObject("period_end", LocalDate::class.java),
                    ),
                    initialCapital = rs.getBigDecimal("initial_capital").toDouble(),
                    totalReturn = rs.getBigDecimal("total_return")?.toDouble(),
                    mdd = rs.getBigDecimal("mdd")?.toDouble(),
                    sharpe = rs.getBigDecimal("sharpe")?.toDouble(),
                    finalCapital = rs.getBigDecimal("final_capital")?.toDouble(),
                    createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
                    completedAt = rs.getObject("completed_at", OffsetDateTime::class.java),
                    error = rs.getString("error_code")?.let { ErrorBody(it, rs.getString("error_message") ?: "백테스트가 실패했습니다.") },
                )
            },
            userId,
            safeSize,
            offset,
        )
        return PageResponse(items, page.coerceAtLeast(1), safeSize, total)
    }

    fun delete(userId: String, jobId: String) {
        val deleted = jdbc.update("DELETE FROM backtest_jobs WHERE user_id = ? AND id = ?", userId, jobId)
        if (deleted == 0) throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
    }

    @Transactional
    fun saveComputation(job: JobRecord, computation: BacktestComputation) {
        jdbc.update(
            """
            INSERT INTO backtest_results(
              backtest_job_id, total_return, annualized_return, mdd, mdd_start_date, mdd_end_date,
              sharpe, volatility, win_rate, trade_count, final_capital,
              no_cost_return, fee_only_return, with_slippage_return, with_tax_return,
              fee_rate, slippage_rate, tax_rate
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            job.id,
            computation.summary.totalReturn.bd(),
            computation.summary.annualizedReturn.bd(),
            computation.summary.mdd.bd(),
            computation.summary.mddPeriod?.start,
            computation.summary.mddPeriod?.end,
            computation.summary.sharpe.bd(),
            computation.summary.volatilityAnnualized.bd(),
            computation.summary.winRate.bd(),
            computation.summary.tradeCount,
            computation.summary.finalCapital.bd(),
            computation.costBreakdown.noCost.totalReturn.bd(),
            computation.costBreakdown.feeOnly.totalReturn.bd(),
            computation.costBreakdown.withSlippage.totalReturn.bd(),
            computation.costBreakdown.withTax.totalReturn.bd(),
            (computation.costBreakdown.feeOnly.feeRate ?: 0.0).bd(),
            (computation.costBreakdown.withSlippage.slippageRate ?: 0.0).bd(),
            (computation.costBreakdown.withTax.taxRateOnProfit ?: 0.0).bd(),
        )
        val risk = computation.riskMetrics
        jdbc.update(
            """
            INSERT INTO risk_metrics(
              backtest_job_id, sortino, calmar, var_95_daily, var_99_daily, skewness, kurtosis,
              best_day_date, best_day_return, worst_day_date, worst_day_return
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            job.id,
            risk.sortino.bd(),
            risk.calmar.bd(),
            risk.var95Daily.bd(),
            risk.var99Daily.bd(),
            risk.skewness.bd(),
            risk.kurtosis.bd(),
            risk.bestDay?.date,
            risk.bestDay?.returnValue?.bd(),
            risk.worstDay?.date,
            risk.worstDay?.returnValue?.bd(),
        )
        jdbc.batchUpdate(
            """
            INSERT INTO backtest_timeseries(backtest_job_id, date, cumulative_return, drawdown, benchmark_return)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            computation.timeseries.dates.indices.toList(),
            computation.timeseries.dates.size,
        ) { ps, index ->
            ps.setString(1, job.id)
            ps.setObject(2, computation.timeseries.dates[index])
            ps.setBigDecimal(3, computation.timeseries.cumulativeReturn[index].bd())
            ps.setBigDecimal(4, computation.timeseries.drawdown[index].bd())
            ps.setBigDecimal(5, computation.timeseries.benchmarkCumulativeReturn[index].bd())
        }
        jdbc.batchUpdate(
            """
            INSERT INTO backtest_trades(
              backtest_job_id, trade_id, side, trade_date, price, shares, amount,
              fee, slippage, tax, signal, portfolio_value_after
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            computation.trades,
            computation.trades.size,
        ) { ps, trade ->
            ps.setString(1, job.id)
            ps.setInt(2, trade.tradeId)
            ps.setString(3, trade.side)
            ps.setObject(4, trade.date)
            ps.setBigDecimal(5, trade.price.bd())
            ps.setBigDecimal(6, trade.shares.bd())
            ps.setBigDecimal(7, trade.amount.bd())
            ps.setBigDecimal(8, trade.fee.bd())
            ps.setBigDecimal(9, trade.slippage.bd())
            ps.setBigDecimal(10, trade.tax.bd())
            ps.setString(11, trade.signal)
            ps.setBigDecimal(12, trade.portfolioValueAfter.bd())
        }
        jdbc.batchUpdate(
            """
            INSERT INTO walkforward_windows(
              backtest_job_id, window_id, is_start, is_end, oos_start, oos_end,
              is_return, oos_return, is_sharpe, oos_sharpe, best_params
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            """.trimIndent(),
            computation.walkForward.windows,
            computation.walkForward.windows.size,
        ) { ps, window ->
            ps.setString(1, job.id)
            ps.setInt(2, window.windowId)
            ps.setObject(3, window.isPeriod.start)
            ps.setObject(4, window.isPeriod.end)
            ps.setObject(5, window.oosPeriod.start)
            ps.setObject(6, window.oosPeriod.end)
            ps.setBigDecimal(7, window.isReturn.bd())
            ps.setBigDecimal(8, window.oosReturn.bd())
            ps.setBigDecimal(9, window.isSharpe.bd())
            ps.setBigDecimal(10, window.oosSharpe.bd())
            ps.setString(11, mapper.writeValueAsString(window.bestParams))
        }
        val mc = computation.monteCarlo
        jdbc.update(
            """
            INSERT INTO monte_carlo_summary(
              backtest_job_id, iterations, method, final_p5, final_p25, final_p50, final_p75, final_p95,
              negative_outcome_prob, interpretation_code, histogram
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            """.trimIndent(),
            job.id,
            mc.iterations,
            mc.method,
            mc.finalReturnDistribution.p5.bd(),
            mc.finalReturnDistribution.p25.bd(),
            mc.finalReturnDistribution.p50.bd(),
            mc.finalReturnDistribution.p75.bd(),
            mc.finalReturnDistribution.p95.bd(),
            mc.interpretation.negativeOutcomeProbability.bd(),
            mc.interpretation.messageCode,
            mapper.writeValueAsString(mc.finalReturnDistribution.histogram),
        )
        val curveSize = mc.quantileCurves.dates.size
        val hasCompleteCurves = mc.method != "NOT_RUN" &&
            listOf(
                mc.quantileCurves.p5,
                mc.quantileCurves.p25,
                mc.quantileCurves.p50,
                mc.quantileCurves.p75,
                mc.quantileCurves.p95,
            ).all { it.size == curveSize }
        if (hasCompleteCurves) {
            jdbc.batchUpdate(
                """
                INSERT INTO monte_carlo_quantiles(backtest_job_id, date, p5, p25, p50, p75, p95)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                mc.quantileCurves.dates.indices.toList(),
                curveSize,
            ) { ps, index ->
                ps.setString(1, job.id)
                ps.setObject(2, mc.quantileCurves.dates[index])
                ps.setBigDecimal(3, mc.quantileCurves.p5[index].bd())
                ps.setBigDecimal(4, mc.quantileCurves.p25[index].bd())
                ps.setBigDecimal(5, mc.quantileCurves.p50[index].bd())
                ps.setBigDecimal(6, mc.quantileCurves.p75[index].bd())
                ps.setBigDecimal(7, mc.quantileCurves.p95[index].bd())
            }
        }
    }

    fun detail(userId: String, jobId: String): BacktestDetailDto {
        val job = findJob(userId, jobId) ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        val result = jdbc.query(
            """
            SELECT r.*, m.* FROM backtest_results r
            JOIN risk_metrics m ON m.backtest_job_id = r.backtest_job_id
            WHERE r.backtest_job_id = ?
            """.trimIndent(),
            { rs, _ ->
                val summary = SummaryDto(
                    totalReturn = rs.getBigDecimal("total_return").toDouble(),
                    annualizedReturn = rs.getBigDecimal("annualized_return").toDouble(),
                    mdd = rs.getBigDecimal("mdd").toDouble(),
                    mddPeriod = rs.getObject("mdd_start_date", LocalDate::class.java)?.let { start ->
                        PeriodDto(start, rs.getObject("mdd_end_date", LocalDate::class.java))
                    },
                    sharpe = rs.getBigDecimal("sharpe").dbl(),
                    volatilityAnnualized = rs.getBigDecimal("volatility").dbl(),
                    winRate = rs.getBigDecimal("win_rate").dbl(),
                    tradeCount = rs.getInt("trade_count"),
                    finalCapital = rs.getBigDecimal("final_capital").toDouble(),
                )
                BacktestDetailDto(
                    id = job.id,
                    status = job.status,
                    strategy = job.strategySnapshot,
                    period = PeriodDto(job.periodStart, job.periodEnd),
                    initialCapital = job.initialCapital,
                    executedAt = job.completedAt,
                    summary = summary,
                    costBreakdown = CostBreakdownDto(
                        noCost = CostStageDto(rs.getBigDecimal("no_cost_return").toDouble(), job.initialCapital * (1 + rs.getBigDecimal("no_cost_return").toDouble())),
                        feeOnly = CostStageDto(rs.getBigDecimal("fee_only_return").toDouble(), job.initialCapital * (1 + rs.getBigDecimal("fee_only_return").toDouble()), feeRate = rs.getBigDecimal("fee_rate").toDouble()),
                        withSlippage = CostStageDto(rs.getBigDecimal("with_slippage_return").toDouble(), job.initialCapital * (1 + rs.getBigDecimal("with_slippage_return").toDouble()), slippageRate = rs.getBigDecimal("slippage_rate").toDouble()),
                        withTax = CostStageDto(rs.getBigDecimal("with_tax_return").toDouble(), job.initialCapital * (1 + rs.getBigDecimal("with_tax_return").toDouble()), taxRateOnProfit = rs.getBigDecimal("tax_rate").toDouble()),
                    ),
                    riskMetrics = RiskMetricsDto(
                        sortino = rs.getBigDecimal("sortino").dbl(),
                        calmar = rs.getBigDecimal("calmar").dbl(),
                        var95Daily = rs.getBigDecimal("var_95_daily").dbl(),
                        var99Daily = rs.getBigDecimal("var_99_daily").dbl(),
                        skewness = rs.getBigDecimal("skewness").dbl(),
                        kurtosis = rs.getBigDecimal("kurtosis").dbl(),
                        bestDay = rs.getObject("best_day_date", LocalDate::class.java)?.let { DayReturnDto(it, rs.getBigDecimal("best_day_return").dbl()) },
                        worstDay = rs.getObject("worst_day_date", LocalDate::class.java)?.let { DayReturnDto(it, rs.getBigDecimal("worst_day_return").dbl()) },
                    ),
                )
            },
            jobId,
        ).firstOrNull()
        return result ?: throw ApiException("RESULT_NOT_READY", "아직 결과가 준비되지 않았습니다.", 409)
    }

    fun timeseries(userId: String, jobId: String): TimeseriesDto {
        findJob(userId, jobId) ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        val rows = jdbc.query(
            "SELECT * FROM backtest_timeseries WHERE backtest_job_id = ? ORDER BY date",
            { rs, _ ->
                Triple(
                    rs.getObject("date", LocalDate::class.java),
                    rs.getBigDecimal("cumulative_return").toDouble(),
                    rs.getBigDecimal("drawdown").toDouble(),
                ) to rs.getBigDecimal("benchmark_return").toDouble()
            },
            jobId,
        )
        return TimeseriesDto(
            dates = rows.map { it.first.first },
            cumulativeReturn = rows.map { it.first.second },
            drawdown = rows.map { it.first.third },
            benchmarkCumulativeReturn = rows.map { it.second },
        )
    }

    fun walkForward(userId: String, jobId: String): WalkForwardDto {
        findJob(userId, jobId) ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        val windows = jdbc.query(
            "SELECT * FROM walkforward_windows WHERE backtest_job_id = ? ORDER BY window_id",
            { rs, _ ->
                WalkForwardWindowDto(
                    windowId = rs.getInt("window_id"),
                    isPeriod = PeriodDto(rs.getObject("is_start", LocalDate::class.java), rs.getObject("is_end", LocalDate::class.java)),
                    oosPeriod = PeriodDto(rs.getObject("oos_start", LocalDate::class.java), rs.getObject("oos_end", LocalDate::class.java)),
                    isReturn = rs.getBigDecimal("is_return").toDouble(),
                    oosReturn = rs.getBigDecimal("oos_return").toDouble(),
                    isSharpe = rs.getBigDecimal("is_sharpe").dbl(),
                    oosSharpe = rs.getBigDecimal("oos_sharpe").dbl(),
                    bestParams = mapper.readValue(rs.getString("best_params"), paramsType),
                )
            },
            jobId,
        )
        val avgIs = windows.map { it.isReturn }.average().takeIf { !it.isNaN() } ?: 0.0
        val avgOos = windows.map { it.oosReturn }.average().takeIf { !it.isNaN() } ?: 0.0
        val ratio = if (avgIs == 0.0) 0.0 else avgOos / avgIs
        val interpretation = when {
            ratio > 0.8 -> "ROBUST"
            ratio > 0.5 -> "MILD_OVERFITTING"
            ratio > 0.3 -> "MODERATE_OVERFITTING"
            else -> "SEVERE_OVERFITTING"
        }
        return WalkForwardDto(WalkForwardConfigDto(3, 1, 12), windows, WalkForwardSummaryDto(avgIs, avgOos, ratio, interpretation))
    }

    fun monteCarlo(userId: String, jobId: String): MonteCarloDto {
        findJob(userId, jobId) ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        data class MonteCarloSummaryRow(
            val distribution: MonteCarloDistributionDto,
            val interpretation: MonteCarloInterpretationDto,
            val iterations: Int,
            val method: String,
        )
        val summary = jdbc.query(
            "SELECT * FROM monte_carlo_summary WHERE backtest_job_id = ?",
            { rs, _ ->
                MonteCarloSummaryRow(
                    distribution = MonteCarloDistributionDto(
                        p5 = rs.getBigDecimal("final_p5").toDouble(),
                        p25 = rs.getBigDecimal("final_p25").toDouble(),
                        p50 = rs.getBigDecimal("final_p50").toDouble(),
                        p75 = rs.getBigDecimal("final_p75").toDouble(),
                        p95 = rs.getBigDecimal("final_p95").toDouble(),
                        histogram = mapper.readValue(rs.getString("histogram"), histogramType),
                    ),
                    interpretation = MonteCarloInterpretationDto(
                        best5PctFloor = rs.getBigDecimal("final_p5").toDouble(),
                        negativeOutcomeProbability = rs.getBigDecimal("negative_outcome_prob").toDouble(),
                        messageCode = rs.getString("interpretation_code"),
                    ),
                    iterations = rs.getInt("iterations"),
                    method = rs.getString("method"),
                )
            },
            jobId,
        ).firstOrNull() ?: throw ApiException("RESULT_NOT_READY", "Monte Carlo 결과가 준비되지 않았습니다.", 409)
        val rows = jdbc.query(
            "SELECT * FROM monte_carlo_quantiles WHERE backtest_job_id = ? ORDER BY date",
            { rs, _ ->
                listOf(
                    rs.getObject("date", LocalDate::class.java),
                    rs.getBigDecimal("p5").toDouble(),
                    rs.getBigDecimal("p25").toDouble(),
                    rs.getBigDecimal("p50").toDouble(),
                    rs.getBigDecimal("p75").toDouble(),
                    rs.getBigDecimal("p95").toDouble(),
                )
            },
            jobId,
        )
        val curves = MonteCarloCurvesDto(
            dates = rows.map { it[0] as LocalDate },
            p5 = rows.map { it[1] as Double },
            p25 = rows.map { it[2] as Double },
            p50 = rows.map { it[3] as Double },
            p75 = rows.map { it[4] as Double },
            p95 = rows.map { it[5] as Double },
        )
        return MonteCarloDto(
            iterations = summary.iterations,
            method = summary.method,
            quantileCurves = curves,
            finalReturnDistribution = summary.distribution,
            interpretation = summary.interpretation,
        )
    }

    fun trades(userId: String, jobId: String, page: Int, size: Int): TradesPageDto {
        findJob(userId, jobId) ?: throw ApiException("BACKTEST_NOT_FOUND", "백테스트를 찾을 수 없습니다.", 404)
        val safeSize = size.coerceIn(1, 200)
        val offset = (page.coerceAtLeast(1) - 1) * safeSize
        val total = jdbc.queryForObject("SELECT count(*) FROM backtest_trades WHERE backtest_job_id = ?", Int::class.java, jobId) ?: 0
        val items = jdbc.query(
            "SELECT * FROM backtest_trades WHERE backtest_job_id = ? ORDER BY trade_id LIMIT ? OFFSET ?",
            { rs, _ ->
                TradeDto(
                    tradeId = rs.getInt("trade_id"),
                    side = rs.getString("side"),
                    date = rs.getObject("trade_date", LocalDate::class.java),
                    price = rs.getBigDecimal("price").toDouble(),
                    shares = rs.getBigDecimal("shares").toDouble(),
                    amount = rs.getBigDecimal("amount").toDouble(),
                    fee = rs.getBigDecimal("fee").toDouble(),
                    slippage = rs.getBigDecimal("slippage").toDouble(),
                    tax = rs.getBigDecimal("tax").toDouble(),
                    signal = rs.getString("signal"),
                    portfolioValueAfter = rs.getBigDecimal("portfolio_value_after").toDouble(),
                )
            },
            jobId,
            safeSize,
            offset,
        )
        return TradesPageDto(items, page.coerceAtLeast(1), safeSize, total)
    }
}

data class BacktestComputation(
    val summary: SummaryDto,
    val costBreakdown: CostBreakdownDto,
    val riskMetrics: RiskMetricsDto,
    val timeseries: TimeseriesDto,
    val walkForward: WalkForwardDto,
    val monteCarlo: MonteCarloDto,
    val trades: List<TradeDto>,
)
