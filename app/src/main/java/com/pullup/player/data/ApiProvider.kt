package com.pullup.player.data

/**
 * 播放地址 API 的选择项。
 *
 * 这组值描述的是“请求哪个 API”，与 [Preferences.SOURCE_LEVELS] 的
 * Meting server（网易云、QQ、酷狗等内容源）是两个不同维度。保留两者，
 * 可以在不破坏旧身份码的情况下把设置从“音源”升级成真正的 API 切换。
 */
data class ApiProvider(
    val key: String,
    val label: String,
    val description: String,
)

object ApiProviders {
    const val AUTO = "auto"
    const val METING = "meting"
    const val VKEYS = "vkeys"
    const val OFFICIAL = "official"
    const val AWUP = "awup"

    val ALL: List<ApiProvider> = listOf(
        ApiProvider(AUTO, "自动（推荐）", "AWUP 音质优先 → MeTing → vkeys → 网易云官方"),
        ApiProvider(METING, "MeTing API", "适合 VIP 解析与多音源"),
        ApiProvider(VKEYS, "vkeys API", "支持 v2 音质参数；以实际可播回包为准"),
        ApiProvider(OFFICIAL, "网易云官方 API", "稳定试听地址"),
        ApiProvider(AWUP, "AWUP API", "按服务端实际音质返回，最高 exhigh"),
    )

    fun byKey(key: String): ApiProvider = ALL.firstOrNull { it.key == key } ?: ALL.first()
    fun indexOf(key: String): Int = ALL.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: 0
}
