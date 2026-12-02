package com.pullup.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences as DsPrefs
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import android.util.Base64

private val Context.prefsStore: DataStore<DsPrefs> by preferencesDataStore(name = "preferences")

class Preferences(context: Context) {

    companion object {
        private const val CODE_PREFIX = "PU1-"

        val KINDS = listOf("rhythm", "melody", "vocal")
        const val DEFAULT_WEIGHT = 50

        val MOTION_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.5f, 2.0f)

        const val THEME_SYSTEM = 0
        const val THEME_DARK = 1
        const val THEME_LIGHT = 2
        val THEME_MODE_LABELS = listOf("跟随系统", "深色", "浅色")

        const val PALETTE_VIOLET = 0
        const val PALETTE_BLUE = 1
        const val PALETTE_GREEN = 2
        const val PALETTE_ROSE = 3
        const val PALETTE_AMBER = 4
        val COLOR_PALETTES = listOf("薰衣草紫", "海湾蓝", "森林绿", "玫瑰粉", "琥珀橙")

        val SOURCE_LEVELS = listOf(
            "网易云" to "netease",
            "QQ 音乐" to "tencent",
        )
        const val DEFAULT_SOURCE = 0

        /** 在线曲库切换只暴露当前产品支持的两个平台；旧 SOURCE_LEVELS 继续保留用于兼容身份码。 */
        val ONLINE_PLATFORM_LEVELS = listOf(
            "网易云音乐源" to "netease",
            "QQ 音乐源" to "tencent",
        )

        /** 播放地址 API。旧版的 source 仍保留给 Meting server 选择。 */
        val API_LEVELS: List<ApiProvider> = ApiProviders.ALL
        const val DEFAULT_API = 0

        val QUALITY_LEVELS: List<Pair<String, Int>> = Quality.LEVELS.map { it.label to it.bitrate }
        const val DEFAULT_QUALITY = Quality.DEFAULT_INDEX

        val LANGUAGE_CODES = listOf("zh", "en", "ja", "ko")
        val LANGUAGE_LABELS = mapOf("zh" to "华语", "en" to "欧美", "ja" to "日语", "ko" to "韩语")

        const val MAX_TAGS = 12
        const val MAX_TAG_LENGTH = 16

        val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

        val SLEEP_STEPS = listOf(0, 15, 30, 60, 90)

        private val LEGACY_BITRATES = listOf(128_000, 192_000, 320_000)

        private val KEY_WEIGHTS = stringPreferencesKey("taste_weights")
        private val KEY_MOTION = floatPreferencesKey("motion_scale")
        private val KEY_SOURCE = intPreferencesKey("audio_source")
        private val KEY_ONLINE_PLATFORM = stringPreferencesKey("online_platform")
        private val KEY_API_PROVIDER = stringPreferencesKey("audio_api_provider")
        private val KEY_BITRATE_INDEX = intPreferencesKey("audio_bitrate_index")
        private val KEY_LEGACY_QUALITY = intPreferencesKey("audio_quality")
        private val KEY_SPEED = floatPreferencesKey("audio_speed")
        private val KEY_PANEL_STYLE = intPreferencesKey("look_panel_style")
        private val KEY_DARK_MODE = booleanPreferencesKey("look_dark_mode")
        private val KEY_THEME_MODE = intPreferencesKey("look_theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("look_dynamic_color")
        private val KEY_COLOR_PALETTE = intPreferencesKey("look_color_palette")
        private val KEY_REDUCE_MOTION = booleanPreferencesKey("look_reduce_motion")
        private val KEY_BOOT_ANIM = booleanPreferencesKey("look_boot_animation")
        private val KEY_TAGS = stringPreferencesKey("taste_tags")
        private val KEY_LANGUAGES = stringPreferencesKey("taste_languages")
        private val KEY_NIGHT_MODE = booleanPreferencesKey("play_night_mode")
        private val KEY_LAST_VOLUME = floatPreferencesKey("play_volume")

        // ★ 新增：播放模式 / 随机 / 重复次数
        private val KEY_PLAY_MODE = intPreferencesKey("play_mode")
        private val KEY_SHUFFLE = booleanPreferencesKey("play_shuffle")
        private val KEY_REPEAT_COUNT = intPreferencesKey("play_repeat_count")
    }

    private val store = context.applicationContext.prefsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val changed: Flow<Unit> = store.data.map { }

