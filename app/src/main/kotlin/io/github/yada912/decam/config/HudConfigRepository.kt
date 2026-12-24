package io.github.yada912.decam.config

import android.content.Context
import android.util.AtomicFile
import io.github.yada912.decam.core.config.ConfigValidation
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** hud_config.json, with the same rules as card-scanner's ui_config.json: invalid input never replaces a valid file. */
class HudConfigRepository(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "hud_config.json"))
    private val _config = MutableStateFlow(load())
    val config: StateFlow<HudConfig> = _config.asStateFlow()

    private fun load(): HudConfig = runCatching { HudConfigCodec.decode(file.readFully().decodeToString()).config }.getOrNull() ?: HudConfig()

    fun update(transform: (HudConfig) -> HudConfig) {
        HudConfigCodec.validate(transform(_config.value)).config?.let(::save)
    }

    fun applyJson(raw: String): ConfigValidation = HudConfigCodec.decode(raw).also { it.config?.let(::save) }

    fun reset() = save(HudConfig())

    fun json(): String = HudConfigCodec.encode(_config.value)

    private fun save(config: HudConfig) {
        _config.value = config
        runCatching {
            val out = file.startWrite()
            out.write(HudConfigCodec.encode(config).encodeToByteArray())
            file.finishWrite(out)
        }
    }
}
