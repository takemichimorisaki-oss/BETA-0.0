package com.example.data.ai

import com.example.data.util.AppDiagnosticLogger
import com.google.firebase.ai.type.APINotConfiguredException
import com.google.firebase.ai.type.ContentBlockedException
import com.google.firebase.ai.type.InvalidAPIKeyException
import com.google.firebase.ai.type.PermissionMissingException
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.SerializationException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ServiceDisabledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

private const val TAG = "GeminiRateLimiterQueue"

enum class GeminiRequestPriority(val rank: Int) {
    INTERACTIVE(0),
    BACKGROUND(1)
}

data class GeminiQuotaSnapshot(
    val rpmLimit: Int = GeminiRateLimiterQueue.DEFAULT_RPM,
    val requestsUsedLastMinute: Int = 0,
    val activeRequests: Int = 0,
    val queuedRequests: Int = 0,
    val effectiveConcurrency: Int = GeminiRateLimiterQueue.MAX_CONCURRENCY,
    val waitUntilMs: Long = 0L,
    val waitReason: String = "",
    val isDailyQuotaExhausted: Boolean = false,
    val dailyResetAtMs: Long = 0L,
    val dailyResetLabel: String = "",
    val recent429Count: Int = 0
) {
    fun remainingWaitSeconds(nowMs: Long = System.currentTimeMillis()): Int {
        if (waitUntilMs <= nowMs) return 0
        return (((waitUntilMs - nowMs) + 999L) / 1000L).toInt().coerceAtLeast(1)
    }

    fun readableWaitStatus(nowMs: Long = System.currentTimeMillis()): String {
        if (isDailyQuotaExhausted && dailyResetAtMs > nowMs) {
            return if (dailyResetLabel.isNotBlank()) {
                "Cuota diaria agotada. Reanuda automáticamente aprox. a las $dailyResetLabel."
            } else {
                "Cuota diaria agotada. Reanudará automáticamente al restablecerse."
            }
        }
        val sec = remainingWaitSeconds(nowMs)
        return if (sec > 0) {
            "Esperando límite de la API, reanuda en $sec s"
        } else {
            ""
        }
    }
}

class DailyQuotaExhaustedException(
    val resetAtMs: Long,
    val resetTimeLabel: String,
    message: String = "Se agotó la cuota diaria de la API. Reanuda aprox. a las $resetTimeLabel.",
    cause: Throwable? = null
) : IllegalStateException(message, cause)

