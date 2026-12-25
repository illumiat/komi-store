package zed.rainxch.core.domain.navigation

import zed.rainxch.core.domain.model.account.HostNames

@Suppress("TooManyFunctions")
object KomiLinkRouter {
    private const val GITHUB_HOST = "github.com"
    private const val GITHUB_API_HOST = "api.github.com"
    private const val CODEBERG_HOST = "codeberg.org"
    private const val MIN_REPO_SEGMENTS = 2
    private const val RELEASE_TAG_MIN_SEGMENTS = 5
    private const val ISSUE_OR_PULL_MIN_SEGMENTS = 4
    private const val GITHUB_CODE_MIN_SEGMENTS = 4
    private const val FORGEJO_CODE_MIN_SEGMENTS = 5
    private const val FORGEJO_API_PREFIX_SIZE = 3
    private const val KIND_SEGMENT_INDEX = 3
    private const val RELEASE_TAG_DROP_COUNT = 4
    private const val FORGEJO_REF_SEGMENT_INDEX = 4
    private val SHORT_ISSUE_REGEX = Regex("^#(\\d+)$")
    private val NON_REPO_FIRST_SEGMENTS =
        setOf(
            "settings",
            "notifications",
            "explore",
            "marketplace",
            "topics",
            "trending",
            "collections",
            "events",
            "sponsors",
            "login",
            "signup",
            "join",
            "orgs",
            "organizations",
            "users",
            "search",
            "issues",
            "pulls",
            "about",
            "pricing",
            "features",
            "enterprise",
        )

    @Suppress("ReturnCount")
    fun resolve(
        rawUrl: String,
        customForgeHosts: Set<String> = emptySet(),
        context: KomiLinkContext? = null,
    ): KomiResolvedTarget {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return KomiResolvedTarget.ExternalBrowser(trimmed)

        SHORT_ISSUE_REGEX.matchEntire(trimmed)?.let { match ->
            val number = match.groupValues[1].toIntOrNull()
            return if (context != null && number != null && number > 0) {
                KomiResolvedTarget.Issue(
                    sourceHost = context.sourceHost,
                    owner = context.owner,
                    repo = context.repo,
                    number = number,
                )
            } else {
                KomiResolvedTarget.ExternalBrowser(trimmed)
            }
        }

        if (!trimmed.contains("://") && !trimmed.startsWith("mailto:", ignoreCase = true)) {
            return resolveRelativePath(trimmed, context)
        }

        val parsed = parseHttpUrl(trimmed) ?: return KomiResolvedTarget.ExternalBrowser(trimmed)
        val normalizedHost = HostNames.normalize(parsed.host)
        val allowedHosts = buildAllowedHosts(customForgeHosts, context)
        if (normalizedHost !in allowedHosts) {
            return KomiResolvedTarget.ExternalBrowser(trimmed)
        }

        val sourceHost = if (normalizedHost == GITHUB_HOST) null else normalizedHost
        val unwrapped = unwrapApiPath(parsed)
        return resolveHostSegments(
            sourceHost = sourceHost,
            scheme = parsed.scheme,
            webAuthority = unwrapped.webAuthority,
            segments = unwrapped.segments,
            rawUrl = trimmed,
            fromApiUrl = unwrapped.fromApiUrl,
        )
    }

    @Suppress("LongParameterList")
    fun resolveInboxThread(
        host: String,
        repoOwner: String,
        repoName: String,
        subjectType: String,
        subjectUrl: String?,
        latestCommentUrl: String? = null,
        customForgeHosts: Set<String> = emptySet(),
    ): KomiResolvedTarget {
        val normalizedHost = HostNames.normalize(host)
        val sourceHost = if (normalizedHost.isEmpty() || normalizedHost == GITHUB_HOST) null else normalizedHost
        val owner = repoOwner.trim()
        val repo = repoName.trim()
        val hasRepo = owner.isNotEmpty() && repo.isNotEmpty()
        val context = if (hasRepo) KomiLinkContext(sourceHost = sourceHost, owner = owner, repo = repo) else null
        val mergedHosts = if (normalizedHost.isNotEmpty()) customForgeHosts + normalizedHost else customForgeHosts
        val candidates = listOfNotNull(subjectUrl?.trim()?.takeIf { it.isNotEmpty() }, latestCommentUrl?.trim()?.takeIf { it.isNotEmpty() })
        val candidateMatch = resolveFirstInboxCandidate(candidates, mergedHosts, context)

        return when {
            candidateMatch.inApp != null -> {
                candidateMatch.inApp
            }

            subjectType.equals("Release", ignoreCase = true) && hasRepo -> {
                KomiResolvedTarget.Release(sourceHost = sourceHost, owner = owner, repo = repo, tag = "")
            }

            candidateMatch.webFallback != null -> {
                candidateMatch.webFallback
            }

            hasRepo -> {
                KomiResolvedTarget.Repository(sourceHost = sourceHost, owner = owner, repo = repo)
            }

            else -> {
                val fallbackHost = if (sourceHost == null) GITHUB_HOST else host.trim().ifBlank { sourceHost }
                KomiResolvedTarget.ExternalBrowser("https://$fallbackHost")
            }
        }
    }

