package dev.tizenarchive.companion.sdb

import java.io.File
import java.io.IOException
import java.security.MessageDigest

public enum class PackageType(internal val pkgcmdName: String, internal val extension: String) { WGT("wgt", "wgt"), TPK("tpk", "tpk") }

public sealed interface InstallProgress {
    public class Uploading(public val sent: Long, public val total: Long) : InstallProgress

    /** [percent] is null until `pkgcmd` reports the first value. */
    public class Installing(public val percent: Int?) : InstallProgress
}

/** Where a package on the watch came from, by its package manager's own flags. */
public enum class PackageOrigin {
    /** Part of the firmware; a reset keeps it. */
    BUILT_IN,

    /** Part of the firmware, updated since; a reset brings back the firmware's version. */
    BUILT_IN_UPDATED,

    /** Installed by the user (store, companion app, sdb); a reset removes it. */
    ADDED,
}

public enum class WatchPackageKind { WATCH_FACE, APP }

/** A package as `pkgcmd -l` lists it. [origin], [kind] and [iconPath] come from [WatchInstaller.inventory] and are null when the watch did not tell. */
public class WatchPackage(
    public val id: String,
    public val name: String,
    public val version: String,
    public val type: String,
    public val origin: PackageOrigin? = null,
    public val kind: WatchPackageKind? = null,
    public val iconPath: String? = null,
)

/**
 * Installs and removes packages on a watch through `pkgcmd`. It first tries `-w`, the mode used for store-signed
 * packages; watches that cannot mount the package in that mode get the normal install as a fallback.
 * Shell commands are built only from constants and values checked here, never from text inside a package.
 */
public class InstallPreparationException(message: String) : IOException(message)

public class WatchInstaller(private val service: SdbService, private val remoteDir: String = DEFAULT_DIR) {
    init {
        require(isSafeRemotePath(remoteDir)) { "Unsupported remote directory" }
    }

    /** Sends [file], installs it and removes the copy from the watch whatever the outcome. */
    public fun install(file: File, type: PackageType, progress: (InstallProgress) -> Unit = {}): PkgcmdResult {
        val name = "${digestPrefix(file)}.${type.extension}"
        var staged: String? = null
        try {
            val remote = "${prepareDirectory(name)}/$name"
            staged = remote

            val total = file.length()
            file.inputStream().use { input -> service.push(remote, input) { progress(InstallProgress.Uploading(it, total)) } }
            val ready = service.shell("chmod 644 $remote 2>&1 && echo $PACKAGE_READY_MARKER")
            if (PACKAGE_READY_MARKER !in ready) throw IOException("Could not prepare the uploaded package")
            // Read-only context is captured before pkgcmd and before the staged file is removed.
            val stagingContext = readStagingContext(remote.substringBeforeLast('/'), remote)

            val mounted = runInstall("pkgcmd -i -t ${type.pkgcmdName} -p $remote -w 2>&1", progress)
            val retryable = mounted.code?.let(RETRYABLE_INSTALL_ERRORS::contains) == true
            if (mounted.success) return mounted
            if (!retryable) return withDiagnostics(mounted, "Mount install", stagingContext)

            // Try the regular package-manager path once after a mount-install refusal; signature checks remain enforced.
            val standard = runInstall("pkgcmd -i -t ${type.pkgcmdName} -p $remote 2>&1", progress)
            if (standard.success) {
                return PkgcmdResult(
                    true,
                    standard.code,
                    standard.message,
                    standard.rawOutput,
                    mountedCode = mounted.code,
                    standardCode = standard.code,
                )
            }

            val mountOutput = diagnosticOutput(mounted.rawOutput)
            val standardOutput = diagnosticOutput(standard.rawOutput)
            val details = buildString {
                append("Install failed (primary error ${standard.code ?: mounted.code ?: "unknown"}).")
                append("\nMount install failed: ${mounted.message ?: "error ${mounted.code}"}")
                if (mountOutput.isNotBlank()) append("\nMount pkgcmd output:\n").append(mountOutput)
                append("\nStandard install failed: ${standard.message ?: "error ${standard.code}"}")
                if (standardOutput.isNotBlank()) append("\nStandard pkgcmd output:\n").append(standardOutput)
                val context = diagnosticOutput(stagingContext)
                if (context.isNotBlank()) append("\nStaging context:\n").append(context)
            }
            return PkgcmdResult(
                false,
                standard.code ?: mounted.code,
                details,
                listOfNotNull(mounted.rawOutput, standard.rawOutput).joinToString("\n--- standard install ---\n").take(MAX_DIAGNOSTIC_CHARS),
                mountedCode = mounted.code,
                standardCode = standard.code,
            )
        } finally {
            staged?.let {
                try {
                    service.shell("rm -f $it")
                } catch (_: SdbException) {
                }
            }
        }
    }