    private var weights = KINDS.associateWith { DEFAULT_WEIGHT }.toMutableMap()
    private var motionScale = 1.0f
    private var sourceIndex = DEFAULT_SOURCE
    private var onlinePlatformKeyValue = ONLINE_PLATFORM_LEVELS.first().second
    private var apiProviderKeyValue = ApiProviders.ALL[DEFAULT_API].key
    private var bitrateIndex = DEFAULT_QUALITY
    private var speed = 1.0f
    private var darkModeValue = true
    private var themeModeValue = THEME_SYSTEM
    private var dynamicColorValue = true
    private var colorPaletteValue = PALETTE_VIOLET
    private var reduceMotionValue = false
    private var bootAnimationValue = true
    private var tagsValue = mutableListOf<String>()
    private var languagesValue = LANGUAGE_CODES.associateWith { true }.toMutableMap()
    private var nightModeValue = false
    private var volumeValue = 1.0f

    // ★ 新增：播放模式 / 随机 / 重复次数
    private var playModeValue = 0
    private var shuffleValue = false
    private var repeatCountValue = 1

    init {
        runCatching { runBlocking { loadFromDisk() } }
    }

    private suspend fun loadFromDisk() {
        val p = store.data.first()
        weights = parseWeights(p[KEY_WEIGHTS])
        motionScale = (p[KEY_MOTION] ?: 1.0f).coerceIn(0.25f, 3.0f)
        sourceIndex = (p[KEY_SOURCE] ?: DEFAULT_SOURCE).coerceIn(0, SOURCE_LEVELS.lastIndex)
        onlinePlatformKeyValue = normalizeOnlinePlatform(
            p[KEY_ONLINE_PLATFORM]
                ?: SOURCE_LEVELS.getOrNull(sourceIndex)?.second,
        )
        apiProviderKeyValue = ApiProviders.byKey(p[KEY_API_PROVIDER] ?: ApiProviders.AUTO).key
        val legacy = p[KEY_LEGACY_QUALITY]
        bitrateIndex = if (legacy != null && p[KEY_BITRATE_INDEX] == null) {
            val v = LEGACY_BITRATES[legacy.coerceIn(0, LEGACY_BITRATES.lastIndex)]
            bitrateIndexFor(v)
        } else {
            (p[KEY_BITRATE_INDEX] ?: DEFAULT_QUALITY).coerceIn(0, QUALITY_LEVELS.lastIndex)
        }.let(::normalizeBitrateIndex)
        speed = (p[KEY_SPEED] ?: 1.0f).coerceIn(0.25f, 3.0f)
        darkModeValue = p[KEY_DARK_MODE] ?: true
        themeModeValue = p[KEY_THEME_MODE] ?: if (p[KEY_DARK_MODE] != null) {
            if (darkModeValue) THEME_DARK else THEME_LIGHT
        } else {
            THEME_SYSTEM
        }
        dynamicColorValue = p[KEY_DYNAMIC_COLOR] ?: true
        colorPaletteValue = (p[KEY_COLOR_PALETTE] ?: PALETTE_VIOLET).coerceIn(COLOR_PALETTES.indices)
        reduceMotionValue = p[KEY_REDUCE_MOTION] ?: false
        bootAnimationValue = p[KEY_BOOT_ANIM] ?: true
        tagsValue = parseTags(p[KEY_TAGS]).toMutableList()
        languagesValue = parseLanguages(p[KEY_LANGUAGES]).toMutableMap()
        nightModeValue = p[KEY_NIGHT_MODE] ?: false
        volumeValue = (p[KEY_LAST_VOLUME] ?: 1.0f).coerceIn(0f, 1f)

        // ★ 新增：恢复播放设置
        playModeValue = (p[KEY_PLAY_MODE] ?: 0).coerceIn(0, 2)
        shuffleValue = p[KEY_SHUFFLE] ?: false
        repeatCountValue = (p[KEY_REPEAT_COUNT] ?: 1).coerceIn(1, 99)
    }

    private fun parseWeights(raw: String?): MutableMap<String, Int> {
        val out = KINDS.associateWith { DEFAULT_WEIGHT }.toMutableMap()
        if (raw.isNullOrBlank()) return out
        runCatching {
            val o = JSONObject(raw)
            KINDS.forEach { k -> if (o.has(k)) out[k] = o.optInt(k, DEFAULT_WEIGHT).coerceIn(0, 100) }
        }
        return out
    }

