package app.quantcheck.backend

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Service
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Service
class MarketDataService(
    private val symbolRepository: SymbolRepository,
    private val candleRepository: CandleRepository,
    private val props: QuantCheckProperties,
    private val mapper: ObjectMapper,
) {
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
    private val stooqDate = DateTimeFormatter.BASIC_ISO_DATE

    fun searchSymbols(query: String, limit: Int): SearchResponse<SymbolDto> =
        symbolRepository.search(query, limit)

    fun symbol(ticker: String): SymbolDto {
        val base = symbolRepository.find(ticker) ?: throw ApiException("SYMBOL_NOT_FOUND", "종목을 찾을 수 없습니다.", 404)
        val latest = candleRepository.findCandles(base.ticker, base.dataEnd.minusDays(10), base.dataEnd).lastOrNull()
        return base.copy(currentPrice = latest?.close, asOf = latest?.date)
    }

    fun candles(ticker: String, start: LocalDate, end: LocalDate): List<Candle> {
        val symbol = symbolRepository.find(ticker) ?: throw ApiException("SYMBOL_NOT_FOUND", "종목을 찾을 수 없습니다.", 404)
        val existing = candleRepository.findCandles(symbol.ticker, start, end)
        if (existing.size >= 30 && existing.first().date <= start.plusDays(7) && existing.last().date >= end.minusDays(10)) {
            return existing
        }
        val fetchStart = start.minusDays(400)
        val fetched = fetchYahoo(symbol.ticker, fetchStart, end).ifEmpty {
            fetchStooq(symbol.ticker, fetchStart, end)
        }
        if (fetched.isEmpty()) {
            throw ApiException("MARKET_DATA_UNAVAILABLE", "시장 데이터를 가져오지 못했습니다.", 502)
        }
        candleRepository.upsert(fetched)
        return candleRepository.findCandles(symbol.ticker, start, end).also {
            if (it.size < 30) throw ApiException("INSUFFICIENT_DATA", "백테스트에 필요한 데이터가 부족합니다.", 400)
        }
    }

    private fun fetchStooq(ticker: String, start: LocalDate, end: LocalDate): List<Candle> {
        val uri: URI = UriComponentsBuilder.fromUriString(props.marketData.stooqBaseUrl)
            .queryParam("s", "${ticker.lowercase()}.us")
            .queryParam("i", "d")
            .queryParam("d1", stooqDate.format(start))
            .queryParam("d2", stooqDate.format(end))
            .build()
            .toUri()
        val request = HttpRequest.newBuilder(uri).GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) return emptyList()
        return response.body()
            .lineSequence()
            .drop(1)
            .mapNotNull { line ->
                val parts = line.split(',')
                if (parts.size < 6 || parts.any { it == "N/D" }) return@mapNotNull null
                runCatching {
                    Candle(
                        ticker = ticker.uppercase(),
                        date = LocalDate.parse(parts[0]),
                        open = parts[1].toDouble(),
                        high = parts[2].toDouble(),
                        low = parts[3].toDouble(),
                        close = parts[4].toDouble(),
                        adjustedClose = parts[4].toDouble(),
                        volume = parts[5].toLong(),
                    )
                }.getOrNull()
            }
            .toList()
    }

    private fun fetchYahoo(ticker: String, start: LocalDate, end: LocalDate): List<Candle> {
        val period1 = start.atStartOfDay().toEpochSecond(ZoneOffset.UTC)
        val period2 = end.plusDays(1).atStartOfDay().toEpochSecond(ZoneOffset.UTC)
        val uri = URI.create(
            "https://query1.finance.yahoo.com/v8/finance/chart/${ticker.uppercase()}" +
                "?period1=$period1&period2=$period2&interval=1d&events=history&includeAdjustedClose=true"
        )
        val request = HttpRequest.newBuilder(uri)
            .header("User-Agent", "Mozilla/5.0 QuantCheck/1.0")
            .GET()
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) return emptyList()
        val root = mapper.readTree(response.body())
        val result = root.path("chart").path("result").firstOrNull() ?: return emptyList()
        val timestamps = result.path("timestamp")
        val quote = result.path("indicators").path("quote").firstOrNull() ?: return emptyList()
        val adj = result.path("indicators").path("adjclose").firstOrNull()?.path("adjclose")
        val out = mutableListOf<Candle>()
        for (i in 0 until timestamps.size()) {
            val open = quote.path("open").path(i).takeIf { !it.isNull }?.asDouble() ?: continue
            val high = quote.path("high").path(i).takeIf { !it.isNull }?.asDouble() ?: continue
            val low = quote.path("low").path(i).takeIf { !it.isNull }?.asDouble() ?: continue
            val close = quote.path("close").path(i).takeIf { !it.isNull }?.asDouble() ?: continue
            val adjustedClose = adj?.path(i)?.takeIf { !it.isNull }?.asDouble() ?: close
            val volume = quote.path("volume").path(i).takeIf { !it.isNull }?.asLong() ?: 0L
            out += Candle(
                ticker = ticker.uppercase(),
                date = Instant.ofEpochSecond(timestamps.path(i).asLong()).atZone(ZoneOffset.UTC).toLocalDate(),
                open = open,
                high = high,
                low = low,
                close = close,
                adjustedClose = adjustedClose,
                volume = volume,
            )
        }
        return out
    }
}
