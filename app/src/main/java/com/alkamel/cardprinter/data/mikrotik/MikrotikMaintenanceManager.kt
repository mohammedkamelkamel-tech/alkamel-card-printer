package com.alkamel.cardprinter.data.mikrotik

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.IOException
import java.net.BindException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

data class RouterMaintenancePresence(
    val schedulerExists: Boolean,
    val scriptExists: Boolean,
    val schedulerId: String? = null,
    val scriptId: String? = null,
    val scriptNeedsUpgrade: Boolean = false,
    val schedulerDisabled: Boolean = false,
    val schedulerNeedsUpgrade: Boolean = false
) {
    val bothExist: Boolean get() = schedulerExists && scriptExists
    val bothUpToDate: Boolean get() = bothExist && !scriptNeedsUpgrade && !schedulerNeedsUpgrade
}

sealed class MaintenanceInstallResult {
    data class AlreadyExists(
        val message: String = MikrotikMaintenanceManager.MSG_COMMANDS_ALREADY_EXIST,
        val presence: RouterMaintenancePresence
    ) : MaintenanceInstallResult()

    data class Installed(
        val message: String,
        val addedScheduler: Boolean,
        val addedScript: Boolean,
        val presence: RouterMaintenancePresence
    ) : MaintenanceInstallResult()

    data class Failure(
        val errorMessage: String
    ) : MaintenanceInstallResult()
}

sealed class MaintenanceRunResult {
    data class Success(
        val message: String,
        val autoInstalledMissingCommands: Boolean = false,
        val disconnectedDuringReboot: Boolean = false,
        val presence: RouterMaintenancePresence? = null
    ) : MaintenanceRunResult()

    data class Failure(
        val errorMessage: String
    ) : MaintenanceRunResult()
}

/**
 * Real MikroTik RouterOS Binary API manager for router maintenance:
 * 1. Verifies/installs once the startup Hotspot re-enable Scheduler (`hotspot enable`)
 *    and the User Manager maintenance Script (`Al-Kamel-maintenance`).
 * 2. Executes immediate maintenance on demand via `/system/script/run` after explicit user confirmation.
 * 3. Enforces payload safety checks (no `/y`, no `/delay `, no firewall/address-list/import/reset)
 *    and prevents duplicate additions or concurrent overlapping runs.
 */
object MikrotikMaintenanceManager {

    const val SCHEDULER_NAME = "hotspot enable"
    const val SCHEDULER_START_TIME = "startup"
    const val SCHEDULER_ON_EVENT =
        "/ip hotspot disable [find];\n" +
            ":delay 60s;\n" +
            "/ip hotspot enable [find];"

    const val SCRIPT_NAME = "Al-Kamel-maintenance"
    const val SCRIPT_SOURCE =
        "/ip hotspot disable [find];\n" +
            "/tool user-manager user remove [find where !actual-profile and uptime-used>0s];\n" +
            "/tool user-manager session close-session [find];\n" +
            "/tool user-manager session remove [find];\n" +
            "/tool user-manager log remove [find];\n" +
            "/tool user-manager database rebuild;\n" +
            ":delay 20s;\n" +
            "/tool user-manager database rebuild-log;\n" +
            ":delay 20s;\n" +
            "/system reboot;"

    const val MAINTENANCE_COMMENT = "alkamel-maintenance"
    const val MSG_COMMANDS_ALREADY_EXIST = "الأوامر موجودة في الروتر"

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val COMMAND_TIMEOUT_MS = 20_000
    private const val RUN_SCRIPT_TIMEOUT_MS = 55_000

    private val operationMutex = Mutex()

    private val FORBIDDEN_PAYLOAD_TOKENS = listOf(
        "firewall",
        "address-list",
        "reset-configuration",
        "/import"
    )

