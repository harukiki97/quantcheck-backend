package app.quantcheck.backend

import org.springframework.stereotype.Service
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

@Service
class BacktestEngine {
    private val riskFreeRate = 0.042

    fun compute(job: JobRecord, candles: List<Candle>, options: BacktestOptionsDto): BacktestComputation {
        val sorted = candles.sortedBy { it.date }
        val maxLookback = maxLookback(job.strategySnapshot)
        if (sorted.size < maxLookback + 10) {
            throw ApiException("INSUFFICIENT_DATA_FOR_STRATEGY", "전략 파라미터보다 데이터 기간이 짧습니다.", 400)
        }

        val noCost = simulate(job.strategySnapshot, sorted, job.initialCapital, CostModel())
        val feeOnly = simulate(job.strategySnapshot, sorted, job.initialCapital, CostModel(feeRate = 0.001))
        val withSlippage = simulate(job.strategySnapshot, sorted, job.initialCapital, CostModel(feeRate = 0.001, slippageRate = 0.0005))
        val withTax = simulate(job.strategySnapshot, sorted, job.initialCapital, CostModel(feeRate = 0.001, slippageRate = 0.0005, taxRate = 0.22))

        val summary = summarize(withTax, job.initialCapital)
        val risk = riskMetrics(withTax)
        val timeseries = TimeseriesDto(
            dates = withTax.points.map { it.date },
            cumulativeReturn = withTax.points.map { it.value / job.initialCapital },
            drawdown = withTax.points.map { it.drawdown },
            benchmarkCumulativeReturn = benchmark(sorted),
        )
        val costBreakdown = CostBreakdownDto(
            noCost = CostStageDto(noCost.totalReturn(job.initialCapital), noCost.finalValue(), feeRate = 0.0),
            feeOnly = CostStageDto(feeOnly.totalReturn(job.initialCapital), feeOnly.finalValue(), feeRate = 0.001),
            withSlippage = CostStageDto(withSlippage.totalReturn(job.initialCapital), withSlippage.finalValue(), feeRate = 0.001, slippageRate = 0.0005),
            withTax = CostStageDto(withTax.totalReturn(job.initialCapital), withTax.finalValue(), feeRate = 0.001, slippageRate = 0.0005, taxRateOnProfit = 0.22),
        )
        val walkForward = if (options.includeWalkForward) walkForward(job, sorted, options) else emptyWalkForward()
        val monteCarlo = if (options.includeMonteCarlo) monteCarlo(withTax, options.monteCarloIterations.coerceIn(100, 2000)) else emptyMonteCarlo(withTax)
        return BacktestComputation(summary, costBreakdown, risk, timeseries, walkForward, monteCarlo, withTax.trades)
    }

    private fun simulate(snapshot: StrategySnapshotDto, candles: List<Candle>, initialCapital: Double, costs: CostModel): SimulationResult {
        var cash = initialCapital
        var shares = 0.0
        var costBasis = 0.0
        var peak = initialCapital
        var tradeId = 1
        var invested = false
        var currentBuyValue = 0.0
        val trades = mutableListOf<TradeDto>()
        val points = mutableListOf<EquityPoint>()

        candles.forEachIndexed { index, candle ->
            val signal = signal(snapshot, candles, index)
            if (signal == Signal.BUY && !invested && cash > 1.0) {
                val fill = candle.open * (1.0 + costs.slippageRate)
                val grossShares = cash / (fill * (1.0 + costs.feeRate))
                val amount = grossShares * fill
                val fee = amount * costs.feeRate
                val slippage = grossShares * candle.open * costs.slippageRate
                shares = grossShares
                cash -= amount + fee
                costBasis = amount + fee
                currentBuyValue = amount + fee
                invested = true
                val valueAfter = cash + shares * candle.close
                trades += TradeDto(tradeId++, "BUY", candle.date, fill, shares, amount, fee, slippage, 0.0, signal.label, valueAfter)
            } else if (signal == Signal.SELL && invested && shares > 0.0) {
                val fill = candle.open * (1.0 - costs.slippageRate)
                val amount = shares * fill
                val fee = amount * costs.feeRate
                val slippage = shares * candle.open * costs.slippageRate
                val taxableGain = max(0.0, amount - costBasis)
                val tax = taxableGain * costs.taxRate
                cash += amount - fee - tax
                val valueAfter = cash
                trades += TradeDto(tradeId++, "SELL", candle.date, fill, shares, amount, fee, slippage, tax, signal.label, valueAfter)
                shares = 0.0
                costBasis = 0.0
                currentBuyValue = 0.0
                invested = false
            }
            val value = cash + shares * candle.close
            peak = max(peak, value)
            val drawdown = if (peak == 0.0) 0.0 else value / peak - 1.0
            points += EquityPoint(candle.date, value, drawdown)
        }
        return SimulationResult(points, trades, currentBuyValue)
    }