    /**
     * Selects a writable staging directory. Existing directory permissions are left untouched.
     * The SDK staging directory is the compatibility fallback for Tizen 3/4 wearables.
     */
    private fun prepareDirectory(name: String): String {
        val candidates = if (remoteDir == DEFAULT_DIR) listOf(DEFAULT_DIR, LEGACY_DIR) else listOf(remoteDir)
        for (dir in candidates) {
            val prepared = service.shell(
                "if [ ! -d $dir ]; then mkdir -p $dir 2>&1 && chmod 755 $dir 2>&1; fi; " +
                    "[ -d $dir ] && [ -w $dir ] && rm -f $dir/$name 2>&1 && echo $DIRECTORY_READY_MARKER"
            )
            if (DIRECTORY_READY_MARKER in prepared) return dir
        }
        throw InstallPreparationException("Could not prepare a writable install directory on the watch")
    }
    private fun runInstall(command: String, progress: (InstallProgress) -> Unit): PkgcmdResult {
        progress(InstallProgress.Installing(null))
        val output = PkgcmdOutput()
        service.shell(command) { line ->
            output.feed(line)?.let { progress(InstallProgress.Installing(it)) }
        }
        val result = output.result()
        // Keep the structured raw-output field safe as well as the user-visible diagnostic message.
        return PkgcmdResult(result.success, result.code, result.message, diagnosticOutput(result.rawOutput))
    }

    /** Adds bounded package-manager output to the user-visible refusal without leaking remote absolute paths. */
    private fun withDiagnostics(result: PkgcmdResult, label: String, stagingContext: String): PkgcmdResult {
        val raw = diagnosticOutput(result.rawOutput)
        val context = diagnosticOutput(stagingContext)
        val message = buildString {
            result.message?.let(::append)
            if (raw.isNotBlank()) append(if (isNotEmpty()) "\n" else "").append("$label pkgcmd output:\n").append(raw)
            if (context.isNotBlank()) append(if (isNotEmpty()) "\n" else "").append("Staging context:\n").append(context)
        }.ifBlank { result.message }
        return PkgcmdResult(result.success, result.code, message, result.rawOutput, mountCode = result.code)
    }

    private fun readStagingContext(directory: String, packagePath: String): String = try {
        service.shell("ls -ld $directory; ls -l $packagePath").take(MAX_STAGING_CONTEXT_CHARS)
    } catch (_: SdbException) {
        "Staging context unavailable"
    }
    private fun diagnosticOutput(raw: String?): String {
        val remoteDirs = listOf(remoteDir, DEFAULT_DIR, LEGACY_DIR).distinct()
        val sanitized = remoteDirs.fold(raw.orEmpty()) { output, directory ->
            output.replace(Regex("${Regex.escape(directory)}/[A-Za-z0-9._-]+"), "<watch-path>")
        }
        return sanitized.take(MAX_DIAGNOSTIC_CHARS)
    }

    /** Every package the watch lists, system ones included: the output does not tell them apart. */
    public fun list(): List<WatchPackage> =
        service.shell("pkgcmd -l 2>&1").lineSequence().mapNotNull { LIST_LINE.find(it) }
            .map { WatchPackage(it.groupValues[2], it.groupValues[3], it.groupValues[4], it.groupValues[1]) }.toList()

    /**
     * [list] with where each package came from, what it is and where its icon lies. Packages under /opt/usr/globalapps are told apart
     * by the package manager's preload and update flags, those only under /usr/apps are read-only firmware, and any other is unknown.
     * Watch faces are watch applications or web
     * applications with the wearable clock category; the manifests themselves are closed to the debugging shell.
     */
    public fun inventory(): List<WatchPackage> {
        val details = details()
        return list().map { item ->
            val known = details.packages[item.id]
            val origin = when {
                known?.inGlobalApps == true -> known.origin
                item.id in details.firmware -> PackageOrigin.BUILT_IN
                else -> null
            }
            WatchPackage(item.id, item.name, item.version, item.type, origin, known?.kind, known?.iconPath)
        }
    }

