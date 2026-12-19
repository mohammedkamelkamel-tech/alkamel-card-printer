package com.alkamel.cardprinter

import com.alkamel.cardprinter.data.mikrotik.MaintenanceInstallResult
import com.alkamel.cardprinter.data.mikrotik.MaintenanceRunResult
import com.alkamel.cardprinter.data.mikrotik.MikrotikCredentials
import com.alkamel.cardprinter.data.mikrotik.MikrotikMaintenanceManager
import com.alkamel.cardprinter.data.mikrotik.MikrotikSyncManager
import com.alkamel.cardprinter.data.session.ActiveSession
import com.alkamel.cardprinter.data.session.LocalSessionHolder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-JVM RouterOS Binary API socket tests for [MikrotikMaintenanceManager]:
 * - Verifies exact Scheduler (`hotspot enable`) and Script (`Al-Kamel-maintenance`) payloads
 * - Verifies payload safety checks (no `/y`, no `/delay `, no firewall/address-list/import/reset)
 * - Verifies install-once behavior + post-install verification on the router
 * - Verifies idempotency returning «الأوامر موجودة في الروتر» without duplicates
 * - Verifies partial-missing installation and in-place repair of disabled scheduler / legacy `/y`
 * - Verifies immediate maintenance execution via `=number=`, fallback, reboot disconnect,
 *   pre-dispatch disconnect failure, and clear RouterOS trap error surfacing
 */
class MikrotikMaintenanceTest {

    @After
    fun tearDown() {
        MikrotikSyncManager.closeTelemetryConnection()
        LocalSessionHolder.clearSession()
    }

    @Test
    fun maintenanceConstants_matchRequiredSchedulerAndScriptDefinitionsExactly() {
        assertEquals("hotspot enable", MikrotikMaintenanceManager.SCHEDULER_NAME)
        assertEquals("startup", MikrotikMaintenanceManager.SCHEDULER_START_TIME)
        assertEquals(
            "/ip hotspot disable [find];\n" +
                ":delay 60s;\n" +
                "/ip hotspot enable [find];",
            MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
        )

        assertEquals("Al-Kamel-maintenance", MikrotikMaintenanceManager.SCRIPT_NAME)
        assertEquals(
            "/ip hotspot disable [find];\n" +
                "/tool user-manager user remove [find where !actual-profile and uptime-used>0s];\n" +
                "/tool user-manager session close-session [find];\n" +
                "/tool user-manager session remove [find];\n" +
                "/tool user-manager log remove [find];\n" +
                "/tool user-manager database rebuild;\n" +
                ":delay 20s;\n" +
                "/tool user-manager database rebuild-log;\n" +
                ":delay 20s;\n" +
                "/system reboot;",
            MikrotikMaintenanceManager.SCRIPT_SOURCE
        )
        assertFalse("Script must NOT contain invalid /y lines", MikrotikMaintenanceManager.SCRIPT_SOURCE.contains("/y"))
        assertFalse("Script must use :delay instead of /delay", MikrotikMaintenanceManager.SCRIPT_SOURCE.contains("/delay"))
        assertFalse("Script must NEVER reference firewall", MikrotikMaintenanceManager.SCRIPT_SOURCE.lowercase().contains("firewall"))
        assertFalse("Script must NEVER reference address-list", MikrotikMaintenanceManager.SCRIPT_SOURCE.lowercase().contains("address-list"))
        assertTrue("Script must end with /system reboot;", MikrotikMaintenanceManager.SCRIPT_SOURCE.trim().endsWith("/system reboot;"))
        assertEquals("alkamel-maintenance", MikrotikMaintenanceManager.MAINTENANCE_COMMENT)
        assertEquals("الأوامر موجودة في الروتر", MikrotikMaintenanceManager.MSG_COMMANDS_ALREADY_EXIST)
    }