    private fun signal(snapshot: StrategySnapshotDto, candles: List<Candle>, index: Int): Signal {
        if (index < 2) return Signal.HOLD
        val params = snapshot.params
        return when (snapshot.type.uppercase()) {
            "MA_CROSS" -> {
                val short = params.getValue("short_ma").toInt()
                val long = params.getValue("long_ma").toInt()
                if (index < long + 1) Signal.HOLD else {
                    val prevShort = ma(candles, index - 2, short)
                    val prevLong = ma(candles, index - 2, long)
                    val currShort = ma(candles, index - 1, short)
                    val currLong = ma(candles, index - 1, long)
                    when {
                        prevShort <= prevLong && currShort > currLong -> Signal.BUY
                        prevShort >= prevLong && currShort < currLong -> Signal.SELL
                        else -> Signal.HOLD
                    }
                }
            }
            "MOMENTUM" -> {
                val lookback = params.getValue("lookback_days").toInt()
                val threshold = params["threshold"] ?: 0.0
                if (index < lookback + 1) Signal.HOLD else {
                    val momentum = candles[index - 1].adjustedClose / candles[index - 1 - lookback].adjustedClose - 1.0
                    if (momentum > threshold) Signal.BUY else Signal.SELL
                }
            }
            "VOLATILITY_BREAKOUT" -> {
                if (index < 2) Signal.HOLD else {
                    val k = params.getValue("k")
                    val yesterday = candles[index - 1]
                    val target = candleTarget(yesterday, k)
                    if (yesterday.close > target) Signal.BUY else Signal.SELL
                }
            }
            else -> Signal.HOLD
        }
    }

    private fun candleTarget(candle: Candle, k: Double): Double = candle.close + (candle.high - candle.low) * k

    private fun ma(candles: List<Candle>, endInclusive: Int, period: Int): Double {
        val start = endInclusive - period + 1
        if (start < 0) return Double.NaN
        return candles.subList(start, endInclusive + 1).sumOf { it.adjustedClose } / period
    }

    private fun summarize(result: SimulationResult, initialCapital: Double): SummaryDto {
        val returns = result.dailyReturns()
        val final = result.finalValue()
        val total = final / initialCapital - 1.0
        val years = max(1.0 / 252.0, result.points.size / 252.0)
        val annualized = (final / initialCapital).pow(1.0 / years) - 1.0
        val volatility = stdev(returns) * sqrt(252.0)
        val sharpe = if (volatility == 0.0) 0.0 else (annualized - riskFreeRate) / volatility
        val mddPoint = result.points.minByOrNull { it.drawdown }
        val mddEnd = mddPoint?.date
        val mddStart = mddEnd?.let { end ->
            result.points.takeWhile { it.date <= end }.maxByOrNull { it.value }?.date
        }
        val sells = result.trades.filter { it.side == "SELL" }
        val wins = sells.count { it.portfolioValueAfter > initialCapital }
        return SummaryDto(
            totalReturn = total,
            annualizedReturn = annualized,
            mdd = mddPoint?.drawdown ?: 0.0,
            mddPeriod = if (mddStart != null && mddEnd != null) PeriodDto(mddStart, mddEnd) else null,
            sharpe = sharpe,
            volatilityAnnualized = volatility,
            winRate = if (sells.isEmpty()) 0.0 else wins.toDouble() / sells.size,
            tradeCount = result.trades.size,
            finalCapital = final,
        )
    }