    /** The icon at [path] (one [inventory] reported), or null when the watch has no such file or it is larger than [maxBytes]. */
    public fun icon(path: String, maxBytes: Long = MAX_ICON_BYTES): ByteArray? {
        require(isIconPath(path)) { "Not an icon path" }
        val out = java.io.ByteArrayOutputStream()
        return try {
            if (service.pull(path, out, maxBytes)) out.toByteArray() else null
        } catch (e: SdbException) {
            if (e.error != SdbError.PROTOCOL) throw e
            null
        }
    }

    internal class PackageDetails(val inGlobalApps: Boolean, val origin: PackageOrigin?, val kind: WatchPackageKind?, val iconPath: String?)

    internal class Details(val firmware: Set<String>, val packages: Map<String, PackageDetails>)

    private class App(val packageId: String, var type: String? = null, var component: String? = null)

    internal fun details(): Details {
        val apps = linkedMapOf<String, App>()
        val flags = linkedMapOf<String, MutableMap<String, String>>()
        var app: String? = null
        var pkg: String? = null
        val firmware = mutableSetOf<String>()
        var section = ""
        for (line in service.shell(DETAILS_COMMAND).lineSequence().map { it.trimEnd('\r') }) {
            if (line == FIRMWARE_MARK || line == GLOBAL_APPS_MARK) {
                section = line
                continue
            }
            if (section == FIRMWARE_MARK) {
                if (isPackageId(line)) firmware += line
                continue
            }
            if (section != GLOBAL_APPS_MARK) {
                val field = FIELD_LINE.matchEntire(line) ?: continue
                val value = field.groupValues[2].trim()
                when (field.groupValues[1].lowercase()) {
                    "appid" -> app = value.takeIf(::isAppId)
                    "package" -> app?.let { id -> if (isPackageId(value)) apps[id] = App(value) else app = null }
                    "apptype" -> app?.let { apps[it]?.type = value }
                    "component" -> app?.let { apps[it]?.component = value }
                }
                continue
            }
            PACKAGE_LINE.matchEntire(line)?.let { start ->
                pkg = start.groupValues[1].takeIf(::isPackageId)?.also { flags[it] = mutableMapOf() }
                return@let
            } ?: pkg?.let { current ->
                val field = FIELD_LINE.matchEntire(line) ?: return@let
                val key = field.groupValues[1].lowercase()
                // A description of several lines comes between the icon and the flags: the first icon and the last flags are the package's
                if (key != "icon" || key !in flags.getValue(current)) flags.getValue(current)[key] = field.groupValues[2].trim()
            }
        }

        // SM-R800 registers web faces as watch applications too; the category is asked only of the other web applications, for firmware that does not
        val webApps = apps.filter { (_, a) -> a.packageId in flags && a.type == "webapp" && a.component != "watchapp" }.keys
        val clockApps = webApps.chunked(CATEGORY_CHUNK).flatMap(::clockApps).toSet()
        val faces = apps.filter { (id, a) -> a.component == "watchapp" || id in clockApps }.values.map { it.packageId }.toSet()
        val packages = (apps.values.map { it.packageId } + flags.keys).distinct().associateWith { id ->
            val own = flags[id]
            val preload = own?.get("preload")
            PackageDetails(
                inGlobalApps = own != null,
                origin = when {
                    preload == "0" -> PackageOrigin.ADDED
                    preload == "1" && own["update"] == "1" -> PackageOrigin.BUILT_IN_UPDATED
                    preload == "1" -> PackageOrigin.BUILT_IN
                    else -> null
                },
                kind = when {
                    id in faces -> WatchPackageKind.WATCH_FACE
                    apps.values.any { it.packageId == id } -> WatchPackageKind.APP
                    else -> null
                },
                iconPath = own?.get("icon")?.takeIf { isIconPath(it) && it.startsWith("$GLOBAL_APPS/$id/") },
            )
        }
        return Details(firmware, packages)
    }

    /** The web applications among [appIds] that carry the wearable clock category, which makes them watch faces. */
    private fun clockApps(appIds: List<String>): List<String> {
        val command = appIds.joinToString(" ", prefix = "for a in ", postfix = "; do echo \"app \$a\"; pkginfo --category \"\$a\" 2>/dev/null | grep -i '^ *category'; done")
        var app: String? = null
        val found = mutableListOf<String>()
        for (line in service.shell(command).lineSequence().map { it.trimEnd('\r') }) {
            APP_LINE.matchEntire(line)?.let { app = it.groupValues[1] } ?: run {
                val current = app ?: return@run
                if (line.contains(CLOCK_CATEGORY) && current in appIds && current !in found) found += current
            }
        }
        return found
    }

