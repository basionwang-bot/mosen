/*
 * Unified Android vendor & OEM skin profile for per-brand onboarding navigation and call audio quirks.
 * Adapted from wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.setup

import android.os.Build
import java.util.Locale

enum class VendorFamily(vararg val names: String) {
    Google("google"),
    Xiaomi("xiaomi", "redmi", "poco"),
    Oplus("oppo", "oneplus", "realme"),
    Vivo("vivo", "iqoo"),
    Honor("honor"),
    Huawei("huawei"),
    Samsung("samsung"),
    Generic;

    /**
     * On Huawei (EMUI / HarmonyOS), muting the Telecom microphone also silences injected uplink
     * audio so the remote party hears nothing. Keep microphone unmuted on those models.
     */
    val callMuteSilencesInjectedUplink: Boolean get() = this == Huawei
}

enum class SystemSkin(val label: String) {
    HyperOS("HyperOS"),
    MIUI("MIUI"),
    ColorOS("ColorOS"),
    OxygenOS("OxygenOS"),
    RealmeUI("realme UI"),
    MagicOS("MagicOS"),
    OriginOS("OriginOS"),
    OneUI("One UI"),
    HarmonyOS("HarmonyOS"),
    EMUI("EMUI"),
}

data class DeviceProfile(
    val family: VendorFamily,
    val skin: SystemSkin? = null,
    val skinVersion: String? = null,
    val skinMajor: Int? = null,
) {
    val displayLabel: String
        get() = skin?.let { "${it.label}${skinVersion?.let { v -> " $v" }.orEmpty()}" } ?: family.name

    companion object {
        private const val HYPER_OS = "ro.mi.os.version.name"
        private const val MIUI = "ro.miui.ui.version.name"
        private const val REALME_UI = "ro.build.version.realmeui"
        private const val OXYGEN_OS = "ro.oxygen.version"
        private const val ORIGIN_OS = "ro.vivo.os.build.display.id"
        private const val ONE_UI = "ro.build.version.oneui"
        private const val HARMONY_OS = "hw_sc.build.platform.version"
        private const val EMUI = "ro.build.version.emui"

        private val colorOsProperties = listOf(
            "ro.build.version.oplusrom.display",
            "ro.product.version",
            "ro.build.version.oplusrom",
            "ro.build.version.opporom",
        )
        private val magicOsProperties = listOf(
            "ro.honor.version.magic",
            "ro.build.version.magic",
            "ro.build.magic.version",
            "ro.build.version.magicos",
        )
        private val versionPrefix = Regex("""^(?:V|OS)?\s*([0-9]{1,2})(?:$|[.\s_-])""", RegexOption.IGNORE_CASE)
        private val originOcean = Regex("""^OriginOS[\s_-]+Ocean(?:$|[.\s_-])""", RegexOption.IGNORE_CASE)

        @Volatile private var cached: DeviceProfile? = null

        fun current(): DeviceProfile = cached ?: resolve(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            product = Build.PRODUCT,
            display = Build.DISPLAY.orEmpty(),
            incremental = Build.VERSION.INCREMENTAL.orEmpty(),
            property = ::readSystemProperty,
        ).also { cached = it }

        fun family(manufacturer: String?, brand: String?, product: String? = null): VendorFamily {
            val p = product?.trim().orEmpty()
            if (p.startsWith("sdk_gphone") || p.startsWith("sdk_phone")) return VendorFamily.Google
            for (name in listOf(manufacturer, brand)) {
                val n = name?.trim()?.lowercase(Locale.ROOT)?.takeIf(String::isNotEmpty) ?: continue
                VendorFamily.entries.firstOrNull { n in it.names }?.let { return it }
            }
            return VendorFamily.Generic
        }

        fun resolve(
            manufacturer: String?,
            brand: String?,
            product: String?,
            display: String,
            incremental: String,
            property: (String) -> String?,
        ): DeviceProfile {
            val family = family(manufacturer, brand, product)
            fun value(name: String): String? = property(name)?.trim()?.takeIf(String::isNotEmpty)
            fun skin(skin: SystemSkin, version: String, major: Int?) = DeviceProfile(family, skin, version, major)
            val none = DeviceProfile(family)

            return when (family) {
                VendorFamily.Xiaomi -> {
                    val hyper = value(HYPER_OS) ?: display.namedVersion("HyperOS")
                    if (hyper != null) return skin(SystemSkin.HyperOS, hyper, major(hyper, "HyperOS"))
                    val miui = value(MIUI) ?: display.namedVersion("MIUI") ?: return none
                    skin(SystemSkin.MIUI, miui, major(miui, "MIUI") ?: major(incremental, "MIUI"))
                }
                VendorFamily.Oplus -> {
                    val realme = value(REALME_UI) ?: display.namedVersion("RealmeUI")
                    if (realme != null) return skin(SystemSkin.RealmeUI, realme, major(realme, "RealmeUI"))
                    val oxygen = value(OXYGEN_OS) ?: display.namedVersion("OxygenOS")
                    if (oxygen != null) return skin(SystemSkin.OxygenOS, oxygen, major(oxygen, "OxygenOS"))
                    val color = colorOsProperties.firstNotNullOfOrNull(::value) ?: display.namedVersion("ColorOS")
                        ?: return none
                    skin(SystemSkin.ColorOS, color, major(color, "ColorOS"))
                }
                VendorFamily.Honor -> {
                    val magic = magicOsProperties.firstNotNullOfOrNull(::value) ?: display.namedVersion("MagicOS")
                        ?: return none
                    skin(SystemSkin.MagicOS, magic, major(magic, "MagicOS"))
                }
                VendorFamily.Vivo -> {
                    val origin = value(ORIGIN_OS)?.namedVersion("OriginOS") ?: display.namedVersion("OriginOS")
                        ?: return none
                    skin(
                        SystemSkin.OriginOS,
                        origin,
                        if (originOcean.containsMatchIn(origin)) 2 else major(origin, "OriginOS"),
                    )
                }
                VendorFamily.Samsung -> {
                    val code = value(ONE_UI)?.toIntOrNull() ?: return none
                    skin(SystemSkin.OneUI, "${code / 10000}.${code / 100 % 10}", code / 10000)
                }
                VendorFamily.Huawei -> {
                    value(HARMONY_OS)?.let { return skin(SystemSkin.HarmonyOS, it, major(it, "HarmonyOS")) }
                    val emui = value(EMUI) ?: return none
                    skin(SystemSkin.EMUI, emui, major(emui, "EmotionUI"))
                }
                VendorFamily.Google, VendorFamily.Generic -> none
            }
        }

        private fun readSystemProperty(name: String): String? = runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, name, "") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

        private fun String.namedVersion(prefix: String): String? =
            trim().takeIf { it.startsWith(prefix, ignoreCase = true) }

        private fun major(raw: String?, romName: String): Int? {
            val version = raw?.trim() ?: return null
            val number = if (version.startsWith(romName, ignoreCase = true)) {
                version.drop(romName.length).trimStart(' ', '_', '-')
            } else {
                version
            }
            return versionPrefix.find(number)?.groupValues?.get(1)?.toIntOrNull()
        }
    }
}
