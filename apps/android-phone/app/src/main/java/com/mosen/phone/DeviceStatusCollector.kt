package com.mosen.phone

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

data class SimSlotInfo(
    val slot: Int,
    val carrier: String,
    val label: String,
    val numberHint: String? = null,
    val subscriptionId: Int = -1,
    val iccId: String? = null,
)

data class DeviceTelemetry(
    val model: String,
    val osVersion: String,
    val batteryPct: Int?,
    val simReady: Boolean,
    val carrier: String?,
    val simSlots: List<SimSlotInfo>,
    val isDefaultDialer: Boolean,
    val isDefaultLauncher: Boolean,
    val batteryUnrestricted: Boolean,
    val hasPhonePermissions: Boolean,
    val hasAudioPermission: Boolean,
) {
    fun simSlotsJson(): JSONArray {
        val arr = JSONArray()
        for (slot in simSlots) {
            val obj = JSONObject()
                .put("slot", slot.slot)
                .put("carrier", slot.carrier)
                .put("label", slot.label)
            if (!slot.numberHint.isNullOrBlank()) {
                obj.put("numberHint", slot.numberHint)
            }
            arr.put(obj)
        }
        return arr
    }
}

object DeviceStatusCollector {
    fun friendlyModelName(): String {
        val market = try {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, "ro.product.marketname", "") as? String)?.trim().orEmpty()
                .ifEmpty { (get.invoke(null, "ro.vendor.oplus.market.name", "") as? String)?.trim().orEmpty() }
        } catch (_: Throwable) {
            ""
        }
        if (market.isNotEmpty()) return market
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        if (model.startsWith("sdk_gphone", ignoreCase = true) ||
            model.startsWith("sdk_phone", ignoreCase = true) ||
            model.startsWith("emulator", ignoreCase = true) ||
            model.isEmpty()
        ) {
            return "Mosen 手机"
        }
        return if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim()
    }

    fun collect(context: Context): DeviceTelemetry {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = batteryManager
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }

        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCallPhone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE,
        ) == PackageManager.PERMISSION_GRANTED
        val hasPhoneNumbers = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_NUMBERS,
        ) == PackageManager.PERMISSION_GRANTED
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        val slots = mutableListOf<SimSlotInfo>()
        var simReady = false
        var carrier: String? = null

        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (telephony != null) {
            if (telephony.simState == TelephonyManager.SIM_STATE_READY) {
                simReady = true
            }
            val op = telephony.networkOperatorName?.trim().takeIf { !it.isNullOrEmpty() }
                ?: telephony.simOperatorName?.trim().takeIf { !it.isNullOrEmpty() }
            if (op != null) carrier = op
        }

        if (hasPhoneState) {
            try {
                val subManager =
                    context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                val activeSubs = subManager?.activeSubscriptionInfoList.orEmpty()
                if (activeSubs.isNotEmpty()) {
                    simReady = true
                    for (info in activeSubs) {
                        val slot = (info.simSlotIndex + 1).coerceIn(1, 4)
                        val name = info.carrierName?.toString()?.trim().orEmpty()
                            .ifEmpty { info.displayName?.toString()?.trim().orEmpty() }
                            .ifEmpty { "SIM $slot" }
                        val rawNumber = if (hasPhoneNumbers || hasPhoneState) {
                            runCatching {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    subManager?.getPhoneNumber(info.subscriptionId)
                                } else {
                                    @Suppress("DEPRECATION")
                                    info.number
                                }
                            }.getOrNull()?.trim().orEmpty().ifBlank {
                                @Suppress("DEPRECATION")
                                runCatching { info.number }.getOrNull()?.trim().orEmpty()
                            }
                        } else {
                            ""
                        }
                        val numberHint = rawNumber
                            .replace(Regex("[^+0-9]"), "")
                            .takeIf { it.length >= 4 }
                            ?.take(20)
                        slots.add(
                            SimSlotInfo(
                                slot = slot,
                                carrier = name,
                                label = info.displayName?.toString()?.trim().orEmpty().ifEmpty { name },
                                numberHint = numberHint,
                                subscriptionId = info.subscriptionId,
                                iccId = runCatching { info.iccId }.getOrNull(),
                            ),
                        )
                    }
                    slots.sortBy { it.slot }
                    if (carrier.isNullOrBlank()) {
                        carrier = slots.joinToString(" / ") { it.carrier }
                    }
                }
            } catch (_: Throwable) {
                // ignore OEM subscription permission quirks
            }
        }

        val roleManager = context.getSystemService(RoleManager::class.java)
        val telecomManager = context.getSystemService(TelecomManager::class.java)
        val isDefaultDialer = try {
            (roleManager?.isRoleHeld(RoleManager.ROLE_DIALER) == true) ||
                (telecomManager?.defaultDialerPackage == context.packageName)
        } catch (_: Throwable) {
            false
        }
        val isDefaultLauncher = try {
            roleManager?.isRoleHeld(RoleManager.ROLE_HOME) == true
        } catch (_: Throwable) {
            false
        }
        val powerManager = context.getSystemService(PowerManager::class.java)
        val batteryUnrestricted = try {
            powerManager?.isIgnoringBatteryOptimizations(context.packageName) == true
        } catch (_: Throwable) {
            false
        }

        return DeviceTelemetry(
            model = friendlyModelName(),
            osVersion = "Android ${Build.VERSION.RELEASE}",
            batteryPct = batteryPct,
            simReady = simReady,
            carrier = carrier,
            simSlots = slots,
            isDefaultDialer = isDefaultDialer,
            isDefaultLauncher = isDefaultLauncher,
            batteryUnrestricted = batteryUnrestricted,
            hasPhonePermissions = hasPhoneState && hasCallPhone,
            hasAudioPermission = hasAudio,
        )
    }
}
