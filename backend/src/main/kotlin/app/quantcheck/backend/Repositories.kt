package app.quantcheck.backend

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

fun newId(prefix: String, size: Int = 17): String =
    prefix + UUID.randomUUID().toString().replace("-", "").take(size)

fun Double.bd(): BigDecimal = BigDecimal.valueOf(this)
fun BigDecimal?.dbl(): Double = this?.toDouble() ?: 0.0

@Repository
class UserRepository(private val jdbc: JdbcTemplate) {
    fun create(email: String, passwordHash: String?, nickname: String): UserDto {
        val id = newId("u_")
        try {
            jdbc.update(
                """
                INSERT INTO users(id, email, password_hash, nickname, auth_provider)
                VALUES (?, ?, ?, ?, 'EMAIL')
                """.trimIndent(),
                id,
                email.lowercase(),
                passwordHash,
                nickname,
            )
        } catch (ex: DuplicateKeyException) {
            throw ApiException("EMAIL_ALREADY_EXISTS", "이미 가입된 이메일입니다.", 409)
        }
        return findById(id) ?: error("Created user was not found")
    }

    @Transactional
    fun upsertGoogle(email: String, googleSub: String, nickname: String, avatarUrl: String?): UserDto {
        findByGoogleSub(googleSub)?.let {
            jdbc.update(
                "UPDATE users SET avatar_url = ?, updated_at = now() WHERE id = ?",
                avatarUrl,
                it.id,
            )
            return findById(it.id) ?: it
        }

        val existing = findByEmail(email)
        if (existing != null) {
            if (existing.googleSub != null && existing.googleSub != googleSub) {
                throw ApiException("GOOGLE_ACCOUNT_CONFLICT", "다른 Google 계정과 연결된 이메일입니다.", 409)
            }
            jdbc.update(
                """
                UPDATE users
                SET google_sub = ?, avatar_url = ?, updated_at = now()
                WHERE id = ?
                """.trimIndent(),
                googleSub,
                avatarUrl,
                existing.user.id,
            )
            return findById(existing.user.id) ?: existing.user
        }

        val id = newId("u_")
        try {
            jdbc.update(
                """
                INSERT INTO users(id, email, password_hash, nickname, auth_provider, google_sub, avatar_url)
                VALUES (?, ?, NULL, ?, 'GOOGLE', ?, ?)
                """.trimIndent(),
                id,
                email.lowercase(),
                nickname.take(50),
                googleSub,
                avatarUrl,
            )
        } catch (ex: DuplicateKeyException) {
            throw ApiException("EMAIL_ALREADY_EXISTS", "이미 가입된 이메일입니다.", 409)
        }
        return findById(id) ?: error("Created Google user was not found")
    }

    @Transactional
    fun upsertKakao(email: String?, kakaoId: String, nickname: String, avatarUrl: String?): UserDto {
        findByKakaoId(kakaoId)?.let {
            jdbc.update(
                "UPDATE users SET avatar_url = ?, updated_at = now() WHERE id = ?",
                avatarUrl,
                it.id,
            )
            return findById(it.id) ?: it
        }

        val normalizedEmail = email?.trim()?.lowercase()
            ?.takeIf { it.isNotBlank() }
            ?: "kakao_$kakaoId@kakao.quantcheck.local"
        val existing = findByEmail(normalizedEmail)
        if (existing != null) {
            if (existing.kakaoId != null && existing.kakaoId != kakaoId) {
                throw ApiException("KAKAO_ACCOUNT_CONFLICT", "다른 Kakao 계정과 연결된 이메일입니다.", 409)
            }
            jdbc.update(
                """
                UPDATE users
                SET kakao_id = ?, avatar_url = ?, updated_at = now()
                WHERE id = ?
                """.trimIndent(),
                kakaoId,
                avatarUrl,
                existing.user.id,
            )
            return findById(existing.user.id) ?: existing.user
        }

        val id = newId("u_")
        try {
            jdbc.update(
                """
                INSERT INTO users(id, email, password_hash, nickname, auth_provider, kakao_id, avatar_url)
                VALUES (?, ?, NULL, ?, 'KAKAO', ?, ?)
                """.trimIndent(),
                id,
                normalizedEmail,
                nickname.take(50),
                kakaoId,
                avatarUrl,
            )
        } catch (ex: DuplicateKeyException) {
            throw ApiException("EMAIL_ALREADY_EXISTS", "이미 가입된 이메일입니다.", 409)
        }
        return findById(id) ?: error("Created Kakao user was not found")
    }

    fun findByEmail(email: String): UserWithPassword? =
        jdbc.query(
            "SELECT * FROM users WHERE email = ?",
            { rs, _ ->
                UserWithPassword(
                    user = rs.toUserDto(),
                    passwordHash = rs.getString("password_hash"),
                    googleSub = rs.getString("google_sub"),
                    kakaoId = rs.getString("kakao_id"),
                )
            },
            email.lowercase(),
        ).firstOrNull()

