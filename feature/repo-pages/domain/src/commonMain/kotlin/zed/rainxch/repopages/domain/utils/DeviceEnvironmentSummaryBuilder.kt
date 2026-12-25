package zed.rainxch.repopages.domain.utils

import zed.rainxch.repopages.domain.model.DeviceEnvironmentInfo

object DeviceEnvironmentSummaryBuilder {
    private val SENSITIVE_PATH_REGEX = Regex("""(?:[A-Za-z]:\\|/data/|/storage/|/Users/|/home/)[^\s<>"]+""")
    private val TOKEN_PATTERN_REGEX = Regex("""(?:gh[opusr]_|github_pat_|Bearer\s+|token\s+)[A-Za-z0-9_\-.]+""", RegexOption.IGNORE_CASE)

    fun buildMarkdown(info: DeviceEnvironmentInfo): String {
        val safeApp = sanitizeField(info.appName)
        val safeVersion = sanitizeField(info.installedVersionName)
        val safeAbi = sanitizeField(info.abiVariant)
        val safeOs = sanitizeField(info.osApiLabel)
        val safeInstaller = sanitizeField(info.installerType)
        return buildString {
            appendLine("<details>")
            appendLine("<summary>Device Environment</summary>")
            appendLine()
            appendLine("- App: `$safeApp`")
            appendLine("- Version: `$safeVersion` (`${info.installedVersionCode}`)")
            appendLine("- ABI: `$safeAbi`")
            appendLine("- OS: `$safeOs`")
            appendLine("- Installer: `$safeInstaller`")
            appendLine("</details>")
        }.trimEnd()
    }

    private fun sanitizeField(raw: String): String =
        raw
            .replace(SENSITIVE_PATH_REGEX, "[redacted]")
            .replace(TOKEN_PATTERN_REGEX, "[redacted]")
            .replace("\r", " ")
            .replace("\n", " ")
            .replace("`", "")
            .trim()
            .ifEmpty { "unknown" }
}
