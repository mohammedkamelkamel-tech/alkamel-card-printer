package com.alkamel.cardprinter.data.local.model

enum class NetworkDeviceType(
    val arabicLabel: String,
    val defaultManufacturer: String,
    val defaultPort: Int
) {
    MIKROTIK("مايكروتك (MikroTik)", "MikroTik", 8291),
    UBIQUITI("يوبيكويتي (Ubiquiti)", "Ubiquiti", 443),
    NANOSTATION("نانو ستيشن (NanoStation)", "Ubiquiti", 80),
    ACCESS_POINT("أكسس بوينت (Access Point)", "", 80),
    SWITCH("سويتش (Switch)", "", 80),
    ROUTER("راوتر (Router)", "", 80),
    SERVER("سيرفر (Server)", "", 22),
    IP_CAMERA("كاميرا IP", "", 554),
    OTHER("جهاز شبكة آخر", "", 80)
}

enum class DeviceCheckMethod(val arabicLabel: String, val shortLabel: String) {
    AUTO("تلقائي (Ping + منفذ)", "تلقائي"),
    ICMP_PING("فحص Ping (ICMP)", "Ping"),
    TCP_PORT("فحص المنفذ (TCP Port)", "TCP")
}

enum class DeviceConnectionStatus(val arabicLabel: String) {
    ONLINE("يعمل"),
    SLOW("استجابة بطيئة"),
    OFFLINE("متوقف"),
    UNCHECKED("لم يُفحص بعد")
}

data class NetworkDeviceCountsSummary(
    val totalCount: Int = 0,
    val onlineCount: Int = 0,
    val offlineCount: Int = 0,
    val slowCount: Int = 0,
    val uncheckedCount: Int = 0
)

object DefaultDeviceLocationGroups {
    const val MAIN_SITE = "الموقع الرئيسي"
    const val ZONE_1 = "المنطقة الأولى"
    const val ZONE_2 = "المنطقة الثانية"
    const val ZONE_3 = "المنطقة الثالثة"
    const val DISTRIBUTION_POINTS = "نقاط التوزيع"
    const val MAIN_SERVER = "السيرفر الرئيسي"

    val ALL: List<String> = listOf(
        MAIN_SITE,
        ZONE_1,
        ZONE_2,
        ZONE_3,
        DISTRIBUTION_POINTS,
        MAIN_SERVER
    )
}
