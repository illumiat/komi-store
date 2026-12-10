package zed.rainxch.core.data.di

import org.koin.core.module.Module
import zed.rainxch.core.data.network.GitHubClientProvider
import zed.rainxch.core.data.scheduling.CredentialGenerationTracker
import zed.rainxch.core.data.scheduling.DefaultEgressCooldownSource
import zed.rainxch.core.data.scheduling.DefaultNetworkGateway
import zed.rainxch.core.data.scheduling.EgressCooldownSource
import zed.rainxch.core.data.scheduling.GatewayWindowFetcher
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.UpdateEgress
import zed.rainxch.core.data.scheduling.UpdateWindowFetcher

internal fun Module.registerSchedulingGateway() {
    single {
        CredentialGenerationTracker(
            tokenStore = get(),
            hostTokenRepository = get(),
            scope = get(),
        )
    }

    single<EgressCooldownSource> {
        DefaultEgressCooldownSource(
            rateLimitRepository = get(),
            credentialTracker = get(),
            monotonicClock = get(),
            scope = get(),
        )
    }

    single<NetworkGateway> {
        DefaultNetworkGateway(
            cooldownSource = get(),
            monotonicClock = get(),
            reporter = get(),
            scope = get(),
        )
    }

    single<UpdateWindowFetcher> {
        val clientProvider = get<GitHubClientProvider>()
        GatewayWindowFetcher(
            backendApiClient = get(),
            githubClient = { clientProvider.client },
            forgejoClientRegistry = get(),
            gateway = get(),
            updateEgress = UpdateEgress(get()),
            logger = get(),
        )
    }
}