    fun findByGoogleSub(googleSub: String): UserDto? =
        jdbc.query("SELECT * FROM users WHERE google_sub = ?", { rs, _ -> rs.toUserDto() }, googleSub).firstOrNull()

    fun findByKakaoId(kakaoId: String): UserDto? =
        jdbc.query("SELECT * FROM users WHERE kakao_id = ?", { rs, _ -> rs.toUserDto() }, kakaoId).firstOrNull()

    fun findById(id: String): UserDto? =
        jdbc.query(
            "SELECT * FROM users WHERE id = ?",
            { rs, _ -> rs.toUserDto() },
            id,
        ).firstOrNull()

    fun updateNickname(id: String, nickname: String): UserDto {
        val updated = jdbc.update(
            "UPDATE users SET nickname = ?, updated_at = now() WHERE id = ?",
            nickname.trim(),
            id,
        )
        if (updated == 0) throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)
        return findById(id) ?: throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)
    }

    fun updatePassword(id: String, passwordHash: String) {
        val updated = jdbc.update(
            "UPDATE users SET password_hash = ?, updated_at = now() WHERE id = ?",
            passwordHash,
            id,
        )
        if (updated == 0) throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)
    }

    fun delete(id: String) {
        val deleted = jdbc.update("DELETE FROM users WHERE id = ?", id)
        if (deleted == 0) throw ApiException("USER_NOT_FOUND", "사용자를 찾을 수 없습니다.", 404)
    }
}

private fun java.sql.ResultSet.toUserDto(): UserDto =
    UserDto(
        id = getString("id"),
        email = getString("email"),
        nickname = getString("nickname"),
        authProvider = getString("auth_provider"),
        avatarUrl = getString("avatar_url"),
        createdAt = getObject("created_at", OffsetDateTime::class.java),
    )

data class UserWithPassword(
    val user: UserDto,
    val passwordHash: String?,
    val googleSub: String?,
    val kakaoId: String?,
)

@Repository
class RefreshTokenRepository(
    private val jdbc: JdbcTemplate,
    private val jwtService: JwtService,
) {
    fun create(userId: String, rawToken: String, expiresAt: OffsetDateTime) {
        jdbc.update(
            "INSERT INTO refresh_tokens(id, user_id, token_hash, expires_at) VALUES (?, ?, ?, ?)",
            newId("rt_", 27),
            userId,
            jwtService.sha256(rawToken),
            expiresAt,
        )
    }

    fun validUserId(rawToken: String): String? =
        jdbc.query(
            """
            SELECT user_id FROM refresh_tokens
            WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > now()
            """.trimIndent(),
            { rs, _ -> rs.getString("user_id") },
            jwtService.sha256(rawToken),
        ).firstOrNull()

    fun revoke(rawToken: String) {
        jdbc.update(
            "UPDATE refresh_tokens SET revoked_at = now() WHERE token_hash = ?",
            jwtService.sha256(rawToken),
        )
    }

    fun revokeAll(userId: String) {
        jdbc.update("UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = ? AND revoked_at IS NULL", userId)
    }
}

@Repository
class PasswordResetRepository(
    private val jdbc: JdbcTemplate,
    private val jwtService: JwtService,
) {
    fun create(userId: String, code: String, expiresAt: OffsetDateTime) {
        jdbc.update(
            "UPDATE password_reset_codes SET used_at = now() WHERE user_id = ? AND used_at IS NULL",
            userId,
        )
        jdbc.update(
            """
            INSERT INTO password_reset_codes(id, user_id, code_hash, expires_at)
            VALUES (?, ?, ?, ?)
            """.trimIndent(),
            newId("pr_", 27),
            userId,
            jwtService.sha256("$userId:$code"),
            expiresAt,
        )
    }

    fun consume(userId: String, code: String): Boolean {
        val record = jdbc.query(
            """
            SELECT id, code_hash, attempts
            FROM password_reset_codes
            WHERE user_id = ? AND used_at IS NULL AND expires_at > now()
            ORDER BY created_at DESC
            LIMIT 1
            """.trimIndent(),
            { rs, _ ->
                PasswordResetRecord(
                    id = rs.getString("id"),
                    codeHash = rs.getString("code_hash"),
                    attempts = rs.getInt("attempts"),
                )
            },
            userId,
        ).firstOrNull() ?: return false

        if (record.attempts >= 5) {
            jdbc.update("UPDATE password_reset_codes SET used_at = now() WHERE id = ?", record.id)
            return false
        }

        val matches = jwtService.sha256("$userId:${code.trim()}") == record.codeHash
        if (!matches) {
            jdbc.update(
                "UPDATE password_reset_codes SET attempts = attempts + 1 WHERE id = ?",
                record.id,
            )
            return false
        }

        jdbc.update("UPDATE password_reset_codes SET used_at = now() WHERE id = ?", record.id)
        return true
    }
}