    /**
     * Validates that a maintenance script/scheduler payload contains NO invalid `/y` or `/delay `
     * directives and NO firewall/address-list/reset/import instructions.
     * Returns null when safe, or a descriptive Arabic error message if unsafe.
     */
    fun validateMaintenancePayloadSafety(payload: String): String? {
        if (payload.isBlank()) {
            return "محتوى أمر الصيانة فارغ ولا يمكن إرساله إلى الراوتر."
        }
        val lines = payload.lines().map { it.trim() }
        if (lines.any { it.equals("/y", ignoreCase = true) || it.contains("/y", ignoreCase = true) }) {
            return "تم منع إرسال أمر صيانة يحتوي على /y غير الصالحة في RouterOS."
        }
        if (lines.any { it.startsWith("/delay", ignoreCase = true) || it.contains("/delay ", ignoreCase = true) }) {
            return "تم منع إرسال أمر صيانة يحتوي على /delay بدلاً من :delay."
        }
        val lower = payload.lowercase(Locale.US)
        for (token in FORBIDDEN_PAYLOAD_TOKENS) {
            if (lower.contains(token)) {
                return "تم منع إرسال أمر صيانة يحتوي على أمر غير مسموح به ($token)."
            }
        }
        return null
    }

    fun validateCredentials(credentials: MikrotikCredentials?): String? {
        if (credentials == null) {
            return "لا توجد إعدادات اتصال براوتر المايكروتيك. يرجى تسجيل الدخول إلى الراوتر أولاً."
        }
        if (credentials.host.trim().isEmpty()) {
            return "عنوان IP أو Host للراوتر غير مضبوط. يرجى إكمال إعدادات اتصال المايكروتيك أولاً."
        }
        if (credentials.port !in 1..65535) {
            return "رقم منفذ MikroTik API غير صالح (${credentials.port}). المنفذ الافتراضي هو 8728."
        }
        if (credentials.username.trim().isEmpty()) {
            return "اسم مستخدم المايكروتيك غير مضبوط. يرجى إكمال بيانات تسجيل الدخول للراوتر أولاً."
        }
        return null
    }

    /**
     * Checks live RouterOS `/system/scheduler/print` and `/system/script/print`
     * in strict read-only mode to determine whether both maintenance commands already exist on the router.
     */
    suspend fun checkCommandsPresence(
        credentials: MikrotikCredentials
    ): Result<RouterMaintenancePresence> = withContext(Dispatchers.IO) {
        validateCredentials(credentials)?.let { err ->
            return@withContext Result.failure(IllegalArgumentException(err))
        }
        val client = MikrotikApiClient(
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = COMMAND_TIMEOUT_MS,
            readOnly = true
        )
        try {
            val loginRes = client.connectAndLogin(credentials)
            if (loginRes.isFailure) {
                return@withContext Result.failure(
                    loginRes.exceptionOrNull() ?: IOException("تعذر الاتصال براوتر المايكروتيك.")
                )
            }
            queryPresenceInternal(client)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            client.close()
        }
    }

