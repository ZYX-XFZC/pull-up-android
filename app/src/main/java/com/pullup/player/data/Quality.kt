package com.pullup.player.data

/**
 * 音质档位表（用户 m01767 指定）。
 *
 * ## 为什么是一张「key + 中文标签 + 能不能真拿到」的表
 *
 * 旧版把音质当成 `br`（码率）传给老接口 `/song/url`，那是错的方向：实测该端点**完全忽略**
 * `br` 与 `level`，传什么码率都回同一份文件。真正认档位的是 **`/song/url/v1?level=<key>`**，
 * 它按 `level` 下发，并在回包里用 `level` 字段**如实报告实际下发的档位** ——
 * 于是「切音质」这件事才第一次真的有东西可切。
 *
 * ## 当前 API 探测口径（2026-11-28）
 *
 * 实测 AWUP 的 `/song/url/v1` 对 `standard` / `higher` / `exhigh` 返回对应的实际档位；请求
 * `lossless`、Hi-Res、空间音频和母带时都会降到 `exhigh`（约 320 kbps MP3）。MeTing 与网易云
 * 官方 outer URL 只返回直链/重定向，没有音质字段；本轮 vkeys 对有效歌曲 ID 也未返回可用地址。
 * 因此菜单只对自动/AWUP 开放已验证的三档，实际播放仍必须以回包的 `served` 字段为准。
 * 这避免把请求参数误报成已经获取到的音质。
 *
 * [bitrate] 只作展示与容量估算用；真正的请求参数是 [key]。
 */
object Quality {

    /**
     * 一个音质档位。
     *
     * @param key 传给 `/song/url/v1?level=` 的档位标识（网易云口径）。
     * @param label 界面显示名（用户逐字指定）。
     * @param bitrate 该档位对应的码率，仅用于展示/体积估算。
     * @param implemented 服务端是否真能下发这一档（false ⇒ 界面标「未实现」）。
     */
    data class Level(
        val key: String,
        val label: String,
        val bitrate: Int,
        val implemented: Boolean,
    )

    const val STANDARD = "standard"
    const val HIGHER = "higher"
    const val EXHIGH = "exhigh"
    const val LOSSLESS = "lossless"
    const val HIRES = "hires"
    const val JYEFFECT = "jyeffect"
    const val SKY = "sky"
    const val JYMASTER = "jymaster"

    /**
     * 全部档位，从低到高。
     *
     * 说明两点：
     * - `higher`（192k）用户没点名，但实测能真下发，作为能用的中间档一并列出，不浪费。
     * - `exhigh` 的显示名就是用户写的字面量 `exhigh`（其余档位他都给了中文名，只有这档写了
     *   标识符本身）；要改成「极高」只需动这一行的 [Level.label]。
     */
    val LEVELS: List<Level> = listOf(
        Level(STANDARD, "标准", 128_000, true),
        Level(HIGHER, "较高", 192_000, true),
        Level(EXHIGH, "exhigh", 320_000, true),
        Level(LOSSLESS, "无损", 999_000, false),
        Level(HIRES, "Hi-Res", 2_000_000, false),
        Level(JYEFFECT, "高清环绕声", 0, false),
        Level(SKY, "沉浸环绕声", 0, false),
        Level(JYMASTER, "高清母带", 0, false),
    )

    /** 默认档：exhigh（320k），与原版「极高」等价。 */
    const val DEFAULT_INDEX = 2

    /** 拿不到任何档位时的兜底：按 standard 请求。 */
    val FALLBACK: Level = LEVELS[0]

    fun byKey(key: String): Level = LEVELS.firstOrNull { it.key == key } ?: FALLBACK

    /**
     * 当前 API 已验证可以请求的音质。
     *
     * 只有前三档属于当前协议层允许请求的基础档位；无损、Hi-Res 和空间音频接口会
     * 降级或直接拒绝，因此不应继续出现在可选列表。MeTing/官方只返回直链而不提供
     * `level`，所以它们的菜单为空；播放页会明确提示当前 API 没有可验证音质。
     */
    fun availableLevels(providerKey: String = ApiProviders.AUTO): List<Level> =
        when (providerKey) {
            // AWUP 明确回报实际下发档位；自动模式优先走该接口。
            ApiProviders.AWUP, ApiProviders.AUTO -> LEVELS.filter { it.implemented }
            // 当前 vkeys 探测无可用回包；MeTing/官方只返回直链或重定向。
            ApiProviders.VKEYS, ApiProviders.METING, ApiProviders.OFFICIAL -> emptyList()
            else -> emptyList()
        }

    /** 用 live probe 的实际 served 集合替换静态能力表。 */
    fun availableLevels(providerKey: String, verifiedKeys: Set<String>): List<Level> =
        // 这里以 live probe 为准：如果某个 API 确实回报了 lossless/Hi-Res，
        // 即使它不在静态 AWUP 表中，也应允许用户选择；未探测到的档位仍不会出现。
        LEVELS.filter { it.key in verifiedKeys }

    fun indexOf(key: String): Int = LEVELS.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: DEFAULT_INDEX

    fun label(key: String): String = byKey(key).label

    /** 服务端实际下发档位的中文名；认不出就把原始 level 原样回给界面（便于排查）。 */
    fun servedLabel(served: String): String =
        if (served.isBlank()) "" else LEVELS.firstOrNull { it.key == served }?.label ?: served

    /** 所选档位是偏好；只有音源明确返回已知档位时，才能标成当前音质。 */
    fun playbackLabel(
        requested: String,
        served: String,
        hasTrack: Boolean,
        local: Boolean,
        loading: Boolean,
    ): String {
        val preferred = byKey(requested)
        if (!hasTrack) return "所选音质：${preferred.label}"
        if (local) return "当前音质：本地音频"
        val actual = LEVELS.firstOrNull { it.key == served }
            ?: return if (loading) "当前音质：确认中…" else "当前音质：音源未提供"
        val downgraded = LEVELS.indexOf(actual) < LEVELS.indexOf(preferred)
        return "当前音质：${actual.label}" + if (downgraded) "（所选${preferred.label}）" else ""
    }

    /** vkeys v2 的最大音质编号（官方点歌接口 quality 参数，1 到 9）。 */
    fun vkeysQuality(key: String): Int = when (key) {
        STANDARD -> 2 // 标准 128k
        HIGHER -> 3 // HQ 192k
        EXHIGH -> 4 // HQ 320k
        LOSSLESS -> 5 // SQ 无损
        HIRES -> 6 // Hi-Res
        JYEFFECT -> 7 // Spatial Audio
        SKY -> 8 // Surround Audio
        JYMASTER -> 9 // Master
        else -> 4
    }
}