private data class PasswordResetRecord(
    val id: String,
    val codeHash: String,
    val attempts: Int,
)

@Repository
class SymbolRepository(private val jdbc: JdbcTemplate) {
    fun search(query: String, limit: Int): SearchResponse<SymbolDto> {
        val q = "%${query.uppercase()}%"
        val items = jdbc.query(
            """
            SELECT * FROM symbols
            WHERE is_active = true
              AND (ticker ILIKE ? OR name ILIKE ?)
            ORDER BY CASE WHEN ticker = ? THEN 0 ELSE 1 END, ticker
            LIMIT ?
            """.trimIndent(),
            { rs, _ -> rs.toSymbol() },
            q,
            "%$query%",
            query.uppercase(),
            limit.coerceIn(1, 20),
        )
        return SearchResponse(items, items.size)
    }

    fun find(ticker: String): SymbolDto? =
        jdbc.query("SELECT * FROM symbols WHERE ticker = ?", { rs, _ -> rs.toSymbol() }, ticker.uppercase()).firstOrNull()

    private fun java.sql.ResultSet.toSymbol(): SymbolDto =
        SymbolDto(
            ticker = getString("ticker"),
            name = getString("name"),
            exchange = getString("exchange"),
            sector = getString("sector"),
            currency = getString("currency"),
            dataStart = getObject("data_start", LocalDate::class.java),
            dataEnd = getObject("data_end", LocalDate::class.java),
        )
}

@Repository
class CandleRepository(private val jdbc: JdbcTemplate) {
    fun findCandles(ticker: String, start: LocalDate, end: LocalDate): List<Candle> =
        jdbc.query(
            """
            SELECT * FROM price_candles
            WHERE ticker = ? AND date BETWEEN ? AND ?
            ORDER BY date
            """.trimIndent(),
            { rs, _ ->
                Candle(
                    ticker = rs.getString("ticker"),
                    date = rs.getObject("date", LocalDate::class.java),
                    open = rs.getBigDecimal("open").toDouble(),
                    high = rs.getBigDecimal("high").toDouble(),
                    low = rs.getBigDecimal("low").toDouble(),
                    close = rs.getBigDecimal("close").toDouble(),
                    adjustedClose = rs.getBigDecimal("adjusted_close").toDouble(),
                    volume = rs.getLong("volume"),
                )
            },
            ticker.uppercase(),
            start,
            end,
        )

    fun upsert(candles: List<Candle>) {
        candles.chunked(500).forEach { chunk ->
            jdbc.batchUpdate(
                """
                INSERT INTO price_candles(ticker, date, open, high, low, close, adjusted_close, volume)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (ticker, date) DO UPDATE SET
                  open = EXCLUDED.open,
                  high = EXCLUDED.high,
                  low = EXCLUDED.low,
                  close = EXCLUDED.close,
                  adjusted_close = EXCLUDED.adjusted_close,
                  volume = EXCLUDED.volume
                """.trimIndent(),
                chunk,
                chunk.size,
            ) { ps, candle ->
                ps.setString(1, candle.ticker)
                ps.setObject(2, candle.date)
                ps.setBigDecimal(3, candle.open.bd())
                ps.setBigDecimal(4, candle.high.bd())
                ps.setBigDecimal(5, candle.low.bd())
                ps.setBigDecimal(6, candle.close.bd())
                ps.setBigDecimal(7, candle.adjustedClose.bd())
                ps.setLong(8, candle.volume)
            }
        }
    }
}