    private fun resolveFirstInboxCandidate(
        candidates: List<String>,
        mergedHosts: Set<String>,
        context: KomiLinkContext?,
    ): InboxCandidateMatch {
        var inApp: KomiResolvedTarget? = null
        var webFallback: KomiResolvedTarget.ExternalBrowser? = null
        for (candidate in candidates) {
            if (inApp != null) break
            val resolved = resolve(candidate, customForgeHosts = mergedHosts, context = context)
            if (resolved !is KomiResolvedTarget.ExternalBrowser) {
                inApp = resolved
            } else if (webFallback == null && !isRawApiUrl(resolved.url)) {
                webFallback = resolved
            }
        }
        return InboxCandidateMatch(inApp = inApp, webFallback = webFallback)
    }

    // Converts GitHub / Forgejo notification API URLs into human-facing web URLs while
    // preserving numeric release IDs so the router still routes them to Release (WHATS_NEW).
    fun normalizeInboxSubjectUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() }
        val parsed = trimmed?.let(::parseHttpUrl)
        val unwrapped = parsed?.let(::unwrapApiPath)
        return when {
            trimmed == null -> {
                null
            }

            parsed == null || unwrapped == null || !unwrapped.fromApiUrl -> {
                trimmed
            }

            unwrapped.segments.size < MIN_REPO_SEGMENTS -> {
                "${parsed.scheme}://${unwrapped.webAuthority}"
            }

            else -> {
                val owner = unwrapped.segments[0]
                val repo = unwrapped.segments[1].removeSuffix(".git")
                normalizeApiSubpath("${parsed.scheme}://${unwrapped.webAuthority}/$owner/$repo", unwrapped.segments)
            }
        }
    }

    private fun normalizeApiSubpath(
        base: String,
        segments: List<String>,
    ): String {
        if (segments.size == MIN_REPO_SEGMENTS) return base
        val kind = segments[2].lowercase()
        val fourth = segments.getOrNull(KIND_SEGMENT_INDEX)
        val positiveNum = fourth?.toIntOrNull()?.takeIf { it > 0 }
        return when (kind) {
            "issues" -> if (positiveNum != null) "$base/issues/$positiveNum" else "$base/issues"
            "pull", "pulls" -> if (positiveNum != null) "$base/pull/$positiveNum" else "$base/pulls"
            "releases" -> normalizeReleaseSubpath(base, segments, fourth)
            "commits", "commit" -> if (!fourth.isNullOrBlank()) "$base/commit/$fourth" else "$base/commits"
            "discussions" -> if (positiveNum != null) "$base/discussions/$positiveNum" else "$base/discussions"
            else -> base
        }
    }

    private fun normalizeReleaseSubpath(
        base: String,
        segments: List<String>,
        fourth: String?,
    ): String {
        val isTagPath = fourth.equals("tag", ignoreCase = true) || fourth.equals("tags", ignoreCase = true)
        return when {
            segments.size >= RELEASE_TAG_MIN_SEGMENTS && isTagPath -> {
                "$base/releases/tag/${segments.drop(RELEASE_TAG_DROP_COUNT).joinToString("/")}"
            }

            fourth?.toLongOrNull() != null -> {
                "$base/releases/$fourth"
            }

            else -> {
                "$base/releases"
            }
        }
    }

    private fun unwrapApiPath(parsed: ParsedHttpUrl): UnwrappedPath {
        val isGithubApi = parsed.host.equals(GITHUB_API_HOST, ignoreCase = true)
        val isForgejoApi =
            !isGithubApi &&
                parsed.segments.size >= FORGEJO_API_PREFIX_SIZE + MIN_REPO_SEGMENTS &&
                parsed.segments[0].equals("api", ignoreCase = true) &&
                parsed.segments[1].equals("v1", ignoreCase = true) &&
                parsed.segments[2].equals("repos", ignoreCase = true)
        return when {
            isGithubApi -> {
                val segments =
                    if (parsed.segments.firstOrNull()?.equals("repos", ignoreCase = true) == true) {
                        parsed.segments.drop(1)
                    } else {
                        parsed.segments
                    }
                UnwrappedPath(webAuthority = GITHUB_HOST, segments = segments, fromApiUrl = true)
            }

            isForgejoApi -> {
                UnwrappedPath(
                    webAuthority = parsed.authority,
                    segments = parsed.segments.drop(FORGEJO_API_PREFIX_SIZE),
                    fromApiUrl = true,
                )
            }

            else -> {
                UnwrappedPath(webAuthority = parsed.authority, segments = parsed.segments, fromApiUrl = false)
            }
        }
    }

    private fun isRawApiUrl(url: String): Boolean {
        val parsed = parseHttpUrl(url) ?: return false
        val isGithubApi = parsed.host.equals(GITHUB_API_HOST, ignoreCase = true)
        val isForgejoApi =
            parsed.segments.size >= FORGEJO_API_PREFIX_SIZE &&
                parsed.segments[0].equals("api", ignoreCase = true) &&
                parsed.segments[1].equals("v1", ignoreCase = true) &&
                parsed.segments[2].equals("repos", ignoreCase = true)
        return isGithubApi || isForgejoApi
    }

    private fun buildAllowedHosts(
        customForgeHosts: Set<String>,
        context: KomiLinkContext?,
    ): Set<String> {
        val allowed = LinkedHashSet<String>()
        allowed += GITHUB_HOST
        allowed += CODEBERG_HOST
        customForgeHosts.forEach { host ->
            val normalized = HostNames.normalize(host)
            if (normalized.isNotEmpty()) allowed += normalized
        }
        context?.sourceHost?.let { host ->
            val normalized = HostNames.normalize(host)
            if (normalized.isNotEmpty()) allowed += normalized
        }
        return allowed
    }

    private fun resolveRelativePath(
        trimmed: String,
        context: KomiLinkContext?,
    ): KomiResolvedTarget {
        if (context == null || trimmed.startsWith("#")) {
            return KomiResolvedTarget.ExternalBrowser(trimmed)
        }
        val withoutQuery = trimmed.substringBefore('?').substringBefore('#')
        val normalized = normalizeRelativePath(withoutQuery)
        return if (normalized == null) {
            KomiResolvedTarget.ExternalBrowser(trimmed)
        } else {
            val isTree = withoutQuery.endsWith("/")
            KomiResolvedTarget.CodePath(
                sourceHost = context.sourceHost,
                owner = context.owner,
                repo = context.repo,
                ref = context.defaultBranch.ifBlank { "main" },
                path = normalized,
                isTree = isTree,
            )
        }
    }

    @Suppress("LongParameterList", "ReturnCount", "CyclomaticComplexMethod")
    private fun resolveHostSegments(
        sourceHost: String?,
        scheme: String,
        webAuthority: String,
        segments: List<String>,
        rawUrl: String,
        fromApiUrl: Boolean,
    ): KomiResolvedTarget {
        val rootWebUrl = "$scheme://$webAuthority"
        if (segments.size < MIN_REPO_SEGMENTS) {
            return KomiResolvedTarget.ExternalBrowser(if (fromApiUrl) rootWebUrl else rawUrl)
        }
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (owner.lowercase() in NON_REPO_FIRST_SEGMENTS || repo.isEmpty()) {
            return KomiResolvedTarget.ExternalBrowser(if (fromApiUrl) rootWebUrl else rawUrl)
        }
        val repoWebUrl = "$rootWebUrl/$owner/$repo"
        if (segments.size == MIN_REPO_SEGMENTS) {
            return KomiResolvedTarget.Repository(sourceHost, owner, repo)
        }
        val fallbackUrl = if (fromApiUrl) repoWebUrl else rawUrl
        return when (segments[2].lowercase()) {
            "releases" -> resolveReleaseSegment(sourceHost, owner, repo, segments, repoWebUrl, fallbackUrl)
            "issues" -> resolveNumberedItem(sourceHost, owner, repo, segments, isPull = false, fallbackUrl = fallbackUrl)
            "pull", "pulls" -> resolveNumberedItem(sourceHost, owner, repo, segments, isPull = true, fallbackUrl = fallbackUrl)
            "commits", "commit" -> resolveCommitWebTarget(repoWebUrl, segments, rawUrl, fromApiUrl)
            "discussions" -> resolveDiscussionWebTarget(repoWebUrl, segments, rawUrl, fromApiUrl)
            "blob", "tree" -> resolveGithubCodePath(sourceHost, owner, repo, segments, fallbackUrl)
            "src" -> resolveForgejoCodePath(sourceHost, owner, repo, segments, rawUrl, fallbackUrl)
            else -> KomiResolvedTarget.ExternalBrowser(fallbackUrl)
        }
    }

    private fun resolveCommitWebTarget(
        repoWebUrl: String,
        segments: List<String>,
        rawUrl: String,
        fromApiUrl: Boolean,
    ): KomiResolvedTarget {
        val sha = segments.getOrNull(KIND_SEGMENT_INDEX)?.takeIf { it.isNotBlank() }
        val url =
            when {
                sha != null -> "$repoWebUrl/commit/$sha"
                fromApiUrl -> "$repoWebUrl/commits"
                else -> rawUrl
            }
        return KomiResolvedTarget.ExternalBrowser(url)
    }

    private fun resolveDiscussionWebTarget(
        repoWebUrl: String,
        segments: List<String>,
        rawUrl: String,
        fromApiUrl: Boolean,
    ): KomiResolvedTarget {
        val number = segments.getOrNull(KIND_SEGMENT_INDEX)?.toIntOrNull()?.takeIf { it > 0 }
        val url =
            when {
                number != null -> "$repoWebUrl/discussions/$number"
                fromApiUrl -> "$repoWebUrl/discussions"
                else -> rawUrl
            }
        return KomiResolvedTarget.ExternalBrowser(url)
    }

    private fun resolveGithubCodePath(
        sourceHost: String?,
        owner: String,
        repo: String,
        segments: List<String>,
        fallbackUrl: String,
    ): KomiResolvedTarget =
        if (segments.size < GITHUB_CODE_MIN_SEGMENTS) {
            KomiResolvedTarget.ExternalBrowser(fallbackUrl)
        } else {
            KomiResolvedTarget.CodePath(
                sourceHost = sourceHost,
                owner = owner,
                repo = repo,
                ref = segments[KIND_SEGMENT_INDEX],
                path = segments.drop(GITHUB_CODE_MIN_SEGMENTS).joinToString("/"),
                isTree = segments[2].equals("tree", ignoreCase = true),
            )
        }

    @Suppress("LongParameterList")
    private fun resolveReleaseSegment(
        sourceHost: String?,
        owner: String,
        repo: String,
        segments: List<String>,
        repoWebUrl: String,
        fallbackUrl: String,
    ): KomiResolvedTarget {
        val fourth = segments.getOrNull(KIND_SEGMENT_INDEX)
        val isTagPath = fourth.equals("tag", ignoreCase = true) || fourth.equals("tags", ignoreCase = true)
        return when {
            segments.size >= RELEASE_TAG_MIN_SEGMENTS && isTagPath -> {
                KomiResolvedTarget.Release(sourceHost, owner, repo, segments.drop(RELEASE_TAG_DROP_COUNT).joinToString("/"))
            }

            segments.size == KIND_SEGMENT_INDEX || fourth?.toLongOrNull() != null -> {
                KomiResolvedTarget.Release(sourceHost, owner, repo, tag = "")
            }

            else -> {
                KomiResolvedTarget.ExternalBrowser(if (fallbackUrl == repoWebUrl) "$repoWebUrl/releases" else fallbackUrl)
            }
        }
    }

    @Suppress("LongParameterList")
    private fun resolveNumberedItem(
        sourceHost: String?,
        owner: String,
        repo: String,
        segments: List<String>,
        isPull: Boolean,
        fallbackUrl: String,
    ): KomiResolvedTarget {
        val number = segments.getOrNull(ISSUE_OR_PULL_MIN_SEGMENTS - 1)?.toIntOrNull()
        return when {
            number == null || number <= 0 -> KomiResolvedTarget.ExternalBrowser(fallbackUrl)
            isPull -> KomiResolvedTarget.PullRequest(sourceHost, owner, repo, number)
            else -> KomiResolvedTarget.Issue(sourceHost, owner, repo, number)
        }
    }

    @Suppress("LongParameterList")
    private fun resolveForgejoCodePath(
        sourceHost: String?,
        owner: String,
        repo: String,
        segments: List<String>,
        rawUrl: String,
        fallbackUrl: String,
    ): KomiResolvedTarget {
        val kind = segments.getOrNull(KIND_SEGMENT_INDEX)?.lowercase()
        val validKind = kind == "branch" || kind == "tag" || kind == "commit"
        return if (segments.size >= FORGEJO_CODE_MIN_SEGMENTS && validKind) {
            val ref = segments[FORGEJO_REF_SEGMENT_INDEX]
            val path = segments.drop(FORGEJO_CODE_MIN_SEGMENTS).joinToString("/")
            val isTree = path.isEmpty() || rawUrl.substringBefore('?').substringBefore('#').endsWith("/")
            KomiResolvedTarget.CodePath(sourceHost, owner, repo, ref, path, isTree)
        } else {
            KomiResolvedTarget.ExternalBrowser(fallbackUrl)
        }
    }
}

