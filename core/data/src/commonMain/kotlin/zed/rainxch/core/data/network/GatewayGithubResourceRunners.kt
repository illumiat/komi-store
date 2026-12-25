package zed.rainxch.core.data.network

import io.ktor.client.statement.HttpResponse
import zed.rainxch.core.data.scheduling.NetworkGateway
import zed.rainxch.core.data.scheduling.NetworkSource
import zed.rainxch.core.data.scheduling.NetworkTrafficClass
import zed.rainxch.core.domain.model.error.RateLimitResource
import zed.rainxch.core.domain.scheduling.TaskDemand

internal fun NetworkGateway?.githubResourceCredentialGroup(resource: RateLimitResource): String =
    this?.githubCredentialGroup(resource)
        ?: when (resource) {
            RateLimitResource.SEARCH -> "github-search:anon"
            RateLimitResource.GRAPHQL -> "github-graphql:anon"
            else -> "github-core:anon"
        }

internal fun githubResourceSourceKey(resource: RateLimitResource): String =
    when (resource) {
        RateLimitResource.SEARCH -> "github-search"
        RateLimitResource.GRAPHQL -> "github-graphql"
        else -> GatewayNetworkRunner.GITHUB_HOST
    }

@Suppress("LongParameterList")
suspend fun <T> GatewayNetworkRunner.runGithubResourceHttp(
    gateway: NetworkGateway?,
    resource: RateLimitResource,
    owner: String,
    operationId: String,
    source: NetworkSource,
    trafficClass: NetworkTrafficClass,
    demand: TaskDemand,
    userInitiated: Boolean,
    request: suspend () -> HttpResponse,
    decode: suspend (HttpResponse) -> T,
): T =
    runHostHttp(
        host = GatewayNetworkRunner.GITHUB_HOST,
        credentialGroup = gateway.githubResourceCredentialGroup(resource),
        sourceKey = githubResourceSourceKey(resource),
        owner = owner,
        operationId = operationId,
        source = source,
        trafficClass = trafficClass,
        demand = demand,
        userInitiated = userInitiated,
        request = request,
        decode = decode,
    )

@Suppress("LongParameterList")
suspend fun <T> GatewayNetworkRunner.runGithubSearchHttp(
    gateway: NetworkGateway?,
    owner: String,
    operationId: String,
    source: NetworkSource,
    trafficClass: NetworkTrafficClass = NetworkTrafficClass.InteractiveUi,
    demand: TaskDemand = TaskDemand.ForegroundNeeded,
    userInitiated: Boolean = true,
    request: suspend () -> HttpResponse,
    decode: suspend (HttpResponse) -> T,
): T =
    runGithubResourceHttp(
        gateway = gateway,
        resource = RateLimitResource.SEARCH,
        owner = owner,
        operationId = operationId,
        source = source,
        trafficClass = trafficClass,
        demand = demand,
        userInitiated = userInitiated,
        request = request,
        decode = decode,
    )

@Suppress("LongParameterList")
suspend fun <T> GatewayNetworkRunner.runGithubGraphqlHttp(
    gateway: NetworkGateway?,
    owner: String,
    operationId: String,
    source: NetworkSource,
    trafficClass: NetworkTrafficClass = NetworkTrafficClass.InteractiveUi,
    demand: TaskDemand = TaskDemand.ForegroundNeeded,
    userInitiated: Boolean = true,
    request: suspend () -> HttpResponse,
    decode: suspend (HttpResponse) -> T,
): T =
    runGithubResourceHttp(
        gateway = gateway,
        resource = RateLimitResource.GRAPHQL,
        owner = owner,
        operationId = operationId,
        source = source,
        trafficClass = trafficClass,
        demand = demand,
        userInitiated = userInitiated,
        request = request,
        decode = decode,
    )
