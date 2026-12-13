package zed.rainxch.core.data.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.core.module.Module
import zed.rainxch.core.data.download.AtomicFileFinalizer
import zed.rainxch.core.data.download.DownloadFileKeyLock
import zed.rainxch.core.data.local.db.dao.InstalledAppDao
import zed.rainxch.core.data.network.CoilHttpClientProvider
import zed.rainxch.core.data.network.DiscoveryAuxClientProvider
import zed.rainxch.core.data.network.GitHubClientProvider
import zed.rainxch.core.data.network.ProxyManager
import zed.rainxch.core.data.repository.InstalledAppsRepositoryImpl
import zed.rainxch.core.data.repository.InstalledAppsWindowCheckRunner
import zed.rainxch.core.data.scheduling.CredentialGenerationTracker
import zed.rainxch.core.data.scheduling.DefaultEgressCooldownSource
import zed.rainxch.core.data.scheduling.DefaultNetworkGateway
import zed.rainxch.core.data.scheduling.DefaultSceneRegistry
import zed.rainxch.core.data.scheduling.EgressCooldownSource
import zed.rainxch.core.data.scheduling.GatewayAuthFreezeController
import zed.rainxch.core.data.scheduling.GatewayWindowFetcher
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkGatewayConfig
import zed.rainxch.core.data.scheduling.PackageTarget
import zed.rainxch.core.data.scheduling.UpdateEgress
import zed.rainxch.core.data.scheduling.UpdateTasksImpl
import zed.rainxch.core.data.scheduling.UpdateWindowFetcher
import zed.rainxch.core.data.update.UpdateStore
import zed.rainxch.core.domain.logging.KomiStoreLogger
import zed.rainxch.core.domain.model.settings.ProxyScope
import zed.rainxch.core.domain.repository.InstalledAppsRepository
import zed.rainxch.core.domain.repository.TweaksRepository
import zed.rainxch.core.domain.scheduling.AuthFreezeController
import zed.rainxch.core.domain.scheduling.GatewayStatusObserver
import zed.rainxch.core.domain.scheduling.SceneRegistry
import zed.rainxch.core.domain.scheduling.UpdateTasks
import zed.rainxch.core.domain.scheduling.WriteSubmissionRunner

internal fun Module.registerSchedulingGateway() {
    single {
        DiscoveryAuxClientProvider(
            proxyConfigFlow = ProxyManager.configFlow(ProxyScope.DISCOVERY),
            appScope = get(),
        )
    }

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
        val appScope = get<CoroutineScope>()
        val tweaksRepository = get<TweaksRepository>()
        val gateway =
            DefaultNetworkGateway(
                cooldownSource = get(),
                monotonicClock = get(),
                reporter = get(),
                scope = appScope,
            )
        bindMaxConcurrentSetting(gateway, tweaksRepository, appScope)
        gateway
    }

    single<GatewayStatusObserver> {
        get<NetworkGateway>()
    }

    single<AuthFreezeController> {
        GatewayAuthFreezeController(
            gateway = get(),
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
            smartOverflowEnabled = true,
        )
    }

    registerSceneAndMediaPolicies()
}

// Mirrors the user's max concurrent channel setting (1..32) into the live gateway; per-source caps stay
// independent so extra channels backfill other sources instead of piling onto one host.
private fun bindMaxConcurrentSetting(
    gateway: NetworkGateway,
    tweaksRepository: TweaksRepository,
    appScope: CoroutineScope,
) {
    appScope.launch {
        tweaksRepository
            .getMaxConcurrentRequests()
            .distinctUntilChanged()
            .collect { cap ->
                val clamped = cap.coerceIn(1, NetworkGatewayConfig.MAX_GLOBAL_CONCURRENCY_CAP)
                val current = gateway.config
                if (current.globalMaxConcurrent != clamped || current.trafficClassMaxConcurrent != clamped) {
                    gateway.updateConfig(current.copy(globalMaxConcurrent = clamped, trafficClassMaxConcurrent = clamped))
                }
            }
    }
}

private fun Module.registerSceneAndMediaPolicies() {
    single {
        CoilHttpClientProvider(
            proxyConfigFlow = ProxyManager.configFlow(ProxyScope.DISCOVERY),
            gateway = get(),
            appScope = get(),
        )
    }

    single<SceneRegistry> {
        DefaultSceneRegistry()
    }

    single {
        WriteSubmissionRunner(
            scope = get(),
        )
    }

    single {
        DownloadFileKeyLock(
            reporter = get(),
        )
    }

    single {
        AtomicFileFinalizer(
            reporter = get(),
        )
    }
}

internal fun Module.registerScheduling() {
    registerSchedulingGateway()

    single {
        UpdateStore(
            database = get(),
            reporter = get(),
        )
    }

    single {
        InstalledAppsWindowCheckRunner(
            installedAppsDao = get(),
            installer = get(),
            clientProvider = get(),
            backendApiClient = get(),
            forgejoClientRegistry = get(),
            packageMonitor = get(),
            digestVerifier = get(),
            logger = get(),
            windowFetcher = get(),
            updateStore = get(),
            diagnosticReporter = get(),
            gateway = get(),
        )
    }

    single<UpdateTasks> {
        val installedAppsDao = get<InstalledAppDao>()
        UpdateTasksImpl(
            scope = get(),
            checker = get<InstalledAppsWindowCheckRunner>(),
            enabledPackages = {
                installedAppsDao
                    .getAllInstalledApps()
                    .first()
                    .filter { it.updateCheckEnabled }
                    .map { PackageTarget(it.packageName, it.sourceHost) }
            },
            logger = get<KomiStoreLogger>().withTag("UpdateTasks"),
            monotonicClock = get(),
            gateway = get(),
            reporter = get(),
        )
    }

    single<InstalledAppsRepository> {
        InstalledAppsRepositoryImpl(
            database = get(),
            installedAppsDao = get(),
            historyDao = get(),
            updateStore = get(),
            windowCheckRunner = get(),
            updateTasks = get(),
            logger = get(),
            diagnosticReporter = get(),
        )
    }
}