    /** The version of the package on the watch, or null when it is not installed. */
    public fun installedVersion(packageId: String): String? = list().firstOrNull { it.id == packageId }?.version

    /** Removes the package; the application data on the watch is lost. */
    public fun remove(packageId: String): PkgcmdResult {
        require(isPackageId(packageId)) { "Invalid package id" }
        val output = PkgcmdOutput()
        service.shell("pkgcmd -u -n $packageId 2>&1") { output.feed(it) }
        return output.result()
    }

    private fun digestPrefix(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        if (file.length() == 0L) throw IOException("The package is empty")
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    public companion object {
        public const val DEFAULT_DIR: String = "/opt/usr/apps/tmp"

        /** Tizen SDK staging directory used by earlier Tizen 3/4 wearable tooling. */
        internal const val LEGACY_DIR: String = "/home/owner/share/tmp/sdk_tools"
        /** pkgcmd's "Image error": -w could not mount the package; normal installation may still work. */
        private const val IMAGE_ERROR = -24
        /** pkgcmd's side-loading refusal; try the regular package-manager path once. */
        private const val SIDE_LOADING_ERROR = -27
        private val RETRYABLE_INSTALL_ERRORS = setOf(IMAGE_ERROR, SIDE_LOADING_ERROR)
        private const val DIRECTORY_READY_MARKER = "__TAM_WATCH_INSTALL_DIR_READY__"
        private const val PACKAGE_READY_MARKER = "__TAM_WATCH_PACKAGE_READY__"
        private const val MAX_DIAGNOSTIC_CHARS = 16 * 1024
        private const val MAX_STAGING_CONTEXT_CHARS = 2 * 1024
        private val HEX16 = "[0-9a-f]".repeat(16)
        private val PACKAGE_ID = Regex("[A-Za-z0-9._][A-Za-z0-9._-]{0,127}")
        private val LIST_LINE = Regex("pkg_type \\[(\\w+)]\\s+pkgid \\[([^\\]]+)]\\s+name \\[(.*)]\\s+version \\[([^\\]]*)]")

        public const val MAX_ICON_BYTES: Long = 512L * 1024
        private const val GLOBAL_APPS = "/opt/usr/globalapps"
        internal const val FIRMWARE_MARK = "--- firmware"
        internal const val GLOBAL_APPS_MARK = "--- globalapps"

        /**
         * Every application's id, package, type and component (`watchapp` for a watch face); after [FIRMWARE_MARK] the directories of
         * /usr/apps; after [GLOBAL_APPS_MARK] `pkg <id>` and the `pkginfo` lines naming preload, update and icon for every package under /opt/usr/globalapps.
         */
        internal const val DETAILS_COMMAND: String =
            "pkginfo --listapp 2>/dev/null | grep -E '^(Appid|Package|Apptype|component):'; echo '$FIRMWARE_MARK'; ls -1 /usr/apps 2>/dev/null; echo '$GLOBAL_APPS_MARK'; " +
                "cd $GLOBAL_APPS 2>/dev/null && for p in *; do echo \"pkg \$p\"; " +
                "pkginfo --pkg \"\$p\" 2>/dev/null | grep -iE '^ *(preload|update|icon) *:'; done"
        private const val CLOCK_CATEGORY = "http://tizen.org/category/wearable_clock"

        /** Application ids per category command, which keeps the command short. */
        private const val CATEGORY_CHUNK = 30
        private val PACKAGE_LINE = Regex("pkg (\\S+)")
        private val APP_LINE = Regex("app (\\S+)")
        private val FIELD_LINE = Regex("\\s*([A-Za-z_-]+)\\s*:(.*)")
        private val ICON_PATH = Regex("/[A-Za-z0-9._/-]{1,200}")
        private val APP_ID = Regex("[A-Za-z0-9._][A-Za-z0-9._-]{0,127}")

        private fun isAppId(text: String): Boolean = APP_ID.matches(text)

        public fun isPackageId(text: String): Boolean = PACKAGE_ID.matches(text)

        /** A path the sync service can fetch: plain characters only and no `..` part. */
        public fun isIconPath(path: String): Boolean = ICON_PATH.matches(path) && path.split('/').none { it == ".." }
    }
}