    private fun riskMetrics(result: SimulationResult): RiskMetricsDto {
        val returns = result.dailyReturns()
        val summary = summarize(result, result.points.firstOrNull()?.value ?: 1.0)
        val downside = returns.filter { it < 0.0 }
        val downsideDev = stdev(downside) * sqrt(252.0)
        val sortino = if (downsideDev == 0.0) 0.0 else (summary.annualizedReturn - riskFreeRate) / downsideDev
        val calmar = if (summary.mdd == 0.0) 0.0 else summary.annualizedReturn / abs(summary.mdd)
        val sortedReturns = returns.sorted()
        val dayReturns = returns.mapIndexed { i, value -> DayReturnDto(result.points[i + 1].date, value) }
        return RiskMetricsDto(
            sortino = sortino,
            calmar = calmar,
            var95Daily = percentile(sortedReturns, 0.05),
            var99Daily = percentile(sortedReturns, 0.01),
            skewness = skewness(returns),
            kurtosis = kurtosis(returns),
            bestDay = dayReturns.maxByOrNull { it.returnValue },
            worstDay = dayReturns.minByOrNull { it.returnValue },
        )
    }

    private fun benchmark(candles: List<Candle>): List<Double> {
        val start = candles.firstOrNull()?.adjustedClose ?: return emptyList()
        return candles.map { it.adjustedClose / start }
    }

    private fun walkForward(job: JobRecord, candles: List<Candle>, options: BacktestOptionsDto): WalkForwardDto {
        val windows = mutableListOf<WalkForwardWindowDto>()
        var start = candles.first().date
        val last = candles.last().date
        var id = 1
        while (id <= 5) {
            val isStart = start
            val isEnd = isStart.plusYears(options.wfTrainYears.toLong()).minusDays(1)
            val oosStart = isEnd.plusDays(1)
            val oosEnd = oosStart.plusYears(options.wfTestYears.toLong()).minusDays(1)
            if (oosEnd > last) break
            val isCandles = candles.filter { it.date in isStart..isEnd }
            val oosCandles = candles.filter { it.date in oosStart..oosEnd }
            val bestParams = optimizeParams(job.strategySnapshot, isCandles, job.initialCapital)
            val tuned = job.strategySnapshot.copy(params = bestParams)
            val isResult = simulate(tuned, isCandles, job.initialCapital, CostModel(feeRate = 0.001, slippageRate = 0.0005, taxRate = 0.22))
            val oosResult = simulate(tuned, oosCandles, job.initialCapital, CostModel(feeRate = 0.001, slippageRate = 0.0005, taxRate = 0.22))
            val isSummary = summarize(isResult, job.initialCapital)
            val oosSummary = summarize(oosResult, job.initialCapital)
            windows += WalkForwardWindowDto(
                windowId = id,
                isPeriod = PeriodDto(isStart, isEnd),
                oosPeriod = PeriodDto(oosStart, oosEnd),
                isReturn = isSummary.totalReturn,
                oosReturn = oosSummary.totalReturn,
                isSharpe = isSummary.sharpe,
                oosSharpe = oosSummary.sharpe,
                bestParams = bestParams,
            )
            start = start.plusYears(1)
            id++
        }
        val avgIs = windows.map { it.isReturn }.average().takeIf { !it.isNaN() } ?: 0.0
        val avgOos = windows.map { it.oosReturn }.average().takeIf { !it.isNaN() } ?: 0.0
        val ratio = if (avgIs == 0.0) 0.0 else avgOos / avgIs
        val interpretation = when {
            ratio > 0.8 -> "ROBUST"
            ratio > 0.5 -> "MILD_OVERFITTING"
            ratio > 0.3 -> "MODERATE_OVERFITTING"
            else -> "SEVERE_OVERFITTING"
        }
        return WalkForwardDto(
            config = WalkForwardConfigDto(options.wfTrainYears, options.wfTestYears, 12),
            windows = windows,
            summary = WalkForwardSummaryDto(avgIs, avgOos, ratio, interpretation),
        )
    }

