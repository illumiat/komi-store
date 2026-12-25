package zed.rainxch.core.domain.navigation

import zed.rainxch.core.domain.model.account.HostNames

object KomiLinkRouter {
    private const val GITHUB_HOST = "github.com"
    private const val CODEBERG_HOST = "codeberg.org"
    private const val MIN_REPO_SEGMENTS = 2
    private const val RELEASE_TAG_MIN_SEGMENTS = 5
    private const val ISSUE_OR_PULL_MIN_SEGMENTS = 4
    private const val GITHUB_CODE_MIN_SEGMENTS = 4
    private const val FORGEJO_CODE_MIN_SEGMENTS = 5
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
        return resolveHostSegments(sourceHost, parsed.segments, trimmed)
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

    @Suppress("ReturnCount")
    private fun resolveHostSegments(
        sourceHost: String?,
        segments: List<String>,
        rawUrl: String,
    ): KomiResolvedTarget {
        if (segments.size < MIN_REPO_SEGMENTS) return KomiResolvedTarget.ExternalBrowser(rawUrl)
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (owner.lowercase() in NON_REPO_FIRST_SEGMENTS || repo.isEmpty()) {
            return KomiResolvedTarget.ExternalBrowser(rawUrl)
        }
        if (segments.size == MIN_REPO_SEGMENTS) {
            return KomiResolvedTarget.Repository(sourceHost, owner, repo)
        }
        return when (segments[2].lowercase()) {
            "releases" -> {
                if (segments.size >= RELEASE_TAG_MIN_SEGMENTS && segments[KIND_SEGMENT_INDEX].equals("tag", ignoreCase = true)) {
                    KomiResolvedTarget.Release(sourceHost, owner, repo, segments.drop(RELEASE_TAG_DROP_COUNT).joinToString("/"))
                } else {
                    KomiResolvedTarget.ExternalBrowser(rawUrl)
                }
            }

            "issues" -> {
                resolveNumberedItem(sourceHost, owner, repo, segments, isPull = false, rawUrl = rawUrl)
            }

            "pull", "pulls" -> {
                resolveNumberedItem(sourceHost, owner, repo, segments, isPull = true, rawUrl = rawUrl)
            }

            "blob", "tree" -> {
                if (segments.size < GITHUB_CODE_MIN_SEGMENTS) {
                    KomiResolvedTarget.ExternalBrowser(rawUrl)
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
            }

            "src" -> {
                resolveForgejoCodePath(sourceHost, owner, repo, segments, rawUrl)
            }

            else -> {
                KomiResolvedTarget.ExternalBrowser(rawUrl)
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
        rawUrl: String,
    ): KomiResolvedTarget {
        val number = segments.getOrNull(ISSUE_OR_PULL_MIN_SEGMENTS - 1)?.toIntOrNull()
        return when {
            number == null || number <= 0 -> KomiResolvedTarget.ExternalBrowser(rawUrl)
            isPull -> KomiResolvedTarget.PullRequest(sourceHost, owner, repo, number)
            else -> KomiResolvedTarget.Issue(sourceHost, owner, repo, number)
        }
    }

    private fun resolveForgejoCodePath(
        sourceHost: String?,
        owner: String,
        repo: String,
        segments: List<String>,
        rawUrl: String,
    ): KomiResolvedTarget {
        val kind = segments.getOrNull(KIND_SEGMENT_INDEX)?.lowercase()
        val validKind = kind == "branch" || kind == "tag" || kind == "commit"
        return if (segments.size >= FORGEJO_CODE_MIN_SEGMENTS && validKind) {
            val ref = segments[FORGEJO_REF_SEGMENT_INDEX]
            val path = segments.drop(FORGEJO_CODE_MIN_SEGMENTS).joinToString("/")
            val isTree = path.isEmpty() || rawUrl.substringBefore('?').substringBefore('#').endsWith("/")
            KomiResolvedTarget.CodePath(sourceHost, owner, repo, ref, path, isTree)
        } else {
            KomiResolvedTarget.ExternalBrowser(rawUrl)
        }
    }
}

private const val SCHEME_DELIMITER_LENGTH = 3
private const val PERCENT_ESCAPE_LENGTH = 3
private const val HEX_RADIX = 16

private data class ParsedHttpUrl(
    val host: String,
    val segments: List<String>,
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
    val authority = if (pathStart < 0) afterScheme else afterScheme.substring(0, pathStart)
    val host = authority.substringAfter('@').substringBefore(':')
    val rawPath =
        if (pathStart < 0 || afterScheme[pathStart] != '/') {
            ""
        } else {
            afterScheme.substring(pathStart).substringBefore('?').substringBefore('#')
        }
    val segments = rawPath.split('/').filter { it.isNotEmpty() }.map(::decodePercent)
    return host.takeIf { it.isNotBlank() }?.let { ParsedHttpUrl(it, segments) }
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