    /**
     * Connects to the router, checks if `hotspot enable` (Scheduler) and `Al-Kamel-maintenance`
     * (Script) already exist:
     * - If BOTH exist and are valid/enabled: does NOT re-add or modify them and returns
     *   [MaintenanceInstallResult.AlreadyExists] with message «الأوامر موجودة في الروتر».
     * - Otherwise: adds only the missing item(s) (or repairs legacy broken `/y` or disabled scheduler
     *   in-place without duplicating), re-queries the router to verify installation, and returns
     *   [MaintenanceInstallResult.Installed].
     */
    suspend fun installMaintenanceCommandsOnce(
        credentials: MikrotikCredentials,
        onStatusStep: (String) -> Unit = {}
    ): MaintenanceInstallResult = withContext(Dispatchers.IO) {
        validateCredentials(credentials)?.let { err ->
            return@withContext MaintenanceInstallResult.Failure(err)
        }
        validateMaintenancePayloadSafety(SCHEDULER_ON_EVENT)?.let { err ->
            return@withContext MaintenanceInstallResult.Failure(err)
        }
        validateMaintenancePayloadSafety(SCRIPT_SOURCE)?.let { err ->
            return@withContext MaintenanceInstallResult.Failure(err)
        }
        if (!operationMutex.tryLock()) {
            return@withContext MaintenanceInstallResult.Failure(
                "توجد عملية صيانة أخرى قيد التنفيذ حالياً. يرجى الانتظار حتى اكتمالها."
            )
        }

        val client = MikrotikApiClient(
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = COMMAND_TIMEOUT_MS,
            readOnly = false
        )
        try {
            onStatusStep("جارٍ الاتصال براوتر المايكروتيك...")
            val loginRes = client.connectAndLogin(credentials)
            if (loginRes.isFailure) {
                return@withContext MaintenanceInstallResult.Failure(
                    loginRes.exceptionOrNull()?.localizedMessage ?: "تعذر الاتصال براوتر المايكروتيك."
                )
            }

            onStatusStep("جارٍ التحقق من وجود أوامر الصيانة في الراوتر...")
            val initialPresence = queryPresenceInternal(client).getOrElse { err ->
                return@withContext MaintenanceInstallResult.Failure(
                    err.localizedMessage ?: "تعذر قراءة قائمة السكربتات والمجدول من الراوتر."
                )
            }

            if (initialPresence.bothUpToDate) {
                return@withContext MaintenanceInstallResult.AlreadyExists(
                    message = MSG_COMMANDS_ALREADY_EXIST,
                    presence = initialPresence
                )
            }

            var addedScheduler = false
            var addedScript = false
            var updatedScheduler = false
            var updatedLegacyScript = false

            val initialSchedulerId = initialPresence.schedulerId
            if (!initialPresence.schedulerExists) {
                onStatusStep("جارٍ إضافة مجدول تفعيل الهوتسبوت ($SCHEDULER_NAME)...")
                val addSchedulerRes = client.execute(
                    command = "/system/scheduler/add",
                    params = listOf(
                        "=name=$SCHEDULER_NAME",
                        "=start-time=$SCHEDULER_START_TIME",
                        "=on-event=$SCHEDULER_ON_EVENT",
                        "=disabled=no",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                )
                val schedCmd = addSchedulerRes.getOrElse { err ->
                    return@withContext MaintenanceInstallResult.Failure(
                        err.localizedMessage ?: "تعذر إضافة المجدول ($SCHEDULER_NAME) إلى الراوتر."
                    )
                }
                if (!schedCmd.isSuccess) {
                    return@withContext MaintenanceInstallResult.Failure(
                        "رفض الراوتر إضافة المجدول ($SCHEDULER_NAME): ${schedCmd.trapMessage}"
                    )
                }
                addedScheduler = true
            } else if (initialPresence.schedulerNeedsUpgrade && !initialSchedulerId.isNullOrBlank()) {
                onStatusStep("جارٍ تفعيل وتحديث مجدول الهوتسبوت ($SCHEDULER_NAME) على الراوتر...")
                val setSchedRes = client.execute(
                    command = "/system/scheduler/set",
                    params = listOf(
                        "=.id=$initialSchedulerId",
                        "=start-time=$SCHEDULER_START_TIME",
                        "=on-event=$SCHEDULER_ON_EVENT",
                        "=disabled=no",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                )
                val schedSetCmd = setSchedRes.getOrElse { err ->
                    return@withContext MaintenanceInstallResult.Failure(
                        err.localizedMessage ?: "تعذر تحديث المجدول ($SCHEDULER_NAME) على الراوتر."
                    )
                }
                if (!schedSetCmd.isSuccess) {
                    return@withContext MaintenanceInstallResult.Failure(
                        "رفض الراوتر تحديث المجدول ($SCHEDULER_NAME): ${schedSetCmd.trapMessage}"
                    )
                }
                updatedScheduler = true
            }

            val initialScriptId = initialPresence.scriptId
            if (!initialPresence.scriptExists) {
                onStatusStep("جارٍ إضافة سكربت الصيانة ($SCRIPT_NAME)...")
                val addScriptRes = client.execute(
                    command = "/system/script/add",
                    params = listOf(
                        "=name=$SCRIPT_NAME",
                        "=source=$SCRIPT_SOURCE",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                )
                val scriptCmd = addScriptRes.getOrElse { err ->
                    return@withContext MaintenanceInstallResult.Failure(
                        err.localizedMessage ?: "تعذر إضافة سكربت الصيانة ($SCRIPT_NAME) إلى الراوتر."
                    )
                }
                if (!scriptCmd.isSuccess) {
                    return@withContext MaintenanceInstallResult.Failure(
                        "رفض الراوتر إضافة سكربت الصيانة ($SCRIPT_NAME): ${scriptCmd.trapMessage}"
                    )
                }
                addedScript = true
            } else if (initialPresence.scriptNeedsUpgrade && !initialScriptId.isNullOrBlank()) {
                onStatusStep("جارٍ تحديث سكربت الصيانة ($SCRIPT_NAME) وإزالة الأوامر القديمة غير الصالحة...")
                val updateScriptRes = client.execute(
                    command = "/system/script/set",
                    params = listOf(
                        "=.id=$initialScriptId",
                        "=source=$SCRIPT_SOURCE",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                )
                val updateCmd = updateScriptRes.getOrElse { err ->
                    return@withContext MaintenanceInstallResult.Failure(
                        err.localizedMessage ?: "تعذر تحديث سكربت الصيانة ($SCRIPT_NAME) على الراوتر."
                    )
                }
                if (!updateCmd.isSuccess) {
                    return@withContext MaintenanceInstallResult.Failure(
                        "رفض الراوتر تحديث سكربت الصيانة ($SCRIPT_NAME): ${updateCmd.trapMessage}"
                    )
                }
                updatedLegacyScript = true
            }

            onStatusStep("جارٍ التحقق الفعلي من حفظ الأوامر في الراوتر...")
            val verifiedPresence = queryPresenceInternal(client).getOrElse { err ->
                return@withContext MaintenanceInstallResult.Failure(
                    err.localizedMessage ?: "تم إرسال الأوامر ولكن تعذر التحقق من وجودها في الراوتر."
                )
            }

            if (!verifiedPresence.bothUpToDate) {
                return@withContext MaintenanceInstallResult.Failure(
                    "لم يتم العثور على جميع أوامر الصيانة المحدثة بعد الإضافة. تأكد من صلاحيات المستخدم (write/policy) على الراوتر."
                )
            }

            val successMsg = when {
                addedScheduler && addedScript ->
                    "تمت إضافة أوامر الصيانة (Scheduler + Script) إلى الراوتر والتحقق من وجودها بنجاح."
                updatedLegacyScript && addedScheduler ->
                    "تمت إضافة مجدول ($SCHEDULER_NAME) وتحديث سكربت ($SCRIPT_NAME) بنجاح."
                updatedScheduler && addedScript ->
                    "تم تفعيل مجدول ($SCHEDULER_NAME) وإضافة سكربت ($SCRIPT_NAME) بنجاح."
                updatedLegacyScript && updatedScheduler ->
                    "تم تحديث سكربت ($SCRIPT_NAME) وتفعيل مجدول ($SCHEDULER_NAME) على الراوتر بنجاح."
                updatedLegacyScript ->
                    "تم تحديث سكربت الصيانة ($SCRIPT_NAME) على الراوتر وإصلاح أوامر إعادة التشغيل بنجاح."
                updatedScheduler ->
                    "تم تفعيل وتحديث مجدول ($SCHEDULER_NAME) على الراوتر بنجاح."
                addedScheduler ->
                    "تمت إضافة مجدول ($SCHEDULER_NAME) بنجاح والتحقق من اكتمال أوامر الصيانة في الراوتر."
                else ->
                    "تمت إضافة سكربت ($SCRIPT_NAME) بنجاح والتحقق من اكتمال أوامر الصيانة في الراوتر."
            }

            MaintenanceInstallResult.Installed(
                message = successMsg,
                addedScheduler = addedScheduler,
                addedScript = addedScript,
                presence = verifiedPresence
            )
        } catch (e: Exception) {
            MaintenanceInstallResult.Failure(
                e.localizedMessage ?: "حدث خطأ غير متوقع أثناء إضافة أوامر الصيانة."
            )
        } finally {
            client.close()
            operationMutex.unlock()
        }
    }

    /**
     * Executes immediate router maintenance via RouterOS API (ONLY after explicit user confirmation):
     * 1. Connects to the active router and ensures both `hotspot enable` (enabled) and
     *    `Al-Kamel-maintenance` (valid syntax) are present so Hotspot always auto-re-enables after reboot.
     * 2. Runs `Al-Kamel-maintenance` via `/system/script/run` using RouterOS-standard `=number=`
     *    (with safe fallback if a specific RouterOS build expects script name or `=.id=`).
     * 3. Treats transport drop/timeout as expected reboot ONLY AFTER `/system/script/run` has actually
     *    been dispatched, and surfaces all connection/permission/trap errors clearly.
     */
    suspend fun runMaintenanceNow(
        credentials: MikrotikCredentials,
        onStatusStep: (String) -> Unit = {}
    ): MaintenanceRunResult = withContext(Dispatchers.IO) {
        validateCredentials(credentials)?.let { err ->
            return@withContext MaintenanceRunResult.Failure(err)
        }
        validateMaintenancePayloadSafety(SCHEDULER_ON_EVENT)?.let { err ->
            return@withContext MaintenanceRunResult.Failure(err)
        }
        validateMaintenancePayloadSafety(SCRIPT_SOURCE)?.let { err ->
            return@withContext MaintenanceRunResult.Failure(err)
        }
        if (!operationMutex.tryLock()) {
            return@withContext MaintenanceRunResult.Failure(
                "توجد عملية صيانة أخرى قيد التنفيذ حالياً. يرجى الانتظار حتى اكتمالها."
            )
        }

        val client = MikrotikApiClient(
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = COMMAND_TIMEOUT_MS,
            readOnly = false
        )
        var autoInstalled = false
        var scriptRunDispatched = false
        try {
            onStatusStep("جارٍ الاتصال براوتر المايكروتيك...")
            val loginRes = client.connectAndLogin(credentials)
            if (loginRes.isFailure) {
                return@withContext MaintenanceRunResult.Failure(
                    loginRes.exceptionOrNull()?.localizedMessage ?: "تعذر الاتصال براوتر المايكروتيك."
                )
            }

            onStatusStep("جارٍ فحص جاهزية أوامر الصيانة على الراوتر...")
            var presence = queryPresenceInternal(client).getOrElse { err ->
                return@withContext MaintenanceRunResult.Failure(
                    err.localizedMessage ?: "تعذر فحص السكربتات على الراوتر."
                )
            }

            val currentSchedulerId = presence.schedulerId
            if (!presence.schedulerExists) {
                onStatusStep("جارٍ تهيئة مجدول تفعيل الهوتسبوت ($SCHEDULER_NAME) قبل الصيانة...")
                val schedRes = client.execute(
                    command = "/system/scheduler/add",
                    params = listOf(
                        "=name=$SCHEDULER_NAME",
                        "=start-time=$SCHEDULER_START_TIME",
                        "=on-event=$SCHEDULER_ON_EVENT",
                        "=disabled=no",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                ).getOrElse { err ->
                    return@withContext MaintenanceRunResult.Failure(
                        err.localizedMessage ?: "تعذر إضافة مجدول تفعيل الهوتسبوت قبل الصيانة."
                    )
                }
                if (!schedRes.isSuccess) {
                    return@withContext MaintenanceRunResult.Failure(
                        "رفض الراوتر إضافة المجدول ($SCHEDULER_NAME): ${schedRes.trapMessage}"
                    )
                }
                autoInstalled = true
            } else if (presence.schedulerNeedsUpgrade && !currentSchedulerId.isNullOrBlank()) {
                onStatusStep("جارٍ تفعيل مجدول الهوتسبوت ($SCHEDULER_NAME) قبل بدء الصيانة...")
                val schedSetRes = client.execute(
                    command = "/system/scheduler/set",
                    params = listOf(
                        "=.id=$currentSchedulerId",
                        "=start-time=$SCHEDULER_START_TIME",
                        "=on-event=$SCHEDULER_ON_EVENT",
                        "=disabled=no",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                ).getOrElse { err ->
                    return@withContext MaintenanceRunResult.Failure(
                        err.localizedMessage ?: "تعذر تفعيل مجدول الهوتسبوت قبل الصيانة."
                    )
                }
                if (!schedSetRes.isSuccess) {
                    return@withContext MaintenanceRunResult.Failure(
                        "رفض الراوتر تفعيل المجدول ($SCHEDULER_NAME): ${schedSetRes.trapMessage}"
                    )
                }
                autoInstalled = true
            }

            val currentScriptId = presence.scriptId
            if (!presence.scriptExists) {
                onStatusStep("جارٍ تهيئة سكربت الصيانة ($SCRIPT_NAME) قبل التشغيل...")
                val scriptRes = client.execute(
                    command = "/system/script/add",
                    params = listOf(
                        "=name=$SCRIPT_NAME",
                        "=source=$SCRIPT_SOURCE",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                ).getOrElse { err ->
                    return@withContext MaintenanceRunResult.Failure(
                        err.localizedMessage ?: "تعذر إضافة سكربت الصيانة قبل التشغيل."
                    )
                }
                if (!scriptRes.isSuccess) {
                    return@withContext MaintenanceRunResult.Failure(
                        "رفض الراوتر إضافة سكربت الصيانة ($SCRIPT_NAME): ${scriptRes.trapMessage}"
                    )
                }
                autoInstalled = true
            } else if (presence.scriptNeedsUpgrade && !currentScriptId.isNullOrBlank()) {
                onStatusStep("جارٍ تحديث سكربت الصيانة ($SCRIPT_NAME) على الراوتر قبل التنفيذ...")
                val setRes = client.execute(
                    command = "/system/script/set",
                    params = listOf(
                        "=.id=$currentScriptId",
                        "=source=$SCRIPT_SOURCE",
                        "=comment=$MAINTENANCE_COMMENT"
                    ),
                    timeoutMs = COMMAND_TIMEOUT_MS,
                    autoReconnect = false
                ).getOrElse { err ->
                    return@withContext MaintenanceRunResult.Failure(
                        err.localizedMessage ?: "تعذر تحديث سكربت الصيانة قبل التشغيل."
                    )
                }
                if (!setRes.isSuccess) {
                    return@withContext MaintenanceRunResult.Failure(
                        "رفض الراوتر تحديث سكربت الصيانة ($SCRIPT_NAME): ${setRes.trapMessage}"
                    )
                }
                autoInstalled = true
            }

            if (autoInstalled || presence.scriptId.isNullOrBlank()) {
                presence = queryPresenceInternal(client).getOrElse { err ->
                    return@withContext MaintenanceRunResult.Failure(
                        err.localizedMessage ?: "تعذر التحقق من سكربت الصيانة قبل التشغيل."
                    )
                }
            }

            if (!presence.bothUpToDate) {
                return@withContext MaintenanceRunResult.Failure(
                    "تعذر التحقق من جاهزية أوامر الصيانة على الراوتر قبل التشغيل. تأكد من صلاحيات المستخدم على الراوتر."
                )
            }

            // Close cached telemetry socket right BEFORE invoking the rebooting script
            MikrotikSyncManager.closeTelemetryConnection()

            val verifiedId = presence.scriptId?.takeIf { it.isNotBlank() }
            val runParamCandidates = buildList {
                if (verifiedId != null) {
                    add("=number=$verifiedId")
                }
                add("=number=$SCRIPT_NAME")
                if (verifiedId != null) {
                    add("=.id=$verifiedId")
                }
            }.distinct()

            onStatusStep("جارٍ إرسال أوامر الصيانة وإعادة التشغيل إلى الراوتر...")

            var lastTrapMessage: String? = null
            for ((index, param) in runParamCandidates.withIndex()) {
                scriptRunDispatched = true
                val attemptRes = client.execute(
                    command = "/system/script/run",
                    params = listOf(param),
                    timeoutMs = RUN_SCRIPT_TIMEOUT_MS,
                    autoReconnect = false
                )

                if (attemptRes.isSuccess) {
                    val cmdResult = attemptRes.getOrThrow()
                    if (cmdResult.isSuccess) {
                        return@withContext MaintenanceRunResult.Success(
                            message = "تم إرسال أوامر الصيانة وإعادة التشغيل إلى الراوتر ($SCRIPT_NAME) بنجاح. يقوم الراوتر الآن بتنظيف User Manager وإعادة بناء القاعدة ثم إعادة التشغيل تلقائياً.",
                            autoInstalledMissingCommands = autoInstalled,
                            disconnectedDuringReboot = false,
                            presence = presence
                        )
                    }

                    val trap = cmdResult.trapMessage.orEmpty()
                    lastTrapMessage = trap

                    // If RouterOS sent !fatal because it is shutting down/rebooting right after starting script
                    if (isFatalRebootTrap(trap)) {
                        return@withContext MaintenanceRunResult.Success(
                            message = "بدأت الصيانة بالفعل ويقوم الراوتر الآن بإعادة التشغيل. ستعود الخدمة تلقائياً بعد التشغيل.",
                            autoInstalledMissingCommands = autoInstalled,
                            disconnectedDuringReboot = true,
                            presence = presence
                        )
                    }

                    // Try next parameter variant ONLY when RouterOS rejected the parameter name/target
                    val canTryNextParam = index < runParamCandidates.lastIndex &&
                        isScriptRunParameterTrap(trap) &&
                        client.isOpen
                    if (canTryNextParam) {
                        continue
                    }

                    return@withContext MaintenanceRunResult.Failure(
                        "رفض الراوتر تشغيل سكربت الصيانة: ${trap.ifBlank { "خطأ غير معروف من RouterOS" }}"
                    )
                }

                val err = attemptRes.exceptionOrNull()
                if (isExpectedRebootDisconnect(err)) {
                    return@withContext MaintenanceRunResult.Success(
                        message = "بدأت الصيانة بالفعل وانقطع الاتصال كما هو متوقع أثناء تعطيل الهوتسبوت وإعادة بناء قاعدة البيانات وإعادة تشغيل الراوتر. ستعود الخدمة تلقائياً بعد التشغيل.",
                        autoInstalledMissingCommands = autoInstalled,
                        disconnectedDuringReboot = true,
                        presence = presence
                    )
                }

                return@withContext MaintenanceRunResult.Failure(
                    err?.localizedMessage ?: "تعذر تنفيذ الصيانة على الراوتر."
                )
            }

            MaintenanceRunResult.Failure(
                "رفض الراوتر تشغيل سكربت الصيانة: ${lastTrapMessage.orEmpty().ifBlank { "تعذر تحديد السكربت على الراوتر" }}"
            )
        } catch (e: Exception) {
            if (scriptRunDispatched && isExpectedRebootDisconnect(e)) {
                MaintenanceRunResult.Success(
                    message = "بدأت الصيانة بالفعل وانقطع الاتصال أثناء إعادة تشغيل الراوتر. ستعود الخدمة تلقائياً بعد التشغيل.",
                    autoInstalledMissingCommands = autoInstalled,
                    disconnectedDuringReboot = true
                )
            } else {
                MaintenanceRunResult.Failure(
                    e.localizedMessage ?: "حدث خطأ غير متوقع أثناء تنفيذ الصيانة."
                )
            }
        } finally {
            client.close()
            operationMutex.unlock()
        }
    }

    private suspend fun queryPresenceInternal(
        client: MikrotikApiClient
    ): Result<RouterMaintenancePresence> {
        val schedPrint = client.execute(
            command = "/system/scheduler/print",
            timeoutMs = COMMAND_TIMEOUT_MS
        ).getOrElse { return Result.failure(it) }

        if (!schedPrint.isSuccess) {
            return Result.failure(
                IOException("تعذر قراءة Scheduler من الراوتر: ${schedPrint.trapMessage}")
            )
        }

        val scriptPrint = client.execute(
            command = "/system/script/print",
            timeoutMs = COMMAND_TIMEOUT_MS
        ).getOrElse { return Result.failure(it) }

        if (!scriptPrint.isSuccess) {
            return Result.failure(
                IOException("تعذر قراءة Scripts من الراوتر: ${scriptPrint.trapMessage}")
            )
        }

        val matchedScheduler = schedPrint.records.firstOrNull { rec ->
            rec["name"]?.trim() == SCHEDULER_NAME
        } ?: schedPrint.records.firstOrNull { rec ->
            rec["name"]?.trim().equals(SCHEDULER_NAME, ignoreCase = true)
        }

        val matchedScript = scriptPrint.records.firstOrNull { rec ->
            rec["name"]?.trim() == SCRIPT_NAME
        } ?: scriptPrint.records.firstOrNull { rec ->
            rec["name"]?.trim().equals(SCRIPT_NAME, ignoreCase = true)
        }

        val existingScriptSource = matchedScript?.get("source").orEmpty()
        val hasLegacyBrokenScript = matchedScript != null && (
            existingScriptSource.contains("/y", ignoreCase = true) ||
                existingScriptSource.contains("/delay ", ignoreCase = true)
            )

        val schedulerDisabled = matchedScheduler?.get("disabled")
            ?.trim()
            ?.equals("true", ignoreCase = true) == true
        val existingSchedulerEvent = matchedScheduler?.get("on-event").orEmpty()
        val hasLegacyBrokenScheduler = matchedScheduler != null && (
            schedulerDisabled ||
                existingSchedulerEvent.contains("/y", ignoreCase = true) ||
                existingSchedulerEvent.contains("/delay ", ignoreCase = true)
            )

        return Result.success(
            RouterMaintenancePresence(
                schedulerExists = matchedScheduler != null,
                scriptExists = matchedScript != null,
                schedulerId = matchedScheduler?.get(".id"),
                scriptId = matchedScript?.get(".id"),
                scriptNeedsUpgrade = hasLegacyBrokenScript,
                schedulerDisabled = schedulerDisabled,
                schedulerNeedsUpgrade = hasLegacyBrokenScheduler
            )
        )
    }

    private fun isScriptRunParameterTrap(trapMessage: String): Boolean {
        val lower = trapMessage.lowercase(Locale.US)
        return lower.contains("no such item") ||
            lower.contains("parameter") ||
            lower.contains("unknown argument") ||
            lower.contains("value of number") ||
            lower.contains("missing =number")
    }

    private fun isFatalRebootTrap(trapMessage: String): Boolean {
        val lower = trapMessage.lowercase(Locale.US)
        return lower.contains("!fatal") ||
            lower.contains("reboot") ||
            lower.contains("session terminated")
    }

    private fun isExpectedRebootDisconnect(error: Throwable?): Boolean {
        if (error == null) return false
        val root = error.cause ?: error
        if (
            root is ConnectException ||
            root is NoRouteToHostException ||
            root is BindException ||
            root is UnknownHostException ||
            root is SecurityException ||
            root is MikrotikAuthenticationException ||
            error is SecurityException ||
            error is MikrotikAuthenticationException
        ) {
            return false
        }
        if (root is EOFException || root is SocketException || root is SocketTimeoutException) {
            return true
        }
        val msg = error.message.orEmpty().lowercase(Locale.US)
        return msg.contains("eof") ||
            msg.contains("reset") ||
            msg.contains("closed") ||
            msg.contains("timed out") ||
            msg.contains("انقطع الاتصال") ||
            msg.contains("انتهت مهلة")
    }
}
