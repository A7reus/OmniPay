package com.jumergeconflict.omnipay.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Roughly where the phone is, for sorting agents by distance. It is only used on the phone and never sent anywhere. */
data class Spot(val lat: Double, val lng: Double)

interface Whereabouts {
    /** The phone lets OmniPay know its rough location. */
    fun allowed(): Boolean
    /** Null when not allowed or not known. */
    suspend fun here(): Spot?

    companion object {
        val NONE = object : Whereabouts {
            override fun allowed() = false
            override suspend fun here(): Spot? = null
        }
    }
}

/** Android's own location, coarse only (about a few hundred metres), without Google Play services. */
class AndroidWhereabouts(private val context: Context) : Whereabouts {
    override fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun here(): Spot? {
        if (!allowed()) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = try { lm.getProviders(true) } catch (_: SecurityException) { return null }
        val last = providers.mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null } }
            .maxByOrNull { it.time }
        val fresh = last?.takeIf { System.currentTimeMillis() - it.time < 30 * 60_000L }
        return (fresh ?: current(lm, providers) ?: last)?.let { Spot(it.latitude, it.longitude) }
    }

    /** Asks for a new fix, for up to 8 seconds. Android 11 and later. */
    private suspend fun current(lm: LocationManager, providers: List<String>): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { it in providers } ?: return null
        return withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { cont ->
                val cancel = android.os.CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                try {
                    lm.getCurrentLocation(provider, cancel, ContextCompat.getMainExecutor(context)) { if (cont.isActive) cont.resume(it) }
                } catch (_: SecurityException) {
                    cont.resume(null)
                } catch (_: IllegalArgumentException) {
                    cont.resume(null)
                }
            }
        }
    }
}
