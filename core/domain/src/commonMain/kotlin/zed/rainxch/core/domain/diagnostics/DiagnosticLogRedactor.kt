package zed.rainxch.core.domain.diagnostics

object DiagnosticLogRedactor {
    private const val REDACTED = "[REDACTED]"
    private const val REDACTED_USER = "<user>"
    private const val REDACTED_APP_DATA = "<app-data>"

    private const val SECRET_PARAMETER_NAMES =
        "access_token|refresh_token|id_token|token|api_key|apikey|client_secret|password"

    private val authorizationHeader =
        Regex("""(?i)\b(authorization\s*[:=]\s*)(bearer|token|basic)\s+([^\s,;\[\])}"']+)""")

    private val tokenHeader =
        Regex("""(?i)\b(x-github-token|x-access-token|x-auth-token|private-token)\s*[:=]\s*([^\s,;\[\])}"']+)""")

    private val bearerToken = Regex("""(?i)\bbearer\s+([A-Za-z0-9._~+/=-]{8,})""")

    private val credentialParameter = Regex("""(?i)\b($SECRET_PARAMETER_NAMES)=([^&\s'"\[\]()]+)""")

    // GitHub tokens carry their own prefix, so they're caught even without a header or parameter name.
    private val githubToken = Regex("""\b(?:gh[pousr]_[A-Za-z0-9]{16,}|github_pat_[A-Za-z0-9_]{20,})""")

    private val urlUserInfoPassword = Regex("""(?i)\b([a-z][a-z0-9+.-]*://)([^/\s:@]+):([^/\s@]+)@""")

    private val windowsUserPath =
        Regex("""(?i)([A-Za-z]:(?:\\\\|\\|/)Users(?:\\\\|\\|/))([^\\/\s"'`<>|:,;\]\)]+)""")

    private val posixUserPath =
        Regex("""(?<![A-Za-z0-9_.-])(/(?:Users|home)/)([^/\s"'`<>|:,;\]\)]+)""")

    private val androidAppDataPath =
        Regex("""(?<![A-Za-z0-9_.-])/data/(?:user/\d+|data)(?:/[^/\s"'`<>|:,;\]\)]+)?""")

    private val androidStoragePath =
        Regex("""(?<![A-Za-z0-9_.-])/storage/emulated/\d+""")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        result =
            authorizationHeader.replace(result) { match ->
                "${match.groupValues[1]}${match.groupValues[2]} $REDACTED"
            }
        result =
            tokenHeader.replace(result) { match ->
                "${match.groupValues[1]}: $REDACTED"
            }
        result = bearerToken.replace(result, "Bearer $REDACTED")
        result =
            credentialParameter.replace(result) { match ->
                "${match.groupValues[1]}=$REDACTED"
            }
        result = githubToken.replace(result, REDACTED)
        result =
            urlUserInfoPassword.replace(result) { match ->
                "${match.groupValues[1]}${match.groupValues[2]}:[REDACTED]@"
            }
        result =
            windowsUserPath.replace(result) { match ->
                "${match.groupValues[1]}$REDACTED_USER"
            }
        result =
            posixUserPath.replace(result) { match ->
                "${match.groupValues[1]}$REDACTED_USER"
            }
        result = androidAppDataPath.replace(result, REDACTED_APP_DATA)
        result = androidStoragePath.replace(result, REDACTED_APP_DATA)
        return result
    }
}