    private fun optimizeParams(snapshot: StrategySnapshotDto, candles: List<Candle>, initialCapital: Double): Map<String, Double> {
        if (candles.size < maxLookback(snapshot) + 10) return snapshot.params
        return when (snapshot.type.uppercase()) {
            "MA_CROSS" -> {
                val baseShort = snapshot.params.getValue("short_ma").toInt()
                val baseLong = snapshot.params.getValue("long_ma").toInt()
                val candidates = mutableListOf<Map<String, Double>>()
                listOf(baseShort - 10, baseShort, baseShort + 10).filter { it in 5..100 }.forEach { s ->
                    listOf(baseLong - 20, baseLong, baseLong + 20).filter { it in 20..300 && s < it }.forEach { l ->
                        candidates += mapOf("short_ma" to s.toDouble(), "long_ma" to l.toDouble())
                    }
                }
                candidates.maxByOrNull { params ->
                    simulate(snapshot.copy(params = params), candles, initialCapital, CostModel()).totalReturn(initialCapital)
                } ?: snapshot.params
            }
            "MOMENTUM" -> {
                val base = snapshot.params.getValue("lookback_days").toInt()
                listOf(base - 30, base, base + 30)
                    .filter { it in 5..252 }
                    .map { mapOf("lookback_days" to it.toDouble(), "threshold" to (snapshot.params["threshold"] ?: 0.0)) }
                    .maxByOrNull { simulate(snapshot.copy(params = it), candles, initialCapital, CostModel()).totalReturn(initialCapital) }
                    ?: snapshot.params
            }
            else -> snapshot.params
        }
    }

    private fun monteCarlo(result: SimulationResult, iterations: Int): MonteCarloDto {
        val returns = result.dailyReturns().ifEmpty { listOf(0.0) }
        val dates = result.points.map { it.date }
        val rng = Random(7)
        val paths = Array(iterations) {
            val arr = DoubleArray(dates.size)
            arr[0] = 1.0
            for (i in 1 until dates.size) {
                arr[i] = arr[i - 1] * (1.0 + returns[rng.nextInt(returns.size)])
            }
            arr
        }
        fun quantileAt(day: Int, p: Double): Double {
            val values = paths.map { it[day] }.sorted()
            return percentile(values, p)
        }
        val p5 = dates.indices.map { quantileAt(it, 0.05) }
        val p25 = dates.indices.map { quantileAt(it, 0.25) }
        val p50 = dates.indices.map { quantileAt(it, 0.50) }
        val p75 = dates.indices.map { quantileAt(it, 0.75) }
        val p95 = dates.indices.map { quantileAt(it, 0.95) }
        val finals = paths.map { it.last() - 1.0 }.sorted()
        val histogram = histogram(finals, 12)
        val negativeProb = finals.count { it < 0.0 }.toDouble() / finals.size
        return MonteCarloDto(
            iterations = iterations,
            method = "BOOTSTRAP_RETURNS",
            quantileCurves = MonteCarloCurvesDto(dates, p5, p25, p50, p75, p95),
            finalReturnDistribution = MonteCarloDistributionDto(
                p5 = percentile(finals, 0.05),
                p25 = percentile(finals, 0.25),
                p50 = percentile(finals, 0.50),
                p75 = percentile(finals, 0.75),
                p95 = percentile(finals, 0.95),
                histogram = histogram,
            ),
            interpretation = MonteCarloInterpretationDto(
                best5PctFloor = percentile(finals, 0.05),
                negativeOutcomeProbability = negativeProb,
                messageCode = if (percentile(finals, 0.05) > 0.0) "POSITIVE_IN_WORST_CASE" else "DOWNSIDE_EXISTS",
            ),
        )
    }

