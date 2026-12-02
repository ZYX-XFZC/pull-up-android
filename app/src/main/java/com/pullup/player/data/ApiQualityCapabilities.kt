package com.pullup.player.data

import org.json.JSONObject
import kotlin.math.roundToInt

/** 一次 API 音质探测的可审计结果。没有 `served` 时绝不把请求档位当成实际档位。 */
data class ApiQualityObservation(
    val providerKey: String,
    val requested: String,
    val served: String = "",
    val playable: Boolean = false,
    /** 实测码率（kbps）；缺失时为 0，不能据此宣称达到门槛。 */
    val bitrateKbps: Int = 0,
    /** 只有响应明确是 FLAC/无损时才为 true。 */
    val lossless: Boolean = false,
)

enum class ApiEligibility {
    /** 已实测至少达到策略要求的 320K。 */
    VERIFIED,
    /** 有可播放结果，但最高实测码率低于 320K。 */
    BELOW_MINIMUM,
    /** 没有足够的可播放和码率证据。 */
    UNVERIFIED,
}

data class ApiCapabilitySummary(
    val providerKey: String,
    val eligibility: ApiEligibility,
    val highestBitrateKbps: Int,
    val losslessVerified: Boolean,
    val verifiedLevels: List<Quality.Level>,
    val preferredQuality: Quality.Level?,
    val reason: String,
)

object ApiQualityCapabilities {
    /** Pull Up 的正式音源门槛：匿名 128K 源不应进入正式 API 列表。 */
    const val MINIMUM_FORMAL_BITRATE_KBPS = 320

