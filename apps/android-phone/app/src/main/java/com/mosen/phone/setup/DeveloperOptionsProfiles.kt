/*
 * Per-OEM Developer Options & Wireless Debugging layout profiles for automated onboarding.
 * Adapted from wangzan101/Mika (Apache-2.0).
 */
package com.mosen.phone.setup

enum class DeveloperOptionsStart { AboutPhone, DeveloperOptions }
enum class DeveloperOptionsAction { TapVersion, EnableSwitch }
enum class WirelessSetupLayout { Standard, DetailsSwitch, DeveloperOptionsSwitch }

data class DeveloperOptionsProfile(
    val start: DeveloperOptionsStart,
    val intermediateLabels: Set<String> = emptySet(),
    val targetLabels: Set<String>,
    val action: DeveloperOptionsAction,
    val targetResourceNames: Set<String> = emptySet(),
    val maxVersionTaps: Int = 9,
    val wirelessLayout: WirelessSetupLayout = WirelessSetupLayout.DetailsSwitch,
)

object DeveloperOptionsProfiles {
    private val buildNumberLabels = setOf("Build number", "版本号", "版本號", "版本號碼", "版本編號")

    private val aosp = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.AboutPhone,
        targetLabels = buildNumberLabels,
        action = DeveloperOptionsAction.TapVersion,
        targetResourceNames = setOf("build_number"),
        maxVersionTaps = 7,
        wirelessLayout = WirelessSetupLayout.Standard,
    )
    private val oneUi = aosp.copy(
        intermediateLabels = setOf("Software information", "软件信息", "軟體資訊", "軟件資訊"),
    )
    private val hyperOs = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.AboutPhone,
        targetLabels = setOf("OS version", "OS版本", "OS 版本"),
        action = DeveloperOptionsAction.TapVersion,
    )
    private val miui = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.AboutPhone,
        targetLabels = setOf("MIUI version", "MIUI版本", "MIUI 版本"),
        action = DeveloperOptionsAction.TapVersion,
    )
    private val colorOs = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.AboutPhone,
        intermediateLabels = setOf("Version", "Version information", "Version info", "版本信息", "版本資訊", "版本資料"),
        targetLabels = buildNumberLabels,
        action = DeveloperOptionsAction.TapVersion,
        targetResourceNames = setOf("build_number"),
    )
    private val magicOs = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.AboutPhone,
        targetLabels = buildNumberLabels,
        action = DeveloperOptionsAction.TapVersion,
        targetResourceNames = setOf("build_number"),
    )
    private val originOs = DeveloperOptionsProfile(
        start = DeveloperOptionsStart.DeveloperOptions,
        targetLabels = setOf("Developer options", "开发者选项", "开发人员选项", "開發者選項", "開發人員選項"),
        action = DeveloperOptionsAction.EnableSwitch,
        targetResourceNames = setOf("development_settings_title"),
    )

    fun forCurrentDevice(): DeveloperOptionsProfile = forProfile(DeviceProfile.current())

    fun forProfile(device: DeviceProfile): DeveloperOptionsProfile {
        val major = device.skinMajor
        return when (device.family) {
            VendorFamily.Google -> aosp
            VendorFamily.Xiaomi -> when (device.skin) {
                SystemSkin.HyperOS -> hyperOs
                SystemSkin.MIUI -> if (major == 12) {
                    miui.copy(wirelessLayout = WirelessSetupLayout.DeveloperOptionsSwitch)
                } else {
                    miui
                }
                else -> aosp
            }
            VendorFamily.Oplus -> when (device.skin) {
                SystemSkin.RealmeUI -> if (major != null && major >= 7) {
                    colorOs.copy(wirelessLayout = WirelessSetupLayout.DeveloperOptionsSwitch)
                } else {
                    colorOs
                }
                SystemSkin.ColorOS -> if (major != null && major >= 16) {
                    colorOs.copy(wirelessLayout = WirelessSetupLayout.DeveloperOptionsSwitch)
                } else {
                    colorOs
                }
                else -> aosp
            }
            VendorFamily.Honor -> magicOs
            VendorFamily.Vivo -> originOs
            VendorFamily.Samsung -> oneUi
            VendorFamily.Huawei, VendorFamily.Generic -> aosp
        }
    }
}