    private fun emptyWalkForward(): WalkForwardDto =
        WalkForwardDto(WalkForwardConfigDto(3, 1, 12), emptyList(), WalkForwardSummaryDto(0.0, 0.0, 0.0, "NOT_RUN"))

    private fun emptyMonteCarlo(result: SimulationResult): MonteCarloDto =
        MonteCarloDto(
            iterations = 0,
            method = "NOT_RUN",
            quantileCurves = MonteCarloCurvesDto(result.points.map { it.date }, emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            finalReturnDistribution = MonteCarloDistributionDto(0.0, 0.0, 0.0, 0.0, 0.0, emptyList()),
            interpretation = MonteCarloInterpretationDto(0.0, 0.0, "NOT_RUN"),
        )

    private fun maxLookback(snapshot: StrategySnapshotDto): Int =
        when (snapshot.type.uppercase()) {
            "MA_CROSS" -> snapshot.params["long_ma"]?.toInt() ?: 60
            "MOMENTUM" -> snapshot.params["lookback_days"]?.toInt() ?: 120
            else -> 2
        }

    private fun stdev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean).pow(2) } / (values.size - 1))
    }

    private fun percentile(sortedValues: List<Double>, p: Double): Double {
        if (sortedValues.isEmpty()) return 0.0
        val pos = ((sortedValues.size - 1) * p).coerceIn(0.0, (sortedValues.size - 1).toDouble())
        val low = pos.toInt()
        val high = kotlin.math.ceil(pos).toInt()
        if (low == high) return sortedValues[low]
        return sortedValues[low] + (sortedValues[high] - sortedValues[low]) * (pos - low)
    }

    private fun skewness(values: List<Double>): Double {
        if (values.size < 3) return 0.0
        val mean = values.average()
        val sd = stdev(values)
        if (sd == 0.0) return 0.0
        return values.sumOf { ((it - mean) / sd).pow(3) } / values.size
    }

    private fun kurtosis(values: List<Double>): Double {
        if (values.size < 4) return 0.0
        val mean = values.average()
        val sd = stdev(values)
        if (sd == 0.0) return 0.0
        return values.sumOf { ((it - mean) / sd).pow(4) } / values.size
    }

    private fun histogram(sortedValues: List<Double>, bins: Int): List<HistogramBinDto> {
        if (sortedValues.isEmpty()) return emptyList()
        val min = sortedValues.first()
        val max = sortedValues.last()
        val width = ((max - min) / bins).takeIf { it > 0.0 } ?: 0.01
        return (0 until bins).map { index ->
            val start = min + width * index
            val end = if (index == bins - 1) max else start + width
            HistogramBinDto(start, end, sortedValues.count { it >= start && (it < end || index == bins - 1) })
        }
    }
}

data class CostModel(
    val feeRate: Double = 0.0,
    val slippageRate: Double = 0.0,
    val taxRate: Double = 0.0,
)

data class EquityPoint(
    val date: LocalDate,
    val value: Double,
    val drawdown: Double,
)

data class SimulationResult(
    val points: List<EquityPoint>,
    val trades: List<TradeDto>,
    val openCostBasis: Double,
) {
    fun finalValue(): Double = points.lastOrNull()?.value ?: 0.0
    fun totalReturn(initialCapital: Double): Double = if (initialCapital == 0.0) 0.0 else finalValue() / initialCapital - 1.0
    fun dailyReturns(): List<Double> =
        points.zipWithNext().map { (prev, curr) -> if (prev.value == 0.0) 0.0 else curr.value / prev.value - 1.0 }
}

enum class Signal(val label: String) {
    BUY("MA_CROSS_UP"),
    SELL("MA_CROSS_DOWN"),
    HOLD("HOLD"),
}