class GeminiRateLimiterQueue(
    initialRpmLimit: Int = DEFAULT_RPM,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val jitterProviderMs: () -> Long = { Random.nextLong(450L, 1_650L) }
) {

    private class PendingSlot(
        val id: Long,
        val priority: GeminiRequestPriority,
        val deferred: CompletableDeferred<Unit>
    )

    private val mutex = Mutex()
    private val waiters = mutableListOf<PendingSlot>()
    private var nextWaiterId = 1L

    private var rpmLimit: Int = initialRpmLimit.coerceIn(MIN_RPM, MAX_RPM)
    private var maxAllowedConcurrency: Int = MAX_CONCURRENCY
    private var activeCount: Int = 0
    private var consecutiveSuccesses: Int = 0
    private var globalCooldownUntilMs: Long = 0L
    private var currentWaitReason: String = ""
    private var dailyQuotaBlockedUntilMs: Long = 0L
    private var dailyResetLabel: String = ""

    private val requestTimestampsMs = ArrayDeque<Long>()
    private val recent429TimestampsMs = ArrayDeque<Long>()

    private val _quotaSnapshot = MutableStateFlow(GeminiQuotaSnapshot(rpmLimit = rpmLimit))
    val quotaSnapshot: StateFlow<GeminiQuotaSnapshot> = _quotaSnapshot.asStateFlow()

    private val _autoResumeEvents = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    val autoResumeEvents: SharedFlow<Long> = _autoResumeEvents.asSharedFlow()

    suspend fun updateRpmLimit(newLimit: Int) {
        val clamped = newLimit.coerceIn(MIN_RPM, MAX_RPM)
        mutex.withLock {
            rpmLimit = clamped
            pruneWindowsLocked(clockMs())
            publishSnapshotLocked(clockMs())
        }
    }

    suspend fun restorePersistedDailyBlock(resetAtMs: Long, label: String) {
        val now = clockMs()
        mutex.withLock {
            if (resetAtMs > now) {
                dailyQuotaBlockedUntilMs = resetAtMs
                dailyResetLabel = label.ifBlank { formatLocalResetTime(resetAtMs) }
                globalCooldownUntilMs = maxOf(globalCooldownUntilMs, resetAtMs)
                currentWaitReason = "Cuota diaria agotada"
                publishSnapshotLocked(now)
            }
        }
    }

    suspend fun clearDailyQuotaBlockAndNotify(): Boolean {
        val shouldEmit: Boolean
        val now = clockMs()
        mutex.withLock {
            shouldEmit = dailyQuotaBlockedUntilMs > 0L || globalCooldownUntilMs > 0L
            dailyQuotaBlockedUntilMs = 0L
            dailyResetLabel = ""
            if (globalCooldownUntilMs > now) {
                globalCooldownUntilMs = 0L
            }
            currentWaitReason = ""
            recent429TimestampsMs.clear()
            maxAllowedConcurrency = MAX_CONCURRENCY
            publishSnapshotLocked(now)
        }
        if (shouldEmit) {
            _autoResumeEvents.tryEmit(now)
        }
        return shouldEmit
    }

    suspend fun checkAndClearExpiredCooldowns(): Boolean {
        val now = clockMs()
        val cleared: Boolean
        mutex.withLock {
            val hadDaily = dailyQuotaBlockedUntilMs in 1L..now
            val hadWait = globalCooldownUntilMs in 1L..now
            if (hadDaily) {
                dailyQuotaBlockedUntilMs = 0L
                dailyResetLabel = ""
                maxAllowedConcurrency = MAX_CONCURRENCY
                recent429TimestampsMs.clear()
            }
            if (hadWait) {
                globalCooldownUntilMs = 0L
                currentWaitReason = ""
            }
            pruneWindowsLocked(now)
            publishSnapshotLocked(now)
            cleared = hadDaily
        }
        if (cleared) {
            _autoResumeEvents.tryEmit(now)
        }
        return cleared
    }

    suspend fun refreshSnapshot() {
        val now = clockMs()
        mutex.withLock {
            pruneWindowsLocked(now)
            publishSnapshotLocked(now)
        }
    }

    suspend fun <T> execute(
        operationName: String,
        priority: GeminiRequestPriority = GeminiRequestPriority.BACKGROUND,
        maxRateLimitRetries: Int = 3,
        onWaitingStatus: (suspend (String) -> Unit)? = null,
        block: suspend () -> T
    ): T {
        var rateAttempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            acquireTurn(priority, onWaitingStatus)

            var recordedRateLimit = false
            try {
                val result = block()
                onRequestSucceeded()
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isDailyQuotaExhausted(e)) {
                    val resetAt = computeNextDailyResetMillis(clockMs(), extractRetryDelayMs(e))
                    val label = formatLocalResetTime(resetAt)
                    onDailyQuotaExhausted(resetAt, label)
                    throw DailyQuotaExhaustedException(
                        resetAtMs = resetAt,
                        resetTimeLabel = label,
                        cause = e
                    )
                }

                if (isRateLimitFailure(e) && rateAttempt < maxRateLimitRetries) {
                    recordedRateLimit = true
                    val explicitRetryMs = extractRetryDelayMs(e)
                    val waitMs = if (explicitRetryMs != null) {
                        if (explicitRetryMs > MAX_TRANSIENT_RETRY_WAIT_MS) {
                            val resetAt = clockMs() + explicitRetryMs
                            val label = formatLocalResetTime(resetAt)
                            onDailyQuotaExhausted(resetAt, label)
                            throw DailyQuotaExhaustedException(
                                resetAtMs = resetAt,
                                resetTimeLabel = label,
                                cause = e
                            )
                        }
                        explicitRetryMs.coerceIn(MIN_RETRY_WAIT_MS, MAX_BACKOFF_MS)
                    } else {
                        val exp = BASE_429_BACKOFF_MS * (1L shl rateAttempt.coerceAtMost(4))
                        (exp + jitterProviderMs()).coerceAtMost(MAX_BACKOFF_MS)
                    }
                    onRateLimitHit(waitMs)
                    val sec = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                    val msg = "Esperando límite de la API, reanuda en $sec s"
                    AppDiagnosticLogger.warn(
                        TAG,
                        "$operationName: 429 detectado (intento ${rateAttempt + 1}/$maxRateLimitRetries). $msg",
                        e
                    )
                    onWaitingStatus?.invoke(msg)
                    releaseConcurrencySlotOnly()
                    delayFn(waitMs)
                    rateAttempt++
                    continue
                }

                throw e
            } finally {
                if (!recordedRateLimit) {
                    releaseConcurrencySlotOnly()
                }
            }
        }
    }

    private suspend fun acquireTurn(
        priority: GeminiRequestPriority,
        onWaitingStatus: (suspend (String) -> Unit)?
    ) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val now = clockMs()
            var deferredToAwait: CompletableDeferred<Unit>? = null
            var waitDurationMs = 0L
            var waitMsg = ""

            mutex.withLock {
                pruneWindowsLocked(now)

                if (dailyQuotaBlockedUntilMs > now) {
                    val label = dailyResetLabel.ifBlank { formatLocalResetTime(dailyQuotaBlockedUntilMs) }
                    publishSnapshotLocked(now)
                    throw DailyQuotaExhaustedException(
                        resetAtMs = dailyQuotaBlockedUntilMs,
                        resetTimeLabel = label
                    )
                } else if (dailyQuotaBlockedUntilMs in 1L..now) {
                    dailyQuotaBlockedUntilMs = 0L
                    dailyResetLabel = ""
                    maxAllowedConcurrency = MAX_CONCURRENCY
                }

                if (activeCount < maxAllowedConcurrency && canReserveThisTurnLocked(priority)) {
                    val cooldownWait = (globalCooldownUntilMs - now).coerceAtLeast(0L)
                    val rpmWait = if (requestTimestampsMs.size >= rpmLimit) {
                        val oldest = requestTimestampsMs.first()
                        ((oldest + WINDOW_MS) - now + 50L).coerceAtLeast(50L)
                    } else 0L

                    val neededWait = maxOf(cooldownWait, rpmWait)
                    if (neededWait > 0L) {
                        waitDurationMs = neededWait.coerceAtMost(MAX_BACKOFF_MS)
                        val targetUntil = now + waitDurationMs
                        if (targetUntil > globalCooldownUntilMs) {
                            globalCooldownUntilMs = targetUntil
                        }
                        currentWaitReason = if (cooldownWait >= rpmWait) {
                            "Límite de la API"
                        } else {
                            "Límite configurado de $rpmLimit RPM"
                        }
                        val sec = ((waitDurationMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                        waitMsg = "Esperando límite de la API, reanuda en $sec s"
                        publishSnapshotLocked(now)
                    } else {
                        activeCount++
                        requestTimestampsMs.addLast(now)
                        if (globalCooldownUntilMs <= now) {
                            globalCooldownUntilMs = 0L
                            currentWaitReason = ""
                        }
                        publishSnapshotLocked(now)
                        return
                    }
                } else {
                    val slot = PendingSlot(
                        id = nextWaiterId++,
                        priority = priority,
                        deferred = CompletableDeferred()
                    )
                    waiters.add(slot)
                    deferredToAwait = slot.deferred
                    publishSnapshotLocked(now)
                }
            }

            if (waitDurationMs > 0L) {
                onWaitingStatus?.invoke(waitMsg)
                delayFn(waitDurationMs)
                continue
            }

            if (deferredToAwait != null) {
                try {
                    deferredToAwait.await()
                } catch (e: CancellationException) {
                    mutex.withLock {
                        waiters.removeAll { it.deferred === deferredToAwait }
                        publishSnapshotLocked(clockMs())
                    }
                    throw e
                }
            }
        }
    }

    private fun canReserveThisTurnLocked(priority: GeminiRequestPriority): Boolean {
        if (waiters.isEmpty()) return true
        val highestWaiting = waiters.minOfOrNull { it.priority.rank } ?: return true
        return priority.rank <= highestWaiting
    }

    private suspend fun releaseConcurrencySlotOnly() {
        val now = clockMs()
        mutex.withLock {
            if (activeCount > 0) activeCount--
            pruneWindowsLocked(now)
            wakeNextWaitersLocked()
            publishSnapshotLocked(now)
        }
    }

    private suspend fun onRequestSucceeded() {
        val now = clockMs()
        var recoveredCooldown = false
        mutex.withLock {
            consecutiveSuccesses++
            pruneWindowsLocked(now)
            if (maxAllowedConcurrency < MAX_CONCURRENCY &&
                consecutiveSuccesses >= SUCCESS_STREAK_FOR_RECOVERY &&
                recent429TimestampsMs.isEmpty()
            ) {
                maxAllowedConcurrency = MAX_CONCURRENCY
                AppDiagnosticLogger.info(TAG, "Estabilidad restaurada: concurrencia recuperada a $MAX_CONCURRENCY.")
            }
            if (globalCooldownUntilMs in 1L..now) {
                globalCooldownUntilMs = 0L
                currentWaitReason = ""
                recoveredCooldown = true
            }
            wakeNextWaitersLocked()
            publishSnapshotLocked(now)
        }
        if (recoveredCooldown) {
            _autoResumeEvents.tryEmit(now)
        }
    }

    private suspend fun onRateLimitHit(waitMs: Long) {
        val now = clockMs()
        mutex.withLock {
            consecutiveSuccesses = 0
            recent429TimestampsMs.addLast(now)
            pruneWindowsLocked(now)
            if (recent429TimestampsMs.size >= REPEATED_429_THRESHOLD && maxAllowedConcurrency > 1) {
                maxAllowedConcurrency = 1
                AppDiagnosticLogger.warn(TAG, "429 repetidos (${recent429TimestampsMs.size}); concurrencia reducida a 1.")
            }
            val nextUntil = now + waitMs.coerceAtMost(MAX_BACKOFF_MS)
            if (nextUntil > globalCooldownUntilMs) {
                globalCooldownUntilMs = nextUntil
            }
            currentWaitReason = "Límite 429 de Gemini"
            publishSnapshotLocked(now)
        }
    }

    private suspend fun onDailyQuotaExhausted(resetAtMs: Long, label: String) {
        val now = clockMs()
        mutex.withLock {
            consecutiveSuccesses = 0
            maxAllowedConcurrency = 1
            dailyQuotaBlockedUntilMs = maxOf(dailyQuotaBlockedUntilMs, resetAtMs)
            dailyResetLabel = label
            globalCooldownUntilMs = maxOf(globalCooldownUntilMs, dailyQuotaBlockedUntilMs)
            currentWaitReason = "Cuota diaria agotada"
            publishSnapshotLocked(now)
        }
        AppDiagnosticLogger.warn(
            TAG,
            "Cuota diaria agotada detectada. Reanudación estimada a las $label."
        )
    }

    private fun wakeNextWaitersLocked() {
        val available = (maxAllowedConcurrency - activeCount).coerceAtLeast(0)
        if (available <= 0 || waiters.isEmpty()) return
        waiters.sortWith(compareBy<PendingSlot> { it.priority.rank }.thenBy { it.id })
        val toWake = available.coerceAtMost(waiters.size)
        repeat(toWake) {
            val next = waiters.removeAt(0)
            next.deferred.complete(Unit)
        }
    }

    private fun pruneWindowsLocked(now: Long) {
        while (requestTimestampsMs.isNotEmpty() && now - requestTimestampsMs.first() >= WINDOW_MS) {
            requestTimestampsMs.removeFirst()
        }
        while (recent429TimestampsMs.isNotEmpty() && now - recent429TimestampsMs.first() >= RATE_LIMIT_MEMORY_MS) {
            recent429TimestampsMs.removeFirst()
        }
    }

    private fun publishSnapshotLocked(now: Long) {
        val isDaily = dailyQuotaBlockedUntilMs > now
        _quotaSnapshot.value = GeminiQuotaSnapshot(
            rpmLimit = rpmLimit,
            requestsUsedLastMinute = requestTimestampsMs.size,
            activeRequests = activeCount,
            queuedRequests = waiters.size,
            effectiveConcurrency = maxAllowedConcurrency,
            waitUntilMs = if (globalCooldownUntilMs > now) globalCooldownUntilMs else 0L,
            waitReason = if (globalCooldownUntilMs > now || isDaily) currentWaitReason else "",
            isDailyQuotaExhausted = isDaily,
            dailyResetAtMs = if (isDaily) dailyQuotaBlockedUntilMs else 0L,
            dailyResetLabel = if (isDaily) dailyResetLabel else "",
            recent429Count = recent429TimestampsMs.size
        )
    }

    companion object {
        // Constante editable para ajustar el límite de solicitudes por minuto (RPM) de Gemini.
        const val EDITABLE_RPM_LIMIT = 9
        const val DEFAULT_RPM = EDITABLE_RPM_LIMIT
        const val MIN_RPM = 4
        const val MAX_RPM = 25
        const val MAX_CONCURRENCY = 2
        const val WINDOW_MS = 60_000L
        const val MAX_BACKOFF_MS = 60_000L
        const val MIN_RETRY_WAIT_MS = 1_500L
        private const val BASE_429_BACKOFF_MS = 4_000L
        private const val RATE_LIMIT_MEMORY_MS = 120_000L
        private const val REPEATED_429_THRESHOLD = 2
        private const val SUCCESS_STREAK_FOR_RECOVERY = 6
        private const val MAX_TRANSIENT_RETRY_WAIT_MS = 10 * 60_000L

        private val RETRY_AFTER_REGEX = Regex(
            "(?:retry[-_\\s]?after|retrydelay|retry_delay|retry\\s+in|espera)\\s*[:=]?\\s*\"?(\\d+(?:\\.\\d+)?)\\s*(ms|s|sec|secs|seconds|m|min|minutes)?\"?",
            RegexOption.IGNORE_CASE
        )

        private val DAILY_QUOTA_PHRASES = listOf(
            "per_day",
            "per day",
            "requests_per_day",
            "requestsperday",
            "daily quota",
            "daily limit",
            "generate_requests_per_model_per_day",
            "free_tier_requests",
            "quota_limit_value: 0",
            "quota_limit_value\": 0",
            "exhausted your daily",
            "cuota diaria"
        )

        fun collectFullErrorText(e: Throwable): String {
            return generateSequence(e) { it.cause }
                .take(6)
                .mapNotNull { it.message }
                .joinToString(" | ")
                .lowercase()
        }

        fun isRateLimitFailure(e: Throwable): Boolean {
            if (e is QuotaExceededException) return true
            val msg = collectFullErrorText(e)
            return Regex("\\b429\\b").containsMatchIn(msg) ||
                "quota" in msg ||
                "rate limit" in msg ||
                "too many requests" in msg ||
                "resource_exhausted" in msg ||
                "resource exhausted" in msg
        }

        fun isDailyQuotaExhausted(e: Throwable): Boolean {
            val msg = collectFullErrorText(e)
            return DAILY_QUOTA_PHRASES.any { it in msg }
        }

        fun isTransientNetworkOrServerFailure(e: Throwable): Boolean {
            if (e is RequestTimeoutException ||
                e is TimeoutCancellationException ||
                e is SerializationException ||
                e is org.json.JSONException ||
                e is ServerException
            ) {
                return true
            }
            if (e is InvalidAPIKeyException ||
                e is ServiceDisabledException ||
                e is APINotConfiguredException ||
                e is PermissionMissingException ||
                e is ContentBlockedException ||
                e is PromptBlockedException
            ) {
                return false
            }
            val msg = collectFullErrorText(e)
            if ("app check" in msg || "appcheck" in msg || "attestation" in msg ||
                Regex("\\b(?:400|401|403|404)\\b").containsMatchIn(msg)
            ) {
                return false
            }
            if (generateSequence(e) { it.cause }.take(6).any { it is java.io.IOException }) {
                return true
            }
            return isRateLimitFailure(e) ||
                Regex("\\b(?:503|504)\\b").containsMatchIn(msg) ||
                "unavailable" in msg ||
                "overloaded" in msg ||
                "timeout" in msg ||
                "timed out" in msg
        }

        fun extractRetryDelayMs(e: Throwable): Long? {
            val rawChain = generateSequence(e) { it.cause }
                .take(6)
                .mapNotNull { it.message }
                .joinToString(" | ")
            val match = RETRY_AFTER_REGEX.find(rawChain) ?: return null
            val number = match.groupValues.getOrNull(1)?.toDoubleOrNull() ?: return null
            val unit = match.groupValues.getOrNull(2).orEmpty().lowercase()
            val millis = when {
                unit == "ms" -> number.toLong()
                unit.startsWith("m") -> (number * 60_000.0).toLong()
                else -> (number * 1_000.0).toLong()
            }
            return millis.takeIf { it > 0L }
        }

        fun computeNextDailyResetMillis(nowMs: Long, explicitDelayMs: Long? = null): Long {
            if (explicitDelayMs != null && explicitDelayMs > 60_000L) {
                return nowMs + explicitDelayMs
            }
            val ptZone = TimeZone.getTimeZone("America/Los_Angeles")
            val cal = Calendar.getInstance(ptZone).apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 5)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return maxOf(cal.timeInMillis, nowMs + 60_000L)
        }

        fun formatLocalResetTime(resetAtMs: Long): String {
            return SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(resetAtMs))
        }
    }
}
