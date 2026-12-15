package dev.tizenarchive.companion.sdb

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class WatchInstallerTest {
    @TempDir
    lateinit var dir: File

    private class FakeService : SdbService {
        override val banner = "device::SM-R800::0"
        val steps = mutableListOf<String>()
        val answers = mutableMapOf<String, String>()
        val unusableDirs = mutableSetOf<String>()
        var failOn: String? = null
        var pushed: ByteArray? = null

        override fun shell(command: String, onLine: (String) -> Unit): String {
            steps += command
            if (failOn != null && command.startsWith(failOn!!)) throw SdbException(SdbError.DISCONNECTED, "gone")
            // Preparation markers must take precedence over broad pkgcmd output matchers such as " 2>&1".
            val out = when {
                "__TAM_WATCH_INSTALL_DIR_READY__" in command && unusableDirs.none { command.contains(it) } -> "__TAM_WATCH_INSTALL_DIR_READY__"
                "__TAM_WATCH_PACKAGE_READY__" in command -> "__TAM_WATCH_PACKAGE_READY__"
                else -> answers.entries.firstOrNull { command.contains(it.key) }?.value ?: ""
            }
            out.lines().forEach(onLine)
            return out
        }

        override fun push(remotePath: String, data: InputStream, mode: Int, progress: (Long) -> Unit) {
            steps += "push $remotePath"
            val bytes = data.readBytes()
            pushed = bytes
            progress(bytes.size.toLong() / 2)
            progress(bytes.size.toLong())
        }

        override fun list(remoteDir: String): List<RemoteEntry> = emptyList()

        val files = mutableMapOf<String, ByteArray>()

        override fun pull(remotePath: String, out: java.io.OutputStream, maxBytes: Long): Boolean {
            steps += "pull $remotePath"
            val bytes = files[remotePath] ?: return false
            if (bytes.size > maxBytes) throw SdbException(SdbError.PROTOCOL, "too large")
            out.write(bytes)
            return true
        }

        override fun close() = Unit
    }

    private fun packageFile(content: ByteArray = ByteArray(5_000) { it.toByte() }) = File(dir, "x.wgt").also { it.writeBytes(content) }

    private val ok = "key[install_percent] val[40]\nkey[install_percent] val[90]\nkey[end] val[ok]\nspend time for pkgcmd is [4000]ms"

    @Test
    fun `an unsafe remote directory is refused before any command is sent`() {
        val service = FakeService()
        for (path in listOf("/tmp/../etc", "/tmp/./nested", "/tmp//nested", "/tmp/a;rm")) {
            assertThrows(IllegalArgumentException::class.java) { WatchInstaller(service, path) }
        }
        assertTrue(service.steps.isEmpty())
    }

    @Test
    fun `an install makes the directory, uploads, installs and cleans up`() {
        val service = FakeService().also { it.answers["pkgcmd -i"] = ok }
        val file = packageFile()
        val sha = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        val events = mutableListOf<InstallProgress>()
        val result = WatchInstaller(service).install(file, PackageType.WGT) { events += it }

        assertTrue(result.success)
        val remote = "/opt/usr/apps/tmp/${sha.take(16)}.wgt"
        assertEquals(
            listOf(
                "if [ ! -d /opt/usr/apps/tmp ]; then mkdir -p /opt/usr/apps/tmp 2>&1 && chmod 755 /opt/usr/apps/tmp 2>&1; fi; " +
                    "[ -d /opt/usr/apps/tmp ] && [ -w /opt/usr/apps/tmp ] && rm -f $remote 2>&1 && echo __TAM_WATCH_INSTALL_DIR_READY__",
                "push $remote",
                "chmod 644 $remote 2>&1 && echo __TAM_WATCH_PACKAGE_READY__",
                "ls -ld /opt/usr/apps/tmp; ls -l $remote",
                "pkgcmd -i -t wgt -p $remote -w 2>&1",
                "rm -f $remote",
            ),
            service.steps,
        )
        assertEquals(file.readBytes().toList(), service.pushed!!.toList())
        val uploads = events.filterIsInstance<InstallProgress.Uploading>()
        assertEquals(listOf(2_500L, 5_000L), uploads.map { it.sent })
        assertTrue(uploads.all { it.total == 5_000L })
        assertEquals(listOf<Int?>(null, 40, 90), events.filterIsInstance<InstallProgress.Installing>().map { it.percent })
    }

    @Test
    fun `a tpk goes through the same steps with its own type`() {
        val service = FakeService().also { it.answers["pkgcmd -i"] = ok }
        WatchInstaller(service).install(File(dir, "y.tpk").also { it.writeBytes(ByteArray(10)) }, PackageType.TPK)
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t tpk -p ") && it.endsWith(".tpk -w 2>&1") })
    }

    @Test
    fun `an unusable default directory falls back to the SDK staging directory`() {
        val service = FakeService().also {
            it.answers["pkgcmd -i"] = ok
            it.unusableDirs += WatchInstaller.DEFAULT_DIR
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        assertTrue(result.success)
        val legacy = WatchInstaller.LEGACY_DIR
        assertTrue(service.steps.any { it.startsWith("push $legacy/") })
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t wgt -p $legacy/") })
        assertTrue(service.steps.last().startsWith("rm -f $legacy/"))
    }

    @Test
    fun `no usable directory is reported before anything is uploaded`() {
        val service = FakeService().also { it.unusableDirs += listOf(WatchInstaller.DEFAULT_DIR, WatchInstaller.LEGACY_DIR) }
        assertThrows(InstallPreparationException::class.java) { WatchInstaller(service).install(packageFile(), PackageType.WGT) }
        assertTrue(service.steps.none { it.startsWith("push ") || it.startsWith("pkgcmd") })
    }

    @Test
    fun `a custom directory has no fallback`() {
        val service = FakeService().also { it.unusableDirs += "/tmp/custom" }
        assertThrows(InstallPreparationException::class.java) { WatchInstaller(service, "/tmp/custom").install(packageFile(), PackageType.WGT) }
        assertTrue(service.steps.none { it.contains(WatchInstaller.LEGACY_DIR) })
    }

    @Test
    fun `image error followed by a different refusal keeps both reasons`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "key[error] val[-24]\\nkey[end] val[fail]\\nprocessing result : Image error [-24] failed"
            it.answers[" 2>&1"] = "key[error] val[-12]\\nkey[end] val[fail]\\nprocessing result : Check certificate error [-12] failed"
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        assertFalse(result.success)
        assertEquals(-12, result.code)
        assertTrue(requireNotNull(result.message).contains("Image error"))
        assertTrue(requireNotNull(result.message).contains("Check certificate error"))
    }
    @Test
    fun `a missing mount status code is not retried`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "pkgcmd usage: install <options>\nkey[end] val[fail]"
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        assertFalse(result.success)
        assertEquals(null, result.code)
        assertEquals(null, result.mountCode)
        assertEquals(null, result.standardCode)
        assertEquals(1, service.steps.count { it.startsWith("pkgcmd -i ") })
        assertTrue(service.steps.last().startsWith("rm -f "))
    }

    @Test
    fun `image error retries normal installation and succeeds`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "key[error] val[-24]\nkey[end] val[fail]\nprocessing result : Image error [-24] failed"
            it.answers[" 2>&1"] = ok
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        assertTrue(result.success)
        assertEquals(-24, result.mountCode)
        assertEquals(null, result.standardCode)
        assertEquals(null, result.code)
        assertEquals(2, service.steps.count { it.startsWith("pkgcmd -i ") })
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t wgt -p ") && it.endsWith(" -w 2>&1") })
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t wgt -p ") && !it.contains(" -w ") && it.endsWith(" 2>&1") })
        assertTrue(service.steps.last().startsWith("rm -f "))
    }

    @Test
    fun `side loading error retries standard installation and succeeds`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "key[error] val[-27] error message: :Side loading error\nkey[end] val[fail]\nprocessing result : Undefined Error [-27] failed"
            it.answers[" 2>&1"] = ok
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)

        assertTrue(result.success)
        assertEquals(2, service.steps.count { it.startsWith("pkgcmd -i ") })
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t wgt -p ") && it.endsWith(" -w 2>&1") })
        assertTrue(service.steps.any { it.startsWith("pkgcmd -i -t wgt -p ") && !it.contains(" -w ") && it.endsWith(" 2>&1") })
        assertTrue(service.steps.last().startsWith("rm -f "))
    }

    @Test
    fun `side loading and standard install failures retain both reasons`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "path is /opt/usr/apps/tmp/package.wgt\nkey[error] val[-27] error message: :Side loading error\nkey[end] val[fail]\nprocessing result : Undefined Error [-27] failed"
            it.answers[" 2>&1"] = "path is /opt/usr/apps/tmp/package.wgt\nkey[error] val[-12] error message: :Non trusted certificate is used\nkey[end] val[fail]\nprocessing result : Check certificate error [-12] failed"
            it.answers["ls -ld"] = "drwxr-xr-x owner users 4096 .\n-rw-r--r-- owner users 5000 package.wgt"
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)

        assertFalse(result.success)
        assertEquals(-12, result.code)
        assertEquals(-27, result.mountCode)
        assertEquals(-12, result.standardCode)
        val message = requireNotNull(result.message)
        assertTrue(message.contains("Side loading error"))
        assertTrue(message.contains("Non trusted certificate is used"))
        assertTrue(message.contains("Mount pkgcmd output:"))
        assertTrue(message.contains("Standard pkgcmd output:"))
        assertTrue(message.contains("Staging context:"))
        assertTrue(message.contains("processing result : Undefined Error [-27] failed"))
        assertTrue(message.contains("processing result : Check certificate error [-12] failed"))
        assertTrue(message.contains("<watch-path>"))
        assertTrue(message.contains("Staging context:"))
        assertTrue(message.contains("drwxr-xr-x"))
        assertTrue(message.contains("-rw-r--r--"))
        assertFalse(message.contains("/opt/usr/apps/tmp/package.wgt"))
        val rawOutput = requireNotNull(result.rawOutput)
        assertTrue(rawOutput.contains("<watch-path>"))
        assertFalse(rawOutput.contains("/opt/usr/apps/tmp/package.wgt"))
    }

    @Test
    fun `diagnostic redaction preserves URLs and ordinary slash separated text`() {
        val service = FakeService().also {
            it.answers["-w 2>&1"] = "path is /opt/usr/apps/tmp/package.wgt\\nURI http://tizen.org/category/wearable_clock\\ntext a/b\\nkey[error] val[-24]\\nkey[end] val[fail]"
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        val message = requireNotNull(result.message)
        assertTrue(message.contains("http://tizen.org/category/wearable_clock"))
        assertTrue(message.contains("text a/b"))
        assertTrue(message.contains("path is <watch-path>"))
        assertFalse(message.contains("/opt/usr/apps/tmp/package.wgt"))
    }

    @Test
    fun `non retryable errors do not retry normal installation`() {
        val service = FakeService().also {
            it.answers["pkgcmd -i"] = "key[error] val[-12]\nkey[end] val[fail]\nprocessing result : Check certificate error [-12] failed"
        }
        val result = WatchInstaller(service).install(packageFile(), PackageType.WGT)
        assertFalse(result.success)
        assertEquals(-12, result.code)
        assertEquals(1, service.steps.count { it.startsWith("pkgcmd -i ") })
        assertTrue(service.steps.last().startsWith("rm -f "))
    }

    @Test
    fun `a lost connection during the install is raised, cleanup does not hide it`() {
        val service = FakeService().also { it.failOn = "pkgcmd -i" }
        val error = assertThrows(SdbException::class.java) { WatchInstaller(service).install(packageFile(), PackageType.WGT) }
        assertEquals(SdbError.DISCONNECTED, error.error)
        assertTrue(service.steps.last().startsWith("rm -f "), "cleanup was tried")
    }

    @Test
    fun `the remote name and the commands contain only safe characters`() {
        val service = FakeService().also { it.answers["pkgcmd -i"] = ok }
        WatchInstaller(service).install(File(dir, "evil name; rm -rf %2F\$(id).wgt").also { it.writeBytes(ByteArray(10)) }, PackageType.WGT)
        for (step in service.steps) assertTrue(Regex("[A-Za-z0-9 /._:>&=;!\\[\\]-]+").matches(step), step)
    }

    @Test
    fun `an empty package is refused before anything is sent`() {
        val service = FakeService()
        assertThrows(java.io.IOException::class.java) { WatchInstaller(service).install(packageFile(ByteArray(0)), PackageType.WGT) }
        assertTrue(service.steps.isEmpty())
    }

    @Test
    fun `list reads the lines of pkgcmd -l`() {
        val service = FakeService().also {
            it.answers["pkgcmd -l"] = listOf(
                "system apps\tpkg_type [wgt]\tpkgid [55V5m8QGTw]\tname [White Light]\tversion [1.0.4]\tstorage [internal]",
                "system apps\tpkg_type [tpk]\tpkgid [com.samsung.w-music-player]\tname [Музыка]\tversion [2.4.56]\tstorage [internal]",
                "system apps\tpkg_type [tpk]\tpkgid [com.x]\tname [A [beta] app]\tversion [1.0]\tstorage [internal]",
                "spend time for pkgcmd is [10]ms",
                "",
            ).joinToString("\n")
        }
        val packages = WatchInstaller(service).list()
        assertEquals(listOf("55V5m8QGTw", "com.samsung.w-music-player", "com.x"), packages.map { it.id })
        assertEquals(listOf("White Light", "Музыка", "A [beta] app"), packages.map { it.name })
        assertEquals(listOf("1.0.4", "2.4.56", "1.0"), packages.map { it.version })
        assertEquals(listOf("wgt", "tpk", "tpk"), packages.map { it.type })
    }

    @Test
    fun `the installed version is read from the list`() {
        val service = FakeService().also {
            it.answers["pkgcmd -l"] = "system apps\tpkg_type [wgt]\tpkgid [55V5m8QGTw]\tname [White Light]\tversion [1.0.4]\tstorage [internal]\n" +
                "system apps\tpkg_type [tpk]\tpkgid [com.x]\tname [X]\tversion [2.0]\tstorage [internal]"
        }
        val installer = WatchInstaller(service)
        assertEquals("1.0.4", installer.installedVersion("55V5m8QGTw"))
        assertEquals("2.0", installer.installedVersion("com.x"))
        assertEquals(null, installer.installedVersion("com.missing"))
        assertEquals(null, installer.installedVersion("55V5m8QG"))
    }

    @Test
    fun `remove runs one fixed command for a valid id`() {
        val service = FakeService().also { it.answers["pkgcmd -u"] = "key[end] val[ok]" }
        assertTrue(WatchInstaller(service).remove("com.example.App-1").success)
        assertEquals(listOf("pkgcmd -u -n com.example.App-1 2>&1"), service.steps)
    }

    @Test
    fun `remove refuses ids that could be options or commands`() {
        val service = FakeService()
        val installer = WatchInstaller(service)
        for (id in listOf("", "-a", "a b", "a;rm", "a\$(id)", "a`id`", "a\nb", "a|b", "a&b", "a/b", "'a'", "a".repeat(129))) {
            assertThrows(IllegalArgumentException::class.java, { installer.remove(id) }, "'$id'")
        }
        assertTrue(service.steps.isEmpty())
        assertTrue(WatchInstaller.isPackageId("a".repeat(128)))
    }

    private val listing = """
        pkg_type [tpk] pkgid [com.samsung.clock] name [Clock] version [1.0.0]
        pkg_type [wgt] pkgid [com.samsung.weather] name [Weather] version [2.1.0]
        pkg_type [tpk] pkgid [org.example.face] name [Face] version [1.2]
        pkg_type [wgt] pkgid [Dice00abcd] name [Dice] version [1.0.2]
        pkg_type [tpk] pkgid [org.example.quiet] name [Quiet] version [1.0]
        pkg_type [wgt] pkgid [WebFace0001] name [Web face] version [1.0]
        pkg_type [tpk] pkgid [org.example.elsewhere] name [Elsewhere] version [1.0]
    """.trimIndent()

    // As SM-R800 printed it: first the applications, then the packages under /opt/usr/globalapps
    private val details = listOf(
        "Appid: com.samsung.clock.main",
        "Package: com.samsung.clock",
        "Apptype: capp",
        "component: watchapp",
        "Appid: com.samsung.weather",
        "Package: com.samsung.weather",
        "Apptype: webapp",
        "component: uiapp",
        "Appid: org.example.face.web",
        "Package: org.example.face",
        "Apptype: webapp",
        "component: uiapp",
        "Appid: Dice00abcd.Dice",
        "Package: Dice00abcd",
        "Apptype: webapp",
        "component: uiapp",
        "Appid: org.example.quiet",
        "Package: org.example.quiet",
        "Apptype: capp",
        "component: svcapp",
        "Appid: WebFace0001.Face",
        "Package: WebFace0001",
        "Apptype: webapp",
        "component: watchapp",
        "Appid: bad;id",
        "Package: org.example.evil",
        "component: watchapp",
        WatchInstaller.FIRMWARE_MARK,
        "com.samsung.clock",
        "com.samsung.weather",
        WatchInstaller.GLOBAL_APPS_MARK,
        "pkg com.samsung.weather",
        "Icon: /opt/usr/globalapps/com.samsung.weather/shared/res/weather.png",
        "Preload: 1",
        "update: 1",
        "pkg org.example.face",
        "Icon: /opt/usr/globalapps/org.example.face/shared/res/face.png\r",
        // Lines of a description that look like the flags come before the real ones
        "Update: 1",
        "Icon: /opt/usr/globalapps/org.example.face/other.png",
        "Preload: 0",
        "update: 0",
        "pkg Dice00abcd",
        "icon : /opt/usr/globalapps/other.package/shared/res/x.png",
        "preload : 0",
        "pkg org.example.quiet",
        "pkg WebFace0001",
        "Preload: 0",
        "pkg ../evil",
        "Preload: 0",
    ).joinToString("\n")

    private val categories = listOf(
        "app com.samsung.weather",
        "Category: com.samsung.wmanager.WATCH_APP",
        "app org.example.face.web",
        "Category: http://tizen.org/category/wearable_clock",
        "app Dice00abcd.Dice",
    ).joinToString("\n")

    @Test
    fun `the inventory tells firmware, updated firmware and added packages apart`() {
        val service = FakeService().also {
            it.answers["pkgcmd -l"] = listing
            it.answers["pkginfo --listapp"] = details
            it.answers["for a in "] = categories
        }
        val packages = WatchInstaller(service).inventory().associateBy { it.id }

        assertEquals(PackageOrigin.BUILT_IN, packages.getValue("com.samsung.clock").origin)
        assertEquals(WatchPackageKind.WATCH_FACE, packages.getValue("com.samsung.clock").kind)
        assertEquals(PackageOrigin.BUILT_IN_UPDATED, packages.getValue("com.samsung.weather").origin)
        assertEquals(WatchPackageKind.APP, packages.getValue("com.samsung.weather").kind)
        assertEquals(PackageOrigin.ADDED, packages.getValue("org.example.face").origin)
        assertEquals(WatchPackageKind.WATCH_FACE, packages.getValue("org.example.face").kind)
        assertEquals("/opt/usr/globalapps/org.example.face/shared/res/face.png", packages.getValue("org.example.face").iconPath)
        assertEquals(WatchPackageKind.APP, packages.getValue("Dice00abcd").kind)
        // An icon outside the package's own directory is not taken
        assertEquals(null, packages.getValue("Dice00abcd").iconPath)
        // Under /opt/usr/globalapps but pkginfo said nothing: unknown, not firmware
        assertEquals(null, packages.getValue("org.example.quiet").origin)
        assertEquals(WatchPackageKind.APP, packages.getValue("org.example.quiet").kind)
        assertEquals(WatchPackageKind.WATCH_FACE, packages.getValue("WebFace0001").kind)
        // In neither directory: nothing is known about it, so it is not called firmware
        assertEquals(null, packages.getValue("org.example.elsewhere").origin)
        // Only the web applications of packages under /opt/usr/globalapps are asked for their categories
        val categoryCommand = service.steps.single { it.startsWith("for a in ") }
        assertTrue(categoryCommand.startsWith("for a in com.samsung.weather org.example.face.web Dice00abcd.Dice; do "), categoryCommand)
        assertEquals(3, service.steps.size)
    }

    @Test
    fun `without an answer about the directories no package is called firmware`() {
        val service = FakeService().also { it.answers["pkgcmd -l"] = listing }
        assertTrue(WatchInstaller(service).inventory().all { it.origin == null })
    }

    @Test
    fun `icons are pulled by path, missing or too large ones are null`() {
        val path = "/opt/usr/globalapps/org.example.face/shared/res/face.png"
        val service = FakeService().also {
            it.files[path] = byteArrayOf(1, 2, 3)
            it.files["/opt/usr/globalapps/big/icon.png"] = ByteArray(20)
        }
        val installer = WatchInstaller(service)

        assertEquals(listOf<Byte>(1, 2, 3), installer.icon(path)!!.toList())
        assertEquals(null, installer.icon("/opt/usr/globalapps/none/icon.png"))
        assertEquals(null, installer.icon("/opt/usr/globalapps/big/icon.png", maxBytes = 10))
        assertThrows(IllegalArgumentException::class.java) { installer.icon("/opt/usr/globalapps/../../etc/passwd") }
        assertThrows(IllegalArgumentException::class.java) { installer.icon("relative/icon.png") }
    }
}