    @Test
    fun validateMaintenancePayloadSafety_blocksInvalidAndFirewallPayloads() {
        assertNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety(MikrotikMaintenanceManager.SCHEDULER_ON_EVENT))
        assertNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety(MikrotikMaintenanceManager.SCRIPT_SOURCE))

        assertNotNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety("/system reboot;\n/y"))
        assertNotNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety("/delay 20s;"))
        assertNotNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety("/ip firewall address-list add list=test address=1.2.3.4"))
        assertNotNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety("/system reset-configuration"))
        assertNotNull(MikrotikMaintenanceManager.validateMaintenancePayloadSafety("/import file=evil.rsc"))
    }

    @Test
    fun installMaintenanceCommandsOnce_installsThenReturnsAlreadyExistsWithoutDuplicates() = runBlocking {
        val server = MaintenanceMockRouterServer()
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")

            // First call: neither exists -> adds both once and verifies
            val first = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected Installed result, got: $first", first is MaintenanceInstallResult.Installed)
            first as MaintenanceInstallResult.Installed
            assertTrue(first.addedScheduler)
            assertTrue(first.addedScript)
            assertTrue(first.presence.bothExist)

            assertEquals(1, srv.schedulers.size)
            assertEquals("hotspot enable", srv.schedulers[0]["name"])
            assertEquals("startup", srv.schedulers[0]["start-time"])
            assertEquals(MikrotikMaintenanceManager.SCHEDULER_ON_EVENT, srv.schedulers[0]["on-event"])
            assertEquals(MikrotikMaintenanceManager.MAINTENANCE_COMMENT, srv.schedulers[0]["comment"])

            assertEquals(1, srv.scripts.size)
            assertEquals("Al-Kamel-maintenance", srv.scripts[0]["name"])
            assertEquals(MikrotikMaintenanceManager.SCRIPT_SOURCE, srv.scripts[0]["source"])
            assertEquals(MikrotikMaintenanceManager.MAINTENANCE_COMMENT, srv.scripts[0]["comment"])

            val addCommandsAfterFirst = srv.seenCommands.count {
                it == "/system/scheduler/add" || it == "/system/script/add"
            }
            assertEquals(2, addCommandsAfterFirst)

            // Second call: both already exist -> must NOT re-add and must return exact message
            val second = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected AlreadyExists result, got: $second", second is MaintenanceInstallResult.AlreadyExists)
            second as MaintenanceInstallResult.AlreadyExists
            assertEquals("الأوامر موجودة في الروتر", second.message)
            assertTrue(second.presence.bothExist)

            // Zero additional /add commands sent and still 1 scheduler + 1 script
            val addCommandsAfterSecond = srv.seenCommands.count {
                it == "/system/scheduler/add" || it == "/system/script/add"
            }
            assertEquals(2, addCommandsAfterSecond)
            assertEquals(1, srv.schedulers.size)
            assertEquals(1, srv.scripts.size)
            assertTrue(
                "Maintenance install must NEVER send firewall commands",
                srv.seenCommands.none { it.contains("firewall", ignoreCase = true) }
            )
        }
    }

    @Test
    fun installMaintenanceCommandsOnce_addsOnlyMissingScriptWhenSchedulerAlreadyPresent() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialSchedulers = listOf(
                mapOf(
                    ".id" to "*10",
                    "name" to "hotspot enable",
                    "start-time" to "startup",
                    "on-event" to MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
                )
            )
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val res = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected Installed result, got: $res", res is MaintenanceInstallResult.Installed)
            res as MaintenanceInstallResult.Installed
            assertFalse("Must not re-add existing scheduler", res.addedScheduler)
            assertTrue("Must add missing script", res.addedScript)
            assertEquals(1, srv.schedulers.size)
            assertEquals(1, srv.scripts.size)
            assertEquals(0, srv.seenCommands.count { it == "/system/scheduler/add" })
            assertEquals(1, srv.seenCommands.count { it == "/system/script/add" })
        }
    }

    @Test
    fun installMaintenanceCommandsOnce_repairsDisabledSchedulerInPlaceWithoutDuplicates() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialSchedulers = listOf(
                mapOf(
                    ".id" to "*10",
                    "name" to "hotspot enable",
                    "start-time" to "startup",
                    "disabled" to "true",
                    "on-event" to MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
                )
            ),
            initialScripts = listOf(
                mapOf(
                    ".id" to "*20",
                    "name" to "Al-Kamel-maintenance",
                    "source" to MikrotikMaintenanceManager.SCRIPT_SOURCE
                )
            )
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val before = MikrotikMaintenanceManager.checkCommandsPresence(creds).getOrThrow()
            assertTrue(before.schedulerExists)
            assertTrue(before.schedulerDisabled)
            assertTrue(before.schedulerNeedsUpgrade)
            assertFalse(before.bothUpToDate)

            val repaired = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected Installed/repaired result, got: $repaired", repaired is MaintenanceInstallResult.Installed)
            assertEquals(0, srv.seenCommands.count { it == "/system/scheduler/add" })
            assertEquals(1, srv.seenCommands.count { it == "/system/scheduler/set" })
            assertEquals(1, srv.schedulers.size)
            assertEquals("no", srv.schedulers[0]["disabled"])
            assertEquals(MikrotikMaintenanceManager.MAINTENANCE_COMMENT, srv.schedulers[0]["comment"])

            // Subsequent call returns AlreadyExists with zero writes
            val second = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue(second is MaintenanceInstallResult.AlreadyExists)
            assertEquals("الأوامر موجودة في الروتر", (second as MaintenanceInstallResult.AlreadyExists).message)
        }
    }

    @Test
    fun runMaintenanceNow_usesRouterOsNumberParameterAndHandlesExpectedRebootSocketDrop() = runBlocking {
        val server = MaintenanceMockRouterServer(
            dropConnectionOnScriptRun = true
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val res = MikrotikMaintenanceManager.runMaintenanceNow(creds)
            assertTrue("Expected Success even when router drops socket on reboot, got: $res", res is MaintenanceRunResult.Success)
            res as MaintenanceRunResult.Success
            assertTrue(res.autoInstalledMissingCommands)
            assertTrue(res.disconnectedDuringReboot)
            assertEquals(1, srv.schedulers.size)
            assertEquals(1, srv.scripts.size)
            assertTrue(srv.seenCommands.contains("/system/script/run"))
            val firstRunAttrs = srv.scriptRunRequests.firstOrNull().orEmpty()
            assertTrue(
                "RouterOS /system/script/run should send =number= first for v6/v7 compatibility, got: $firstRunAttrs",
                firstRunAttrs.containsKey("number")
            )
            assertTrue(
                "Maintenance run must NEVER send firewall commands",
                srv.seenCommands.none { it.contains("firewall", ignoreCase = true) }
            )
        }
    }

    @Test
    fun runMaintenanceNow_fallsBackToScriptNameWhenNumberIdRejected() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialSchedulers = listOf(
                mapOf(
                    ".id" to "*10",
                    "name" to "hotspot enable",
                    "start-time" to "startup",
                    "on-event" to MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
                )
            ),
            initialScripts = listOf(
                mapOf(
                    ".id" to "*20",
                    "name" to "Al-Kamel-maintenance",
                    "source" to MikrotikMaintenanceManager.SCRIPT_SOURCE
                )
            ),
            rejectScriptRunByIdOnly = true
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val res = MikrotikMaintenanceManager.runMaintenanceNow(creds)
            assertTrue("Expected fallback to script name to succeed, got: $res", res is MaintenanceRunResult.Success)
            res as MaintenanceRunResult.Success
            assertFalse("Both commands already existed, must not auto-install", res.autoInstalledMissingCommands)
            assertEquals(0, srv.seenCommands.count { it == "/system/scheduler/add" || it == "/system/script/add" })
            assertEquals(2, srv.scriptRunRequests.size)
            assertEquals("*20", srv.scriptRunRequests[0]["number"])
            assertEquals("Al-Kamel-maintenance", srv.scriptRunRequests[1]["number"])
        }
    }

    @Test
    fun runMaintenanceNow_preDispatchSocketDropReturnsFailureInsteadOfFakeSuccess() = runBlocking {
        val server = MaintenanceMockRouterServer(
            dropConnectionOnScriptPrint = true
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val res = MikrotikMaintenanceManager.runMaintenanceNow(creds)
            assertTrue(
                "Drop BEFORE /system/script/run must return Failure (never fake reboot Success), got: $res",
                res is MaintenanceRunResult.Failure
            )
            assertFalse(srv.seenCommands.contains("/system/script/run"))
        }
    }

    @Test
    fun runMaintenanceNow_surfacesScriptRunPermissionTrapAsFailure() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialSchedulers = listOf(
                mapOf(
                    ".id" to "*10",
                    "name" to "hotspot enable",
                    "start-time" to "startup",
                    "on-event" to MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
                )
            ),
            initialScripts = listOf(
                mapOf(
                    ".id" to "*20",
                    "name" to "Al-Kamel-maintenance",
                    "source" to MikrotikMaintenanceManager.SCRIPT_SOURCE
                )
            ),
            rejectScriptRunWithTrap = "not enough permissions"
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val res = MikrotikMaintenanceManager.runMaintenanceNow(creds)
            assertTrue("Expected Failure on script run permission trap, got: $res", res is MaintenanceRunResult.Failure)
            res as MaintenanceRunResult.Failure
            assertTrue(res.errorMessage.contains("not enough permissions"))
        }
    }

    @Test
    fun installMaintenanceCommandsOnce_upgradesLegacyScriptContainingInvalidSlashY() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialSchedulers = listOf(
                mapOf(
                    ".id" to "*10",
                    "name" to "hotspot enable",
                    "start-time" to "startup",
                    "on-event" to MikrotikMaintenanceManager.SCHEDULER_ON_EVENT
                )
            ),
            initialScripts = listOf(
                mapOf(
                    ".id" to "*20",
                    "name" to "Al-Kamel-maintenance",
                    "source" to "/tool user-manager database rebuild;\n/y\n/delay 20s;\n/system reboot;\n/y"
                )
            )
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val upgraded = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected legacy /y script to be upgraded, got: $upgraded", upgraded is MaintenanceInstallResult.Installed)
            assertTrue(srv.seenCommands.contains("/system/script/set"))
            assertEquals(1, srv.scripts.size)
            assertEquals(MikrotikMaintenanceManager.SCRIPT_SOURCE, srv.scripts[0]["source"])
            assertEquals(MikrotikMaintenanceManager.MAINTENANCE_COMMENT, srv.scripts[0]["comment"])
            assertFalse(srv.scripts[0]["source"].orEmpty().contains("/y"))

            // Subsequent call sees clean updated script -> returns «الأوامر موجودة في الروتر»
            val second = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue(second is MaintenanceInstallResult.AlreadyExists)
            assertEquals("الأوامر موجودة في الروتر", (second as MaintenanceInstallResult.AlreadyExists).message)
        }
    }

    @Test
    fun installMaintenanceCommandsOnce_addsOnlyMissingSchedulerWhenScriptAlreadyPresent() = runBlocking {
        val server = MaintenanceMockRouterServer(
            initialScripts = listOf(
                mapOf(
                    ".id" to "*25",
                    "name" to "Al-Kamel-maintenance",
                    "source" to MikrotikMaintenanceManager.SCRIPT_SOURCE
                )
            )
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val before = MikrotikMaintenanceManager.checkCommandsPresence(creds).getOrThrow()
            assertFalse(before.schedulerExists)
            assertTrue(before.scriptExists)
            assertFalse(before.bothExist)
            assertTrue(
                "Presence check must be strictly read-only",
                srv.seenCommands.all { it == "/login" || it.endsWith("/print") }
            )

            val res = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected Installed result, got: $res", res is MaintenanceInstallResult.Installed)
            res as MaintenanceInstallResult.Installed
            assertTrue(res.addedScheduler)
            assertFalse(res.addedScript)
            assertEquals(1, srv.seenCommands.count { it == "/system/scheduler/add" })
            assertEquals(0, srv.seenCommands.count { it == "/system/script/add" })

            val after = MikrotikMaintenanceManager.checkCommandsPresence(creds).getOrThrow()
            assertTrue(after.bothUpToDate)
        }
    }

    @Test
    fun connectionAndCredentialErrors_returnClearArabicFailuresWithoutCrashing() = runBlocking {
        // Missing host, invalid port, blank username
        val blankHost = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(
            MikrotikCredentials("", 8728, "admin", "secret")
        )
        assertTrue(blankHost is MaintenanceInstallResult.Failure)
        assertTrue((blankHost as MaintenanceInstallResult.Failure).errorMessage.contains("IP"))

        val invalidPort = MikrotikMaintenanceManager.runMaintenanceNow(
            MikrotikCredentials("192.168.88.1", 0, "admin", "secret")
        )
        assertTrue(invalidPort is MaintenanceRunResult.Failure)
        assertTrue((invalidPort as MaintenanceRunResult.Failure).errorMessage.contains("منفذ"))

        val blankUser = MikrotikMaintenanceManager.checkCommandsPresence(
            MikrotikCredentials("192.168.88.1", 8728, "   ", "secret")
        )
        assertTrue(blankUser.isFailure)

        // Wrong password against live mock router
        val server = MaintenanceMockRouterServer()
        server.use { srv ->
            val wrongPass = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(
                MikrotikCredentials("127.0.0.1", srv.port, "admin", "wrong")
            )
            assertTrue(wrongPass is MaintenanceInstallResult.Failure)
            assertTrue((wrongPass as MaintenanceInstallResult.Failure).errorMessage.contains("رفض"))
        }

        // Closed TCP port (unreachable router)
        val closedPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val unreachableInstall = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(
            MikrotikCredentials("127.0.0.1", closedPort, "admin", "secret")
        )
        assertTrue(unreachableInstall is MaintenanceInstallResult.Failure)
        assertTrue((unreachableInstall as MaintenanceInstallResult.Failure).errorMessage.isNotBlank())

        val unreachableRun = MikrotikMaintenanceManager.runMaintenanceNow(
            MikrotikCredentials("127.0.0.1", closedPort, "admin", "secret")
        )
        assertTrue(unreachableRun is MaintenanceRunResult.Failure)
        assertTrue((unreachableRun as MaintenanceRunResult.Failure).errorMessage.isNotBlank())
    }

    @Test
    fun runMaintenanceNow_surfacesRouterOsPermissionTrapAsFailure() = runBlocking {
        val server = MaintenanceMockRouterServer(
            rejectWithPermissionTrap = true
        )
        server.use { srv ->
            val creds = MikrotikCredentials("127.0.0.1", srv.port, "admin", "secret")
            val installRes = MikrotikMaintenanceManager.installMaintenanceCommandsOnce(creds)
            assertTrue("Expected Failure on permission trap, got: $installRes", installRes is MaintenanceInstallResult.Failure)
            installRes as MaintenanceInstallResult.Failure
            assertTrue(installRes.errorMessage.contains("not enough permissions"))
        }
    }

    @Test
    fun activeSessionOfflineGuard_hasConfiguredRouterIsFalseInOfflineMode() {
        val offlineSession = ActiveSession(
            networkName = "الكامل",
            hostAddress = "192.196.16.3",
            port = 7712,
            username = "admin",
            password = "secret",
            isOfflineMode = true
        )
        LocalSessionHolder.setSession(offlineSession)
        assertFalse("Offline mode session must not report configured live router", offlineSession.hasConfiguredRouter)

        val onlineSession = offlineSession.copy(isOfflineMode = false)
        LocalSessionHolder.setSession(onlineSession)
        assertTrue(onlineSession.hasConfiguredRouter)
        assertNull(MikrotikMaintenanceManager.validateCredentials(onlineSession.toCredentials()))
    }

    private class MaintenanceMockRouterServer(
        initialSchedulers: List<Map<String, String>> = emptyList(),
        initialScripts: List<Map<String, String>> = emptyList(),
        private val dropConnectionOnScriptRun: Boolean = false,
        private val dropConnectionOnScriptPrint: Boolean = false,
        private val rejectWithPermissionTrap: Boolean = false,
        private val rejectScriptRunByIdOnly: Boolean = false,
        private val rejectScriptRunWithTrap: String? = null
    ) : AutoCloseable {

        val schedulers = CopyOnWriteArrayList<Map<String, String>>(initialSchedulers)
        val scripts = CopyOnWriteArrayList<Map<String, String>>(initialScripts)
        val seenCommands = CopyOnWriteArrayList<String>()
        val scriptRunRequests = CopyOnWriteArrayList<Map<String, String>>()

        private val idCounter = AtomicInteger(100)
        private val running = AtomicBoolean(true)
        private val serverSocket = ServerSocket(0, 20, InetAddress.getLoopbackAddress())
        private val activeSockets = CopyOnWriteArrayList<Socket>()

        val port: Int get() = serverSocket.localPort

        init {
            Thread {
                while (running.get()) {
                    try {
                        val sock = serverSocket.accept()
                        activeSockets.add(sock)
                        Thread { handleClient(sock) }.apply { isDaemon = true; start() }
                    } catch (_: Exception) {
                        if (!running.get()) break
                    }
                }
            }.apply { isDaemon = true; start() }
        }

        private fun handleClient(socket: Socket) {
            try {
                val inp = BufferedInputStream(socket.getInputStream())
                val out = BufferedOutputStream(socket.getOutputStream())
                var loggedIn = false

                while (running.get() && !socket.isClosed) {
                    val words = readSentence(inp) ?: break
                    if (words.isEmpty()) continue
                    val cmd = words[0]
                    val attrs = parseAttrs(words)
                    seenCommands.add(cmd)

                    if (cmd == "/login") {
                        if (attrs["name"] == "admin" && attrs["password"] == "secret") {
                            loggedIn = true
                            writeSentence(out, listOf("!done"))
                        } else {
                            writeSentence(out, listOf("!trap", "=message=invalid user name or password"))
                            writeSentence(out, listOf("!done"))
                        }
                        continue
                    }

                    if (!loggedIn) {
                        writeSentence(out, listOf("!trap", "=message=not logged in"))
                        writeSentence(out, listOf("!done"))
                        continue
                    }

                    when (cmd) {
                        "/system/scheduler/print" -> {
                            schedulers.forEach { rec ->
                                val reply = mutableListOf("!re")
                                rec.forEach { (k, v) -> reply.add("=$k=$v") }
                                writeSentence(out, reply)
                            }
                            writeSentence(out, listOf("!done"))
                        }
                        "/system/script/print" -> {
                            if (dropConnectionOnScriptPrint) {
                                socket.close()
                                break
                            }
                            scripts.forEach { rec ->
                                val reply = mutableListOf("!re")
                                rec.forEach { (k, v) -> reply.add("=$k=$v") }
                                writeSentence(out, reply)
                            }
                            writeSentence(out, listOf("!done"))
                        }
                        "/system/scheduler/add" -> {
                            if (rejectWithPermissionTrap) {
                                writeSentence(out, listOf("!trap", "=message=not enough permissions"))
                                writeSentence(out, listOf("!done"))
                            } else {
                                val id = "*${idCounter.incrementAndGet()}"
                                val rec = LinkedHashMap<String, String>(attrs)
                                rec[".id"] = id
                                schedulers.add(rec)
                                writeSentence(out, listOf("!done", "=ret=$id"))
                            }
                        }
                        "/system/scheduler/set" -> {
                            if (rejectWithPermissionTrap) {
                                writeSentence(out, listOf("!trap", "=message=not enough permissions"))
                                writeSentence(out, listOf("!done"))
                            } else {
                                val targetId = attrs[".id"].orEmpty()
                                val idx = schedulers.indexOfFirst { it[".id"] == targetId }
                                if (idx >= 0) {
                                    val updated = LinkedHashMap(schedulers[idx])
                                    attrs.forEach { (k, v) -> if (k != ".id") updated[k] = v }
                                    schedulers[idx] = updated
                                    writeSentence(out, listOf("!done"))
                                } else {
                                    writeSentence(out, listOf("!trap", "=message=no such item"))
                                    writeSentence(out, listOf("!done"))
                                }
                            }
                        }
                        "/system/script/add" -> {
                            if (rejectWithPermissionTrap) {
                                writeSentence(out, listOf("!trap", "=message=not enough permissions"))
                                writeSentence(out, listOf("!done"))
                            } else {
                                val id = "*${idCounter.incrementAndGet()}"
                                val rec = LinkedHashMap<String, String>(attrs)
                                rec[".id"] = id
                                scripts.add(rec)
                                writeSentence(out, listOf("!done", "=ret=$id"))
                            }
                        }
                        "/system/script/set" -> {
                            if (rejectWithPermissionTrap) {
                                writeSentence(out, listOf("!trap", "=message=not enough permissions"))
                                writeSentence(out, listOf("!done"))
                            } else {
                                val targetId = attrs[".id"].orEmpty()
                                val idx = scripts.indexOfFirst { it[".id"] == targetId }
                                if (idx >= 0) {
                                    val updated = LinkedHashMap(scripts[idx])
                                    attrs.forEach { (k, v) -> if (k != ".id") updated[k] = v }
                                    scripts[idx] = updated
                                    writeSentence(out, listOf("!done"))
                                } else {
                                    writeSentence(out, listOf("!trap", "=message=no such item"))
                                    writeSentence(out, listOf("!done"))
                                }
                            }
                        }
                        "/system/script/run" -> {
                            scriptRunRequests.add(attrs)
                            if (rejectScriptRunWithTrap != null) {
                                writeSentence(out, listOf("!trap", "=message=$rejectScriptRunWithTrap"))
                                writeSentence(out, listOf("!done"))
                            } else if (rejectScriptRunByIdOnly && attrs["number"]?.startsWith("*") == true) {
                                writeSentence(out, listOf("!trap", "=message=input does not match any value of number"))
                                writeSentence(out, listOf("!done"))
                            } else if (dropConnectionOnScriptRun) {
                                socket.close()
                                break
                            } else {
                                writeSentence(out, listOf("!done"))
                            }
                        }
                        else -> writeSentence(out, listOf("!done"))
                    }
                }
            } catch (_: Exception) {
                // Socket closed
            } finally {
                runCatching { socket.close() }
                activeSockets.remove(socket)
            }
        }

        private fun parseAttrs(words: List<String>): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            for (i in 1 until words.size) {
                val w = words[i]
                if (w.startsWith("=")) {
                    val eq = w.indexOf('=', 1)
                    if (eq > 1) map[w.substring(1, eq)] = w.substring(eq + 1)
                }
            }
            return map
        }

        private fun readSentence(inp: BufferedInputStream): List<String>? {
            val words = mutableListOf<String>()
            while (true) {
                val w = readWord(inp) ?: return if (words.isEmpty()) null else words
                if (w.isEmpty()) {
                    if (words.isEmpty()) continue
                    return words
                }
                words.add(w)
            }
        }

        private fun readWord(inp: BufferedInputStream): String? {
            val len = readLength(inp) ?: return null
            if (len == 0) return ""
            val buf = ByteArray(len)
            var off = 0
            while (off < len) {
                val r = inp.read(buf, off, len - off)
                if (r == -1) throw EOFException()
                off += r
            }
            return String(buf, Charsets.UTF_8)
        }

        private fun readLength(inp: BufferedInputStream): Int? {
            val b0 = inp.read()
            if (b0 == -1) return null
            return when {
                (b0 and 0x80) == 0 -> b0
                (b0 and 0xC0) == 0x80 -> ((b0 and 0x3F) shl 8) or inp.read()
                (b0 and 0xE0) == 0xC0 -> ((b0 and 0x1F) shl 16) or (inp.read() shl 8) or inp.read()
                else -> ((b0 and 0x0F) shl 24) or (inp.read() shl 16) or (inp.read() shl 8) or inp.read()
            }
        }

        private fun writeSentence(out: BufferedOutputStream, words: List<String>) {
            for (w in words) {
                val bytes = w.toByteArray(Charsets.UTF_8)
                writeLength(out, bytes.size)
                out.write(bytes)
            }
            out.write(0)
            out.flush()
        }

        private fun writeLength(out: BufferedOutputStream, len: Int) {
            when {
                len < 0x80 -> out.write(len)
                len < 0x4000 -> {
                    val v = len or 0x8000
                    out.write((v shr 8) and 0xFF)
                    out.write(v and 0xFF)
                }
                else -> {
                    val v = len or 0xC00000
                    out.write((v shr 16) and 0xFF)
                    out.write((v shr 8) and 0xFF)
                    out.write(v and 0xFF)
                }
            }
        }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
            activeSockets.forEach { runCatching { it.close() } }
            activeSockets.clear()
        }
    }
}
