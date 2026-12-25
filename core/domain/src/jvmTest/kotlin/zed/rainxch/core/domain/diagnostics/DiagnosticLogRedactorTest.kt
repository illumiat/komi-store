package zed.rainxch.core.domain.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals

class DiagnosticLogRedactorTest {
    @Test
    fun bearer_authorization_headers_are_redacted() {
        val input = "GET https://api.github.com/user (Authorization: Bearer ghp_1234567890abcdef)"
        val expected = "GET https://api.github.com/user (Authorization: Bearer [REDACTED])"
        assertEquals(expected, DiagnosticLogRedactor.redact(input))
    }

    @Test
    fun lowercase_authorization_headers_are_redacted() {
        val input = "authorization=token abcdef123456"
        assertEquals("authorization=token [REDACTED]", DiagnosticLogRedactor.redact(input))
    }

    @Test
    fun access_token_parameters_keep_the_rest_of_the_query() {
        val input = "GET /repos/komi-store?access_token=abc123&page=2 HTTP/1.1"
        assertEquals(
            "GET /repos/komi-store?access_token=[REDACTED]&page=2 HTTP/1.1",
            DiagnosticLogRedactor.redact(input),
        )
    }

    @Test
    fun token_parameters_are_redacted() {
        assertEquals(
            "https://example.test/callback?token=[REDACTED]",
            DiagnosticLogRedactor.redact("https://example.test/callback?token=secret-value"),
        )
    }

    @Test
    fun sensitive_token_headers_are_redacted() {
        val input = "X-GitHub-Token: ghp_abcdef123456"
        assertEquals("X-GitHub-Token: [REDACTED]", DiagnosticLogRedactor.redact(input))
    }

    @Test
    fun bare_github_tokens_are_redacted() {
        val input =
            "saved ghp_abcdefghijklmnopqrstuvwxyz0123456789 and " +
                "github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyz for octocat"
        assertEquals("saved [REDACTED] and [REDACTED] for octocat", DiagnosticLogRedactor.redact(input))
    }

    @Test
    fun plain_log_lines_are_unchanged() {
        val input = "TweaksViewModel: loaded update interval of 12 hours"
        assertEquals(input, DiagnosticLogRedactor.redact(input))
    }

    @Test
    fun url_userinfo_passwords_are_redacted() {
        assertEquals(
            "https://user:[REDACTED]@mirror.example/path?x=1",
            DiagnosticLogRedactor.redact("https://user:hunter2@mirror.example/path?x=1"),
        )
    }

    @Test
    fun local_user_and_android_app_data_paths_are_redacted_idempotently() {
        val windowsSingle = """IOException: C:\Users\alice\Documents\app.apk"""
        assertEquals(
            """IOException: C:\Users\<user>\Documents\app.apk""",
            DiagnosticLogRedactor.redact(windowsSingle),
        )

        val windowsJsonEscaped = """{"summary":"C:\\Users\\alice\\AppData\\Local\\komi\\log.txt"}"""
        assertEquals(
            """{"summary":"C:\\Users\\<user>\\AppData\\Local\\komi\\log.txt"}""",
            DiagnosticLogRedactor.redact(windowsJsonEscaped),
        )

        val macAndLinux = "read /Users/alice/Library/Caches/komi and /home/bob/.local/share/komi"
        assertEquals(
            "read /Users/<user>/Library/Caches/komi and /home/<user>/.local/share/komi",
            DiagnosticLogRedactor.redact(macAndLinux),
        )

        val androidPaths =
            "files /data/user/0/zed.rainxch.githubstore/files/a.apk, " +
                "/data/data/zed.rainxch.githubstore/databases/db and " +
                "/storage/emulated/0/Download/b.apk"
        val redactedAndroid = DiagnosticLogRedactor.redact(androidPaths)
        assertEquals(
            "files <app-data>/files/a.apk, <app-data>/databases/db and <app-data>/Download/b.apk",
            redactedAndroid,
        )
        assertEquals(redactedAndroid, DiagnosticLogRedactor.redact(redactedAndroid))

        val remoteUrl = "GET https://example.com/home/docs/index.html"
        assertEquals(remoteUrl, DiagnosticLogRedactor.redact(remoteUrl))
    }

    @Test
    fun redaction_is_idempotent() {
        val input =
            "Authorization: Bearer abcdef123456\n" +
                "GET /x?access_token=abc123&page=2\n" +
                "X-GitHub-Token: ghp_abcdef123456"
        val once = DiagnosticLogRedactor.redact(input)
        assertEquals(once, DiagnosticLogRedactor.redact(once))
    }
}