@Repository
class StrategyRepository(
    private val jdbc: JdbcTemplate,
    private val mapper: ObjectMapper,
) {
    private val mapType = object : TypeReference<Map<String, Double>>() {}

    fun list(userId: String, page: Int, size: Int): PageResponse<StrategyDto> {
        val safeSize = size.coerceIn(1, 50)
        val offset = (page.coerceAtLeast(1) - 1) * safeSize
        val total = jdbc.queryForObject("SELECT count(*) FROM strategies WHERE user_id = ?", Int::class.java, userId) ?: 0
        val items = jdbc.query(
            """
            SELECT s.*,
              j.id AS last_job_id,
              j.completed_at AS last_completed_at,
              r.total_return AS last_total_return
            FROM strategies s
            LEFT JOIN LATERAL (
              SELECT * FROM backtest_jobs bj
              WHERE bj.strategy_id = s.id AND bj.status = 'COMPLETED'
              ORDER BY bj.completed_at DESC NULLS LAST
              LIMIT 1
            ) j ON true
            LEFT JOIN backtest_results r ON r.backtest_job_id = j.id
            WHERE s.user_id = ?
            ORDER BY s.created_at DESC
            LIMIT ? OFFSET ?
            """.trimIndent(),
            { rs, _ -> rs.toStrategy(mapper, mapType) },
            userId,
            safeSize,
            offset,
        )
        return PageResponse(items, page.coerceAtLeast(1), safeSize, total)
    }

    fun create(userId: String, request: CreateStrategyRequest): StrategyDto {
        validateStrategy(request.type, request.params)
        val id = newId("s_")
        jdbc.update(
            """
            INSERT INTO strategies(id, user_id, symbol_ticker, name, type, params)
            VALUES (?, ?, ?, ?, ?, ?::jsonb)
            """.trimIndent(),
            id,
            userId,
            request.symbol.uppercase(),
            request.name,
            request.type.uppercase(),
            mapper.writeValueAsString(request.params),
        )
        return find(userId, id) ?: error("Created strategy was not found")
    }

    fun update(userId: String, id: String, request: UpdateStrategyRequest): StrategyDto {
        validateStrategy(request.type, request.params)
        val updated = jdbc.update(
            """
            UPDATE strategies
            SET name = ?, type = ?, params = ?::jsonb, updated_at = now()
            WHERE user_id = ? AND id = ?
            """.trimIndent(),
            request.name.trim(),
            request.type.uppercase(),
            mapper.writeValueAsString(request.params),
            userId,
            id,
        )
        if (updated == 0) throw ApiException("STRATEGY_NOT_FOUND", "전략을 찾을 수 없습니다.", 404)
        return find(userId, id) ?: throw ApiException("STRATEGY_NOT_FOUND", "전략을 찾을 수 없습니다.", 404)
    }

    fun find(userId: String, id: String): StrategyDto? =
        jdbc.query(
            """
            SELECT s.*, NULL AS last_job_id, NULL AS last_completed_at, NULL AS last_total_return
            FROM strategies s WHERE s.user_id = ? AND s.id = ?
            """.trimIndent(),
            { rs, _ -> rs.toStrategy(mapper, mapType) },
            userId,
            id,
        ).firstOrNull()

    fun delete(userId: String, id: String) {
        val deleted = jdbc.update("DELETE FROM strategies WHERE user_id = ? AND id = ?", userId, id)
        if (deleted == 0) throw ApiException("STRATEGY_NOT_FOUND", "전략을 찾을 수 없습니다.", 404)
    }
}

private fun java.sql.ResultSet.toStrategy(mapper: ObjectMapper, mapType: TypeReference<Map<String, Double>>): StrategyDto =
    StrategyDto(
        id = getString("id"),
        name = getString("name"),
        symbol = getString("symbol_ticker"),
        type = getString("type"),
        params = mapper.readValue(getString("params"), mapType),
        lastBacktest = getString("last_job_id")?.let {
            LastBacktestDto(
                jobId = it,
                totalReturn = getBigDecimal("last_total_return")?.toDouble(),
                executedAt = getObject("last_completed_at", OffsetDateTime::class.java),
            )
        },
        createdAt = getObject("created_at", OffsetDateTime::class.java),
        updatedAt = getObject("updated_at", OffsetDateTime::class.java),
    )

fun validateStrategy(type: String, params: Map<String, Double>) {
    when (type.uppercase()) {
        "MA_CROSS" -> {
            val short = params["short_ma"] ?: throw ApiException("INVALID_STRATEGY_PARAMS", "short_ma가 필요합니다.", 400)
            val long = params["long_ma"] ?: throw ApiException("INVALID_STRATEGY_PARAMS", "long_ma가 필요합니다.", 400)
            if (short !in 5.0..100.0 || long !in 20.0..300.0 || short >= long) {
                throw ApiException("INVALID_STRATEGY_PARAMS", "단기 이동평균은 5~100, 장기는 20~300이며 단기 < 장기여야 합니다.", 400)
            }
        }
        "MOMENTUM" -> {
            val lookback = params["lookback_days"] ?: throw ApiException("INVALID_STRATEGY_PARAMS", "lookback_days가 필요합니다.", 400)
            if (lookback !in 5.0..252.0) throw ApiException("INVALID_STRATEGY_PARAMS", "lookback_days는 5~252입니다.", 400)
        }
        "VOLATILITY_BREAKOUT" -> {
            val k = params["k"] ?: throw ApiException("INVALID_STRATEGY_PARAMS", "k가 필요합니다.", 400)
            if (k !in 0.1..2.0) throw ApiException("INVALID_STRATEGY_PARAMS", "k는 0.1~2.0입니다.", 400)
        }
        else -> throw ApiException("INVALID_STRATEGY_TYPE", "지원하지 않는 전략 타입입니다.", 400)
    }
}