    /**
     * 从探测结果筛出真正被服务端确认的档位。响应成功但缺少 level 的
     * MeTing/官方直链会被排除，避免 UI 显示无法验证的音质。
     */
    fun verifiedLevels(
        providerKey: String,
        observations: List<ApiQualityObservation>,
    ): List<Quality.Level> {
        val served = observations
            .asSequence()
            .filter { it.providerKey == providerKey && it.playable }
            .map { it.served.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        return Quality.LEVELS.filter { it.key in served }
    }

    fun highestVerified(
        providerKey: String,
        observations: List<ApiQualityObservation>,
    ): Quality.Level? = verifiedLevels(providerKey, observations).lastOrNull()

    /**
     * 根据真实探测结果计算 API 是否能作为正式音源。仅有 URL 或文档中的
     * quality 名称不会通过；至少一次成功播放响应达到 320K 才算 VERIFIED。
     */
    fun summarize(
        providerKey: String,
        observations: List<ApiQualityObservation>,
        minimumBitrateKbps: Int = MINIMUM_FORMAL_BITRATE_KBPS,
    ): ApiCapabilitySummary {
        val samples = observations.filter { it.providerKey == providerKey && it.playable }
        val highestBitrate = samples.maxOfOrNull { it.bitrateKbps } ?: 0
        val levels = verifiedLevels(providerKey, observations)
        val hasLossless = samples.any { it.lossless || it.served == Quality.LOSSLESS || it.served == Quality.HIRES }
        val eligibility = when {
            highestBitrate >= minimumBitrateKbps || hasLossless -> ApiEligibility.VERIFIED
            samples.isNotEmpty() -> ApiEligibility.BELOW_MINIMUM
            else -> ApiEligibility.UNVERIFIED
        }
        val preferred = samples
            .filter { it.bitrateKbps > 0 || it.lossless }
            .maxWithOrNull(compareBy<ApiQualityObservation> { if (it.lossless) 1 else 0 }
                .thenBy { it.bitrateKbps })
            ?.let { observation ->
                when {
                    observation.lossless -> Quality.byKey(Quality.LOSSLESS)
                    observation.served.isNotBlank() -> Quality.byKey(observation.served)
                    else -> Quality.LEVELS
                        .filter { level -> level.bitrate in 1..(observation.bitrateKbps * 1000) }
                        .maxByOrNull { level -> level.bitrate }
                }
            }
        val reason = when (eligibility) {
            ApiEligibility.VERIFIED -> when {
                hasLossless && highestBitrate >= minimumBitrateKbps -> "已确认至少 320K，且有无损样本"
                hasLossless -> "已确认无损格式（响应未提供码率字段）"
                else -> "已确认最高 ${highestBitrate}K"
            }
            ApiEligibility.BELOW_MINIMUM -> "最高实测 ${highestBitrate}K，低于正式音源门槛 ${minimumBitrateKbps}K"
            ApiEligibility.UNVERIFIED -> "尚无带实际码率的可播放响应"
        }
        return ApiCapabilitySummary(
            providerKey = providerKey,
            eligibility = eligibility,
            highestBitrateKbps = highestBitrate,
            losslessVerified = hasLossless,
            verifiedLevels = levels,
            preferredQuality = preferred,
            reason = reason,
        )
    }

    fun isFormalSource(
        providerKey: String,
        observations: List<ApiQualityObservation>,
        minimumBitrateKbps: Int = MINIMUM_FORMAL_BITRATE_KBPS,
    ): Boolean = summarize(providerKey, observations, minimumBitrateKbps).eligibility == ApiEligibility.VERIFIED

    /** 按“FLAC 优先、否则最高码率”的策略选择首选请求档位。 */
    fun preferredQuality(
        providerKey: String,
        observations: List<ApiQualityObservation>,
    ): Quality.Level? = summarize(providerKey, observations).preferredQuality

    /** 解析 vkeys 的标准回包，供 live probe 与单测共用。 */
    fun parseVkeys(
        body: String,
        requested: String,
        providerKey: String = ApiProviders.VKEYS,
    ): ApiQualityObservation {
        return runCatching {
            val json = JSONObject(body)
            val data = json.optJSONObject("data")
            // In v2, `link` is the music.163.com song page, never the audio stream.
            val url = data?.optString("url", "").orEmpty()
            val playable = json.optInt("code", 0) == 200 && isHttpUrl(url)
            ApiQualityObservation(
                providerKey = providerKey,
                requested = requested,
                // Do not report a quality based on metadata unless an audio URL exists.
                served = if (playable) vkeysServedLevel(
                    data?.optString("quality", "").orEmpty(),
                    data?.optString("kbps", "").orEmpty(),
                ) else "",
                playable = playable,
                bitrateKbps = parseBitrateKbps(data?.optString("kbps", "").orEmpty()),
                lossless = data?.optString("quality", "")?.contains("无损") == true ||
                    data?.optString("quality", "")?.contains("Hi-Res", ignoreCase = true) == true,
            )
        }.getOrElse {
            ApiQualityObservation(providerKey, requested)
        }
    }

    /** AWUP `/song/url/v1` 的响应解析；用于客户端能力探测和回归测试。 */
    fun parseAwup(
        body: String,
        requested: String,
        providerKey: String = ApiProviders.AWUP,
    ): ApiQualityObservation = runCatching {
        val json = JSONObject(body)
        val data = when (val raw = json.opt("data")) {
            is org.json.JSONArray -> raw.optJSONObject(0)
            is JSONObject -> raw
            else -> null
        }
        val url = data?.optString("url", "").orEmpty()
        val served = data?.optString("level", "").orEmpty().lowercase()
        val br = data?.optInt("br", 0) ?: 0
        ApiQualityObservation(
            providerKey = providerKey,
            requested = requested,
            served = served,
            playable = json.optInt("code", 0) == 200 && isHttpUrl(url),
            bitrateKbps = if (br > 0) (br / 1000.0).roundToInt() else 0,
            lossless = served == Quality.LOSSLESS || served == Quality.HIRES ||
                data?.optString("type", "")?.contains("flac", ignoreCase = true) == true,
        )
    }.getOrElse { ApiQualityObservation(providerKey, requested) }

    /** Converts vkeys v2's human-readable quality/kbps fields to known app levels. */
    fun vkeysServedLevel(quality: String, kbps: String = ""): String {
        val label = quality.trim().lowercase()
            .replace(" ", "")
            .replace("（", "(")
            .replace("）", ")")
        when {
            "spatial" in label || "臻音" in label || "空间音频" in label -> return Quality.JYEFFECT
            "surround" in label || "沉浸环绕" in label || "环绕声" in label -> return Quality.SKY
            "master" in label || "母带" in label -> return Quality.JYMASTER
            "hi-res" in label || "hires" in label || "高解析度" in label -> return Quality.HIRES
            "lossless" in label || "无损" in label || "sq" in label -> return Quality.LOSSLESS
            Regex("(?:^|\\D)320(?:\\.\\d+)?k").containsMatchIn(label) -> return Quality.EXHIGH
            Regex("(?:^|\\D)192(?:\\.\\d+)?k").containsMatchIn(label) -> return Quality.HIGHER
            Regex("(?:^|\\D)128(?:\\.\\d+)?k").containsMatchIn(label) -> return Quality.STANDARD
        }

        // The docs expose kbps as a separate string. Only map exact supported tiers;
        // e.g. the 64k standard tier is not the app's 128k `standard` tier.
        val bitrate = Regex("\\d+(?:\\.\\d+)?")
            .find(kbps.lowercase())?.value?.toDoubleOrNull() ?: return ""
        return when (bitrate) {
            in 127.0..129.0 -> Quality.STANDARD
            in 191.0..193.0 -> Quality.HIGHER
            in 319.0..321.0 -> Quality.EXHIGH
            else -> ""
        }
    }

    private fun isHttpUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    private fun parseBitrateKbps(value: String): Int =
        Regex("\\d+(?:\\.\\d+)?").find(value)?.value?.toDoubleOrNull()?.roundToInt() ?: 0

    /** 302/纯文本直链没有服务端音质字段，明确记录为“可播但未验证”。 */
    fun unverifiedRedirect(providerKey: String, requested: String, playable: Boolean) =
        ApiQualityObservation(providerKey, requested, served = "", playable = playable)
}
