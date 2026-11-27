package org.disasternet.app.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.disasternet.app.domain.model.Clock
import org.disasternet.app.domain.model.LocationPayload
import org.disasternet.app.domain.model.LocationPrecision
import org.disasternet.app.domain.model.ProtocolConstants
import org.disasternet.app.domain.model.SystemClock
import org.disasternet.app.domain.routing.RoutingPolicy
import org.disasternet.app.transport.PermissionHelper

sealed class LocationFixState {
    data object Idle : LocationFixState()
    data object Acquiring : LocationFixState()
    data object PermissionRequired : LocationFixState()
    data class Unavailable(val reason: String) : LocationFixState()
    data class Ready(val payload: LocationPayload, val ageMs: Long) : LocationFixState()
}

/**
 * Consent-only location provider backed directly by GNSS / device LocationManager so fixes work
 * completely offline without Play Services network dependency or continuous background tracking.
 */
class ConsentLocationProvider(
    private val context: Context,
    private val clock: Clock = SystemClock
) {
    private val _state = MutableStateFlow<LocationFixState>(LocationFixState.Idle)
    val state: StateFlow<LocationFixState> = _state.asStateFlow()

    private var activeCancellation: CancellationSignal? = null

    fun clearFix() {
        activeCancellation?.cancel()
        activeCancellation = null
        _state.value = LocationFixState.Idle
    }

    @SuppressLint("MissingPermission")
    fun requestSingleFix(precision: LocationPrecision) {
        if (precision == LocationPrecision.OFF) {
            clearFix()
            return
        }
        if (!PermissionHelper.hasAnyLocationPermission(context)) {
            _state.value = LocationFixState.PermissionRequired
            return
        }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            _state.value = LocationFixState.Unavailable("Location service unavailable")
            return
        }

        val lastKnown = bestLastKnownLocation(manager)
        if (lastKnown != null) {
            val ageMs = (clock.nowMillis() - lastKnown.time).coerceAtLeast(0L)
            if (ageMs <= ProtocolConstants.STALE_LOCATION_AGE_MS) {
                _state.value = LocationFixState.Ready(
                    payload = toPayload(lastKnown, precision, clock.nowMillis()),
                    ageMs = ageMs
                )
                return
            }
        }

        val provider = selectProvider(manager)
        if (provider == null) {
            if (lastKnown != null) {
                val ageMs = (clock.nowMillis() - lastKnown.time).coerceAtLeast(0L)
                _state.value = LocationFixState.Ready(
                    payload = toPayload(lastKnown, precision, clock.nowMillis()),
                    ageMs = ageMs
                )
            } else {
                _state.value = LocationFixState.Unavailable(
                    "GNSS/Location provider disabled or no satellite fix available offline."
                )
            }
            return
        }

        _state.value = LocationFixState.Acquiring
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cancelSignal = CancellationSignal()
            activeCancellation = cancelSignal
            manager.getCurrentLocation(
                provider,
                cancelSignal,
                context.mainExecutor
            ) { location ->
                activeCancellation = null
                if (location != null) {
                    val now = clock.nowMillis()
                    _state.value = LocationFixState.Ready(
                        payload = toPayload(location, precision, now),
                        ageMs = (now - location.time).coerceAtLeast(0L)
                    )
                } else if (lastKnown != null) {
                    val now = clock.nowMillis()
                    _state.value = LocationFixState.Ready(
                        payload = toPayload(lastKnown, precision, now),
                        ageMs = (now - lastKnown.time).coerceAtLeast(0L)
                    )
                } else {
                    _state.value = LocationFixState.Unavailable("Timed out waiting for GNSS fix offline.")
                }
            }
        } else {
            @Suppress("DEPRECATION")
            manager.requestSingleUpdate(
                provider,
                object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val now = clock.nowMillis()
                        _state.value = LocationFixState.Ready(
                            payload = toPayload(location, precision, now),
                            ageMs = (now - location.time).coerceAtLeast(0L)
                        )
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderDisabled(provider: String) {
                        _state.value = LocationFixState.Unavailable("Location provider disabled.")
                    }
                },
                Looper.getMainLooper()
            )
        }
    }

    fun formatWithPrecision(payload: LocationPayload, precision: LocationPrecision): LocationPayload? {
        return when (precision) {
            LocationPrecision.OFF -> null
            LocationPrecision.COARSE_1KM -> payload.copy(
                lat = RoutingPolicy.roundCoordinateCoarse(payload.lat),
                lon = RoutingPolicy.roundCoordinateCoarse(payload.lon),
                rounded = true
            )
            LocationPrecision.EXACT -> payload
        }
    }

    private fun toPayload(location: Location, precision: LocationPrecision, nowMs: Long): LocationPayload {
        val rounded = precision == LocationPrecision.COARSE_1KM
        val lat = if (rounded) RoutingPolicy.roundCoordinateCoarse(location.latitude) else location.latitude
        val lon = if (rounded) RoutingPolicy.roundCoordinateCoarse(location.longitude) else location.longitude
        val age = (nowMs - location.time).coerceAtLeast(0L)
        return LocationPayload(
            lat = lat,
            lon = lon,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else -1f,
            capturedAt = location.time,
            rounded = rounded,
            stale = age > ProtocolConstants.STALE_LOCATION_AGE_MS
        )
    }

    @SuppressLint("MissingPermission")
    private fun bestLastKnownLocation(manager: LocationManager): Location? {
        val providers = manager.getProviders(true)
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { manager.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }

    private fun selectProvider(manager: LocationManager): String? = when {
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        else -> null
    }
}
