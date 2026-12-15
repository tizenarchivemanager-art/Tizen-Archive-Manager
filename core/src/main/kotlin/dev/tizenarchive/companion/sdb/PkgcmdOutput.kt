package dev.tizenarchive.companion.sdb

/**
 * How a `pkgcmd` run ended. [code] is the primary UI code: on a failed two-stage install it is the standard
 * attempt's code when present, otherwise the mount attempt's code. [message] comes from the watch.
 */
public class PkgcmdResult(
    public val success: Boolean,
    public val code: Int? = null,
    public val message: String? = null,
    /** Bounded raw output returned by the watch's package manager. */
    public val rawOutput: String? = null,
    /** Error code from the mount/store install attempt, including when no retry was possible. */
    public val mountCode: Int? = null,
    /** Error code from the standard install attempt, when it followed a mount failure. */
    public val standardCode: Int? = null,
)

/**
 * Reads the output of `pkgcmd -i/-u` line by line. Success is `key[end] val[ok]`; a failure shows as `key[error] val[<code>]`,
 * `key[end] val[fail]` or `processing result : <text> [<code>] failed`.
 */
public class PkgcmdOutput {
    private var endOk = false
    private var failed = false
    private var code: Int? = null
    private var message: String? = null
    private val raw = StringBuilder()
    private var truncated = false

    /** Feeds one line; returns the install percentage when the line carries one. */
    public fun feed(line: String): Int? {
        PERCENT.find(line)?.let { return it.groupValues[1].toIntOrNull()?.coerceIn(0, 100) }
        if (raw.length < MAX_RAW_OUTPUT_CHARS) {
            val remaining = MAX_RAW_OUTPUT_CHARS - raw.length
            raw.append(line.take(remaining.coerceAtLeast(0)))
            if (raw.length < MAX_RAW_OUTPUT_CHARS) raw.append('\n') else truncated = line.length + 1 > remaining
        } else {
            truncated = true
        }
        END.find(line)?.let { if (it.groupValues[1] == "ok") endOk = true else failed = true }
        ERROR.find(line)?.let { code = it.groupValues[1].toIntOrNull() ?: code }
        ERROR_DETAIL.find(line)?.let { message = it.groupValues[1].trim() }
        RESULT.find(line)?.let {
            failed = true
            if (message == null) message = it.groupValues[1].trim()
            code = it.groupValues[2].toIntOrNull() ?: code
        }
        return null
    }

    public fun result(): PkgcmdResult {
        val diagnostic = raw.toString().trimEnd() + if (truncated) "\n[output truncated]" else ""
        return when {
            failed -> PkgcmdResult(false, code, message, diagnostic)
            endOk -> PkgcmdResult(true, rawOutput = diagnostic)
            else -> PkgcmdResult(false, code, message ?: "pkgcmd gave no result", diagnostic)
        }
    }

    private companion object {
        const val MAX_RAW_OUTPUT_CHARS = 16 * 1024
        val PERCENT = Regex("key\\[install_percent] val\\[(\\d+)]")
        val END = Regex("key\\[end] val\\[(ok|fail)]")
        val ERROR = Regex("key\\[error] val\\[(-?\\d+)]")
        val ERROR_DETAIL = Regex("error message:\\s*:?(.*)$", RegexOption.IGNORE_CASE)
        val RESULT = Regex("processing result : (.*?) \\[(-?\\d+)] failed")
    }
}
