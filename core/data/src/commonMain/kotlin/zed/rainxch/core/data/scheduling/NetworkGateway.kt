package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.flow.SharedFlow
import zed.rainxch.core.domain.scheduling.FailureCode

// Narrow Gate 2 admission boundary. Every attempt gets an immediate 1-to-5 mechanical verdict
// without blocking on capacity; callers release local slots and wake via availabilitySignals.
interface NetworkGateway {
    val config: NetworkGatewayConfig
    val availabilitySignals: SharedFlow<Unit>
    val networkGeneration: Long

    suspend fun admit(
        egress: NetworkEgress,
        context: NetworkAttemptContext,
    ): Admission

    suspend fun release(lease: Lease)

    suspend fun reportSignal(
        egress: NetworkEgress,
        signal: AdapterSignal,
        context: NetworkAttemptContext? = null,
    )

    suspend fun acquireAuthFreeze(
        scope: AuthFreezeLease.Scope = AuthFreezeLease.Scope.GitHubApi,
        timeoutMs: Long = config.authFreezeDefaultTimeoutMs,
    ): AuthFreezeLease

    suspend fun onNetworkGenerationChanged()

    suspend fun resetSoftState()

    suspend fun updateConfig(config: NetworkGatewayConfig): Boolean

    sealed interface Admission {
        data class Grant(
            val lease: Lease,
        ) : Admission

        data class FailFast(
            val code: FailureCode,
            val retryAfterMs: Long? = null,
            val reason: String = code.wireName,
        ) : Admission

        data class SwitchHop(
            val code: FailureCode,
            val retryAfterMs: Long? = null,
            val reason: String = code.wireName,
        ) : Admission

        data class DeferUntil(
            val monotonicAtMs: Long,
            val reason: String,
        ) : Admission

        data class WaitSignal(
            val bucketId: String,
            val reason: String = bucketId,
        ) : Admission
    }

    class Lease internal constructor(
        internal val id: Long,
    )
}
