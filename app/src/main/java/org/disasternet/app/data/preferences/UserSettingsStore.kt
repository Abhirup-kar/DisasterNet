package org.disasternet.app.data.preferences

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.disasternet.app.domain.model.DutyCycleMode
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.ProtocolConstants

data class UserSettings(
    val alias: String = Build.MODEL?.take(ProtocolConstants.MAX_ALIAS_LENGTH)?.ifBlank { "Android Node" }
        ?: "Android Node",
    val languageTag: String = "en",
    val relayEnabled: Boolean = false,
    val emergencyMode: Boolean = false,
    val dutyCycleMode: DutyCycleMode = DutyCycleMode.BALANCED,
    val defaultLocationPrecision: LocationPrecision = LocationPrecision.COARSE_1KM,
    val gatewayEnabled: Boolean = false,
    val gatewayBaseUrl: String = "",
    val gatewayToken: String = "",
    val lastGatewayCursor: String = ""
)

class UserSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("disasternet_user_settings", Context.MODE_PRIVATE)
    private val defaultAlias = (Build.MODEL ?: "Android Node")
        .trim()
        .take(ProtocolConstants.MAX_ALIAS_LENGTH)
        .ifBlank { "Android Node" }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun load(): UserSettings {
        val duty = runCatching {
            DutyCycleMode.valueOf(prefs.getString(KEY_DUTY_CYCLE, DutyCycleMode.BALANCED.name)!!)
        }.getOrDefault(DutyCycleMode.BALANCED)
        val precision = runCatching {
            LocationPrecision.valueOf(
                prefs.getString(KEY_LOCATION_PRECISION, LocationPrecision.COARSE_1KM.name)!!
            )
        }.getOrDefault(LocationPrecision.COARSE_1KM)

        return UserSettings(
            alias = prefs.getString(KEY_ALIAS, defaultAlias)?.ifBlank { defaultAlias } ?: defaultAlias,
            languageTag = prefs.getString(KEY_LANGUAGE, "en") ?: "en",
            relayEnabled = prefs.getBoolean(KEY_RELAY_ENABLED, false),
            emergencyMode = prefs.getBoolean(KEY_EMERGENCY_MODE, false),
            dutyCycleMode = duty,
            defaultLocationPrecision = precision,
            gatewayEnabled = prefs.getBoolean(KEY_GATEWAY_ENABLED, false),
            gatewayBaseUrl = prefs.getString(KEY_GATEWAY_URL, "") ?: "",
            gatewayToken = prefs.getString(KEY_GATEWAY_TOKEN, "") ?: "",
            lastGatewayCursor = prefs.getString(KEY_GATEWAY_CURSOR, "") ?: ""
        )
    }

    private fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString(KEY_ALIAS, next.alias)
            .putString(KEY_LANGUAGE, next.languageTag)
            .putBoolean(KEY_RELAY_ENABLED, next.relayEnabled)
            .putBoolean(KEY_EMERGENCY_MODE, next.emergencyMode)
            .putString(KEY_DUTY_CYCLE, next.dutyCycleMode.name)
            .putString(KEY_LOCATION_PRECISION, next.defaultLocationPrecision.name)
            .putBoolean(KEY_GATEWAY_ENABLED, next.gatewayEnabled)
            .putString(KEY_GATEWAY_URL, next.gatewayBaseUrl)
            .putString(KEY_GATEWAY_TOKEN, next.gatewayToken)
            .putString(KEY_GATEWAY_CURSOR, next.lastGatewayCursor)
            .apply()
    }

    fun setAlias(alias: String) {
        val clean = alias.trim().take(ProtocolConstants.MAX_ALIAS_LENGTH).ifBlank { defaultAlias }
        update { it.copy(alias = clean) }
    }

    fun setLanguageTag(tag: String) = update { it.copy(languageTag = tag) }
    fun setRelayEnabled(enabled: Boolean) = update { it.copy(relayEnabled = enabled) }
    fun setEmergencyMode(enabled: Boolean) = update { it.copy(emergencyMode = enabled) }
    fun setDutyCycleMode(mode: DutyCycleMode) = update { it.copy(dutyCycleMode = mode) }
    fun setDefaultLocationPrecision(precision: LocationPrecision) =
        update { it.copy(defaultLocationPrecision = precision) }

    fun setGatewayConfig(enabled: Boolean, baseUrl: String, token: String) {
        update {
            it.copy(
                gatewayEnabled = enabled,
                gatewayBaseUrl = baseUrl.trim().trimEnd('/'),
                gatewayToken = token.trim()
            )
        }
    }

    fun setLastGatewayCursor(cursor: String) = update { it.copy(lastGatewayCursor = cursor) }

    companion object {
        private const val KEY_ALIAS = "alias"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_RELAY_ENABLED = "relay_enabled"
        private const val KEY_EMERGENCY_MODE = "emergency_mode"
        private const val KEY_DUTY_CYCLE = "duty_cycle"
        private const val KEY_LOCATION_PRECISION = "location_precision"
        private const val KEY_GATEWAY_ENABLED = "gateway_enabled"
        private const val KEY_GATEWAY_URL = "gateway_url"
        private const val KEY_GATEWAY_TOKEN = "gateway_token"
        private const val KEY_GATEWAY_CURSOR = "gateway_cursor"
    }
}