    private fun parseTags(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList()).take(MAX_TAGS)
    }

    private fun parseLanguages(raw: String?): Map<String, Boolean> {
        val out = LANGUAGE_CODES.associateWith { true }.toMutableMap()
        if (raw.isNullOrBlank()) return out
        runCatching {
            val o = JSONObject(raw)
            LANGUAGE_CODES.forEach { c -> if (o.has(c)) out[c] = o.optBoolean(c, true) }
        }
        return out
    }

    private class Write(val key: DsPrefs.Key<*>, val value: Any?)

    private fun w(key: DsPrefs.Key<*>, value: Any?) = Write(key, value)

    private fun save(vararg writes: Write) {
        scope.launch {
            store.edit { p ->
                writes.forEach { item ->
                    val k = item.key
                    val v = item.value
                    @Suppress("UNCHECKED_CAST")
                    when (v) {
                        null -> p.remove(k)
                        is String -> p[k as DsPrefs.Key<String>] = v
                        is Int -> p[k as DsPrefs.Key<Int>] = v
                        is Float -> p[k as DsPrefs.Key<Float>] = v
                        is Boolean -> p[k as DsPrefs.Key<Boolean>] = v
                    }
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // 口味权重
    // -----------------------------------------------------------------------

    fun weights(): Map<String, Int> = weights.toMap()
    fun weight(kind: String): Int = weights[kind] ?: DEFAULT_WEIGHT
    fun setWeight(kind: String, value: Int) {
        if (!weights.containsKey(kind)) return
        val clamped = value.coerceIn(0, 100)
        if (weights[kind] == clamped) return
        weights[kind] = clamped
        save(w(KEY_WEIGHTS, JSONObject(weights as Map<*, *>).toString()))
    }

    /** 一次写入一组权重，供快捷口味方案使用。 */
    fun setWeights(values: Map<String, Int>) {
        val next = KINDS.associateWith { kind ->
            (values[kind] ?: DEFAULT_WEIGHT).coerceIn(0, 100)
        }.toMutableMap()
        if (next == weights) return
        weights = next
        save(w(KEY_WEIGHTS, JSONObject(weights as Map<*, *>).toString()))
    }

    /** 只恢复口味权重，保留标签、语种以及其它播放/外观设置。 */
    fun resetTasteWeights() {
        setWeights(KINDS.associateWith { DEFAULT_WEIGHT })
    }

    // -----------------------------------------------------------------------
    // 音源 / 音质 / 倍速
    // -----------------------------------------------------------------------

    fun sourceIndex(): Int = sourceIndex.coerceIn(0, SOURCE_LEVELS.lastIndex)
    fun sourceLabel(): String = SOURCE_LEVELS[sourceIndex()].first
    fun sourceServer(): String = SOURCE_LEVELS[sourceIndex()].second

    /** 通过稳定的平台 key 设置在线曲库，供设置页和导入配置使用。 */
    fun setSourceServer(server: String) {
        val next = SOURCE_LEVELS.indexOfFirst { it.second == MusicPlatforms.normalize(server) }
            .takeIf { it >= 0 } ?: DEFAULT_SOURCE
        if (next == sourceIndex()) return
        sourceIndex = next
        save(w(KEY_SOURCE, sourceIndex))
    }

    fun setSourceIndex(index: Int) {
        val safe = index.coerceIn(0, SOURCE_LEVELS.lastIndex)
        if (safe == sourceIndex()) return
        sourceIndex = safe
        save(w(KEY_SOURCE, sourceIndex))
    }

    fun cycleSource() {
        sourceIndex = (sourceIndex + 1) % SOURCE_LEVELS.size
        SOURCE_LEVELS.getOrNull(sourceIndex)?.second?.let { server ->
            if (ONLINE_PLATFORM_LEVELS.any { it.second == server }) onlinePlatformKeyValue = server
        }
        save(w(KEY_SOURCE, sourceIndex))
        save(w(KEY_ONLINE_PLATFORM, onlinePlatformKeyValue))
    }

    /** 全局在线曲库选择。仅网易云和 QQ 音乐会出现在设置界面。 */
    fun onlinePlatformKey(): String = normalizeOnlinePlatform(onlinePlatformKeyValue)
    fun onlinePlatformLabel(): String = ONLINE_PLATFORM_LEVELS.first { it.second == onlinePlatformKey() }.first

    fun setOnlinePlatform(key: String) {
        val next = normalizeOnlinePlatform(key)
        if (next == onlinePlatformKeyValue) return
        onlinePlatformKeyValue = next
        // Keep the legacy Meting server selector in sync until all providers use the new key.
        sourceIndex = SOURCE_LEVELS.indexOfFirst { it.second == next }.takeIf { it >= 0 } ?: DEFAULT_SOURCE
        save(w(KEY_ONLINE_PLATFORM, next))
        save(w(KEY_SOURCE, sourceIndex))
    }

    fun cycleOnlinePlatform() {
        val current = ONLINE_PLATFORM_LEVELS.indexOfFirst { it.second == onlinePlatformKey() }.coerceAtLeast(0)
        setOnlinePlatform(ONLINE_PLATFORM_LEVELS[(current + 1) % ONLINE_PLATFORM_LEVELS.size].second)
    }

    private fun normalizeOnlinePlatform(key: String?): String =
        ONLINE_PLATFORM_LEVELS.firstOrNull { it.second == key }?.second ?: ONLINE_PLATFORM_LEVELS.first().second

    /** 当前播放地址 API。与旧的 sourceServer 相互独立。 */
    fun apiProviderKey(): String = ApiProviders.byKey(apiProviderKeyValue).key
    fun apiProviderIndex(): Int = ApiProviders.indexOf(apiProviderKey())
    fun apiProviderLabel(): String = ApiProviders.byKey(apiProviderKey()).label
    fun apiProviderDescription(): String = ApiProviders.byKey(apiProviderKey()).description

    fun setApiProvider(key: String) {
        val next = ApiProviders.byKey(key).key
        if (next == apiProviderKeyValue) return
        apiProviderKeyValue = next
        save(w(KEY_API_PROVIDER, next))
    }

    fun setApiProviderIndex(index: Int) {
        val safe = index.coerceIn(0, API_LEVELS.lastIndex)
        setApiProvider(API_LEVELS[safe].key)
    }

    fun cycleApiProvider() {
        setApiProviderIndex((apiProviderIndex() + 1) % API_LEVELS.size)
    }

    /** 旧身份码可能保存过无损/母带索引；读取时迁移到当前仍可请求的最高基础档。 */
    fun bitrateIndex(): Int = normalizeBitrateIndex(bitrateIndex)
    fun qualityKey(): String = Quality.LEVELS[bitrateIndex()].key

    fun bitrateLabel(): String {
        val level = Quality.LEVELS[bitrateIndex()]
        return if (level.implemented) level.label else "${level.label}（未实现）"
    }

    fun bitrate(): Int = Quality.LEVELS[bitrateIndex()].bitrate

    fun setBitrateIndex(index: Int) {
        val next = normalizeBitrateIndex(index)
        if (next == bitrateIndex) return
        bitrateIndex = next
        save(w(KEY_BITRATE_INDEX, next))
    }

    fun cycleBitrate() {
        val supported = Quality.LEVELS.indices.filter { Quality.LEVELS[it].implemented }
        val current = supported.indexOf(bitrateIndex()).coerceAtLeast(0)
        setBitrateIndex(supported[(current + 1) % supported.size])
    }

    private fun normalizeBitrateIndex(index: Int): Int {
        val safe = index.coerceIn(0, Quality.LEVELS.lastIndex)
        return if (Quality.LEVELS[safe].implemented) safe else Quality.DEFAULT_INDEX
    }

    fun bitrateIndexFor(bitrate: Int): Int {
        var best = 0
        Quality.LEVELS.forEachIndexed { i, q -> if (q.bitrate in 1..bitrate) best = i }
        return best
    }

    fun speed(): Float = speed
    fun setSpeed(value: Float) {
        val v = value.coerceIn(0.5f, 2.0f)
        if (v == speed) return
        speed = v
        save(w(KEY_SPEED, v))
    }

    // -----------------------------------------------------------------------
    // ★ 新增：播放模式 / 随机 / 重复次数
    // -----------------------------------------------------------------------

    /** 播放模式：0=列表循环，1=单曲循环，2=单次（播完即停）。 */
    fun playMode(): Int = playModeValue
    fun setPlayMode(value: Int) {
        val v = value.coerceIn(0, 2)
        if (v == playModeValue) return
        playModeValue = v
        save(w(KEY_PLAY_MODE, v))
    }

    fun shuffle(): Boolean = shuffleValue
    fun setShuffle(enabled: Boolean) {
        if (enabled == shuffleValue) return
        shuffleValue = enabled
        save(w(KEY_SHUFFLE, enabled))
    }

    fun repeatCount(): Int = repeatCountValue
    fun setRepeatCount(value: Int) {
        val v = value.coerceIn(1, 99)
        if (v == repeatCountValue) return
        repeatCountValue = v
        save(w(KEY_REPEAT_COUNT, v))
    }

    // -----------------------------------------------------------------------
    // 动效 / 外观
    // -----------------------------------------------------------------------

    fun motionScale(): Float = motionScale
    fun setMotionScale(value: Float) {
        val v = value.coerceIn(0.25f, 3.0f)
        if (v == motionScale) return
        motionScale = v
        save(w(KEY_MOTION, v))
    }

    fun cycleMotionScale() {
        val i = MOTION_STEPS.indexOfFirst { it >= motionScale - 0.001f }
        val next = MOTION_STEPS[(if (i < 0) 2 else i + 1) % MOTION_STEPS.size]
        setMotionScale(next)
    }

    /** Legacy compatibility helper; system mode returns the historical dark default. */
    fun darkMode(): Boolean = themeModeValue != THEME_LIGHT
    fun setDarkMode(enabled: Boolean) {
        setThemeMode(if (enabled) THEME_DARK else THEME_LIGHT)
    }
    fun toggleDarkMode() = setDarkMode(!darkMode())
    fun darkModeLabel(): String = when (themeModeValue) {
        THEME_SYSTEM -> "跟随系统"
        THEME_DARK -> "深色"
        else -> "浅色"
    }

    fun themeMode(): Int = themeModeValue
    fun themeModeLabel(): String = THEME_MODE_LABELS[themeModeValue.coerceIn(THEME_MODE_LABELS.indices)]
    fun setThemeMode(value: Int) {
        val next = value.coerceIn(THEME_SYSTEM, THEME_LIGHT)
        if (next == themeModeValue) return
        themeModeValue = next
        darkModeValue = next != THEME_LIGHT
        save(w(KEY_THEME_MODE, next), w(KEY_DARK_MODE, darkModeValue))
    }

    fun dynamicColor(): Boolean = dynamicColorValue
    fun setDynamicColor(enabled: Boolean) {
        if (enabled == dynamicColorValue) return
        dynamicColorValue = enabled
        save(w(KEY_DYNAMIC_COLOR, enabled))
    }

    fun colorPalette(): Int = colorPaletteValue
    fun colorPaletteName(): String = COLOR_PALETTES[colorPaletteValue.coerceIn(COLOR_PALETTES.indices)]
    fun setColorPalette(value: Int) {
        val next = value.coerceIn(COLOR_PALETTES.indices)
        if (next == colorPaletteValue) return
        colorPaletteValue = next
        save(w(KEY_COLOR_PALETTE, next))
    }

    fun reduceMotion(): Boolean = reduceMotionValue
    fun setReduceMotion(enabled: Boolean) {
        if (enabled == reduceMotionValue) return
        reduceMotionValue = enabled
        save(w(KEY_REDUCE_MOTION, enabled))
    }

    fun bootAnimation(): Boolean = bootAnimationValue
    fun setBootAnimation(enabled: Boolean) {
        if (enabled == bootAnimationValue) return
        bootAnimationValue = enabled
        save(w(KEY_BOOT_ANIM, enabled))
    }
    fun cycleBootAnimation() = setBootAnimation(!bootAnimationValue)
    fun bootAnimationLabel(): String = if (bootAnimationValue) "开" else "关"

    // -----------------------------------------------------------------------
    // 口味标签 / 语种
    // -----------------------------------------------------------------------

    fun tags(): List<String> = tagsValue.toList()

    fun addTag(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return "标签不能为空"
        if (t.length > MAX_TAG_LENGTH) return "标签最多 $MAX_TAG_LENGTH 个字"
        if (tagsValue.size >= MAX_TAGS) return "最多 $MAX_TAGS 个标签"
        if (tagsValue.any { it.equals(t, ignoreCase = true) }) return "已经有这个标签了"
        tagsValue.add(t)
        save(w(KEY_TAGS, JSONArray(tagsValue).toString()))
        return ""
    }

    fun removeTag(text: String) {
        val i = tagsValue.indexOfFirst { it.equals(text, ignoreCase = true) }
        if (i < 0) return
        tagsValue.removeAt(i)
        save(w(KEY_TAGS, JSONArray(tagsValue).toString()))
    }

    fun languageEnabled(code: String): Boolean = languagesValue[code] ?: true
    fun setLanguageEnabled(code: String, enabled: Boolean) {
        if (!languagesValue.containsKey(code)) return
        if (languagesValue[code] == enabled) return
        languagesValue[code] = enabled
        save(w(KEY_LANGUAGES, JSONObject(languagesValue as Map<*, *>).toString()))
    }
    fun languages(): Map<String, Boolean> = languagesValue.toMap()
    fun selectedLanguageCount(): Int = languagesValue.count { it.value }

    fun nightMode(): Boolean = nightModeValue
    fun setNightMode(enabled: Boolean) {
        if (enabled == nightModeValue) return
        nightModeValue = enabled
        save(w(KEY_NIGHT_MODE, enabled))
    }

    fun volume(): Float = volumeValue
    fun setVolume(value: Float) {
        val v = value.coerceIn(0f, 1f)
        volumeValue = v
        save(w(KEY_LAST_VOLUME, v))
    }

    // -----------------------------------------------------------------------
    // 重置 / 身份码
    // -----------------------------------------------------------------------

    fun reset() {
        weights = KINDS.associateWith { DEFAULT_WEIGHT }.toMutableMap()
        motionScale = 1.0f
        sourceIndex = DEFAULT_SOURCE
        onlinePlatformKeyValue = ONLINE_PLATFORM_LEVELS.first().second
        apiProviderKeyValue = ApiProviders.ALL[DEFAULT_API].key
        bitrateIndex = DEFAULT_QUALITY
        speed = 1.0f
        darkModeValue = true
        themeModeValue = THEME_SYSTEM
        dynamicColorValue = true
        colorPaletteValue = PALETTE_VIOLET
        reduceMotionValue = false
        bootAnimationValue = true
        tagsValue.clear()
        languagesValue = LANGUAGE_CODES.associateWith { true }.toMutableMap()
        nightModeValue = false
        volumeValue = 1.0f
        // ★ 新增：播放模式重置
        playModeValue = 0
        shuffleValue = false
        repeatCountValue = 1
        scope.launch {
            store.edit { p ->
                p.remove(KEY_WEIGHTS); p.remove(KEY_MOTION); p.remove(KEY_SOURCE); p.remove(KEY_ONLINE_PLATFORM); p.remove(KEY_API_PROVIDER)
                p.remove(KEY_BITRATE_INDEX); p.remove(KEY_LEGACY_QUALITY); p.remove(KEY_SPEED)
                p.remove(KEY_PANEL_STYLE); p.remove(KEY_DARK_MODE); p.remove(KEY_BOOT_ANIM)
                p.remove(KEY_THEME_MODE); p.remove(KEY_DYNAMIC_COLOR); p.remove(KEY_COLOR_PALETTE); p.remove(KEY_REDUCE_MOTION)
                p.remove(KEY_TAGS); p.remove(KEY_LANGUAGES)
                p.remove(KEY_NIGHT_MODE); p.remove(KEY_LAST_VOLUME)
                p.remove(KEY_PLAY_MODE); p.remove(KEY_SHUFFLE); p.remove(KEY_REPEAT_COUNT)
            }
        }
    }

    fun exportCode(): String {
        val o = JSONObject()
        o.put("v", 1)
        o.put("weights", JSONObject(weights as Map<*, *>))
        o.put("motion", motionScale.toDouble())
        o.put("source", sourceIndex)
        o.put("platform", onlinePlatformKey())
        o.put("api", apiProviderKey())
        o.put("bitrate", bitrateIndex)
        o.put("speed", speed.toDouble())
        o.put("dark", darkModeValue)
        o.put("themeMode", themeModeValue)
        o.put("dynamicColor", dynamicColorValue)
        o.put("palette", colorPaletteValue)
        o.put("reduceMotion", reduceMotionValue)
        o.put("tags", JSONArray(tagsValue))
        o.put("langs", JSONObject(languagesValue as Map<*, *>))
        // ★ 新增：播放设置
        o.put("playMode", playModeValue)
        o.put("shuffle", shuffleValue)
        o.put("repeatCount", repeatCountValue)
        val b64 = Base64.encodeToString(o.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return CODE_PREFIX + b64
    }

    fun importCode(code: String): String {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return "身份码是空的"
        val body = if (trimmed.startsWith(CODE_PREFIX)) trimmed.substring(CODE_PREFIX.length) else trimmed
        if (body.length < 8 || !body.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }) {
            return "身份码格式不对（只应包含字母、数字与 +/=-）"
        }
        return runCatching {
            val json = String(Base64.decode(body, Base64.DEFAULT), Charsets.UTF_8)
            val parsed: Any = JSONTokener(json).nextValue()
            if (parsed !is JSONObject) return "身份码内容不是偏好数据"
            val o = parsed
            if (o.optInt("v", 0) != 1) return "身份码版本不支持（需要 v1）"
            val incoming = o.opt("weights")
            if (incoming != null && incoming !is JSONObject) return "身份码里没有偏好数据"
            o.optJSONObject("weights")?.let { w ->
                KINDS.forEach { k -> if (w.has(k)) weights[k] = w.optInt(k, DEFAULT_WEIGHT).coerceIn(0, 100) }
            }
            motionScale = o.optDouble("motion", 1.0).toFloat().coerceIn(0.25f, 3.0f)
            sourceIndex = o.optInt("source", DEFAULT_SOURCE).coerceIn(0, SOURCE_LEVELS.lastIndex)
            onlinePlatformKeyValue = normalizeOnlinePlatform(
                o.optString("platform", SOURCE_LEVELS.getOrNull(sourceIndex)?.second ?: ONLINE_PLATFORM_LEVELS.first().second),
            )
            apiProviderKeyValue = ApiProviders.byKey(o.optString("api", ApiProviders.AUTO)).key
            bitrateIndex = o.optInt("bitrate", DEFAULT_QUALITY).coerceIn(0, QUALITY_LEVELS.lastIndex)
            speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 3.0f)
            darkModeValue = o.optBoolean("dark", true)
            themeModeValue = if (o.has("themeMode")) {
                o.optInt("themeMode", THEME_SYSTEM).coerceIn(THEME_SYSTEM, THEME_LIGHT)
            } else if (o.has("dark")) {
                if (darkModeValue) THEME_DARK else THEME_LIGHT
            } else {
                THEME_SYSTEM
            }
            darkModeValue = themeModeValue != THEME_LIGHT
            dynamicColorValue = o.optBoolean("dynamicColor", true)
            colorPaletteValue = o.optInt("palette", PALETTE_VIOLET).coerceIn(COLOR_PALETTES.indices)
            reduceMotionValue = o.optBoolean("reduceMotion", false)
            tagsValue = parseTags(o.optJSONArray("tags")?.toString()).toMutableList()
            languagesValue = parseLanguages(o.optJSONObject("langs")?.toString()).toMutableMap()
            // ★ 新增：导入播放设置（旧身份码没有这几个字段时回退到默认，不报错）
            playModeValue = o.optInt("playMode", 0).coerceIn(0, 2)
            shuffleValue = o.optBoolean("shuffle", false)
            repeatCountValue = o.optInt("repeatCount", 1).coerceIn(1, 99)
            save(
                w(KEY_WEIGHTS, JSONObject(weights as Map<*, *>).toString()),
                w(KEY_MOTION, motionScale),
                w(KEY_SOURCE, sourceIndex),
                w(KEY_ONLINE_PLATFORM, onlinePlatformKey()),
                w(KEY_API_PROVIDER, apiProviderKey()),
                w(KEY_BITRATE_INDEX, bitrateIndex),
                w(KEY_SPEED, speed),
                w(KEY_DARK_MODE, darkModeValue),
                w(KEY_THEME_MODE, themeModeValue),
                w(KEY_DYNAMIC_COLOR, dynamicColorValue),
                w(KEY_COLOR_PALETTE, colorPaletteValue),
                w(KEY_REDUCE_MOTION, reduceMotionValue),
                w(KEY_TAGS, JSONArray(tagsValue).toString()),
                w(KEY_LANGUAGES, JSONObject(languagesValue as Map<*, *>).toString()),
                w(KEY_PLAY_MODE, playModeValue),
                w(KEY_SHUFFLE, shuffleValue),
                w(KEY_REPEAT_COUNT, repeatCountValue),
            )
            ""
        }.getOrElse { "身份码解析失败，检查是否复制完整" }
    }
}