private const val SCHEME_DELIMITER_LENGTH = 3
private const val PERCENT_ESCAPE_LENGTH = 3
private const val HEX_RADIX = 16

private data class ParsedHttpUrl(
    val scheme: String,
    val authority: String,
    val host: String,
    val segments: List<String>,
)

private data class UnwrappedPath(
    val webAuthority: String,
    val segments: List<String>,
    val fromApiUrl: Boolean,
)

private data class InboxCandidateMatch(
    val inApp: KomiResolvedTarget?,
    val webFallback: KomiResolvedTarget.ExternalBrowser?,
)

private fun normalizeRelativePath(raw: String): String? {
    val cleaned = raw.removePrefix("./").removePrefix("/")
    val parts = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
    val stack = ArrayDeque<String>()
    for (part in parts) {
        if (part == "..") {
            if (stack.isEmpty()) return null
            stack.removeLast()
        } else {
            stack.addLast(part)
        }
    }
    return stack.joinToString("/").takeIf { it.isNotEmpty() }
}

private fun parseHttpUrl(rawUrl: String): ParsedHttpUrl? {
    val schemeSep = rawUrl.indexOf("://")
    val scheme = if (schemeSep > 0) rawUrl.substring(0, schemeSep).lowercase() else ""
    if (scheme != "https" && scheme != "http") return null
    val afterScheme = rawUrl.substring(schemeSep + SCHEME_DELIMITER_LENGTH)
    val pathStart = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
    val rawAuthority = if (pathStart < 0) afterScheme else afterScheme.substring(0, pathStart)
    val authority = rawAuthority.substringAfter('@')
    val host = extractHostFromAuthority(authority)
    val rawPath =
        if (pathStart < 0 || afterScheme[pathStart] != '/') {
            ""
        } else {
            afterScheme.substring(pathStart).substringBefore('?').substringBefore('#')
        }
    val segments = rawPath.split('/').filter { it.isNotEmpty() }.map(::decodePercent)
    return host.takeIf { it.isNotBlank() }?.let { ParsedHttpUrl(scheme, authority, it, segments) }
}

private fun extractHostFromAuthority(authority: String): String {
    if (authority.startsWith("[")) {
        val close = authority.indexOf(']')
        return if (close > 1) authority.substring(1, close) else ""
    }
    return authority.substringBefore(':')
}

private fun decodePercent(segment: String): String {
    if ('%' !in segment) return segment
    val bytes = ArrayList<Byte>(segment.length)
    var i = 0
    while (i < segment.length) {
        if (segment[i] == '%' && i + 2 < segment.length) {
            val decoded = segment.substring(i + 1, i + PERCENT_ESCAPE_LENGTH).toIntOrNull(HEX_RADIX)
            if (decoded != null) {
                bytes += decoded.toByte()
                i += PERCENT_ESCAPE_LENGTH
                continue
            }
        }
        segment[i].toString().encodeToByteArray().forEach { bytes += it }
        i += 1
    }
    return bytes.toByteArray().decodeToString()
}
