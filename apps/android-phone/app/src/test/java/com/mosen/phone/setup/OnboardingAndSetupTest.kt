package com.mosen.phone.setup

import com.mosen.phone.BotAppCategory
import com.mosen.phone.InstalledAppsRepository
import com.mosen.phone.shell.VirtualDisplayAudioMuter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingAndSetupTest {
    @Test
    fun pairingParserExtractsSixDigitCodeAndPortInChineseDialog() {
        val nodes = listOf(
            "使用配对码配对设备",
            "WLAN 配对码",
            "482917",
            "IP 地址和端口",
            "192.168.1.24:39421",
            "取消",
        )
        val reading = PairingScreenParser.parse(nodes)
        assertTrue(reading.looksLikePairingDialog)
        assertEquals("482917", reading.code)
        assertEquals(39421, reading.port)
    }

    @Test
    fun pairingParserExtractsCodeInEnglishDialogAndIgnoresNormalSettings() {
        val english = PairingScreenParser.parse(
            listOf("Pair with device", "Wi-Fi pairing code", "903 114", "IP address & port", "10.0.0.8:41234"),
        )
        assertTrue(english.looksLikePairingDialog)
        assertEquals("903114", english.code)
        assertEquals(41234, english.port)

        val unrelated = PairingScreenParser.parse(listOf("Wireless debugging", "192.168.1.24:39421", "123456"))
        assertFalse(unrelated.looksLikePairingDialog)
        assertNull(unrelated.code)
    }

    @Test
    fun deviceProfileAndOemDeveloperProfilesResolveAccurately() {
        val huawei = DeviceProfile.resolve("HUAWEI", "HUAWEI", "ALT-AL10", "", "") { key ->
            if (key == "hw_sc.build.platform.version") "4.2.0" else null
        }
        assertEquals(VendorFamily.Huawei, huawei.family)
        assertEquals(SystemSkin.HarmonyOS, huawei.skin)
        assertTrue(huawei.family.callMuteSilencesInjectedUplink)

        val xiaomi = DeviceProfile.resolve("Xiaomi", "Redmi", "mondrian", "", "") { key ->
            if (key == "ro.mi.os.version.name") "OS2.0.5" else null
        }
        assertEquals(SystemSkin.HyperOS, xiaomi.skin)
        assertFalse(xiaomi.family.callMuteSilencesInjectedUplink)
        assertTrue("OS版本" in DeveloperOptionsProfiles.forProfile(xiaomi).targetLabels)

        val samsung = DeviceProfile.resolve("samsung", "samsung", "dm3q", "", "") { key ->
            if (key == "ro.build.version.oneui") "70000" else null
        }
        assertEquals(SystemSkin.OneUI, samsung.skin)
        assertTrue("软件信息" in DeveloperOptionsProfiles.forProfile(samsung).intermediateLabels)

        val vivo = DeviceProfile.resolve("vivo", "iQOO", "PD2324", "", "") { key ->
            if (key == "ro.vivo.os.build.display.id") "OriginOS 5" else null
        }
        assertEquals(DeveloperOptionsStart.DeveloperOptions, DeveloperOptionsProfiles.forProfile(vivo).start)
        assertEquals(DeveloperOptionsAction.EnableSwitch, DeveloperOptionsProfiles.forProfile(vivo).action)
    }

    @Test
    fun onboardingStateMachineGuidesBeginnerThroughEachStepCleanly() {
        val step1 = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = false,
                wifiConnected = false,
                accessibilityEnabled = false,
                helperConnected = false,
                helperPreviouslyPaired = false,
                isDefaultDialer = false,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.PairAccount, step1.id)

        val step2Wifi = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = false,
                accessibilityEnabled = false,
                helperConnected = false,
                helperPreviouslyPaired = false,
                isDefaultDialer = false,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.ConnectWifi, step2Wifi.id)

        val step2A11y = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = false,
                helperConnected = false,
                helperPreviouslyPaired = false,
                isDefaultDialer = false,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.EnableAccessibility, step2A11y.id)

        // Previously paired user skips accessibility and goes straight to 1-tap wake!
        val step2Wake = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = false,
                helperConnected = false,
                helperPreviouslyPaired = true,
                isDefaultDialer = false,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.AutoConfigureSystem, step2Wake.id)
        assertEquals("一键唤醒", step2Wake.primaryActionLabel)

        val step3 = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = true,
                helperConnected = true,
                helperPreviouslyPaired = true,
                isDefaultDialer = false,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.SetDefaultDialer, step3.id)

        val step4 = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = true,
                helperConnected = true,
                helperPreviouslyPaired = true,
                isDefaultDialer = true,
                isDefaultLauncher = false,
            ),
        )
        assertEquals(OnboardingStepId.SetDefaultLauncher, step4.id)

        val done = OnboardingStateMachine.evaluate(
            OnboardingSnapshot(
                accountPaired = true,
                wifiConnected = true,
                accessibilityEnabled = true,
                helperConnected = true,
                helperPreviouslyPaired = true,
                isDefaultDialer = true,
                isDefaultLauncher = true,
            ),
        )
        assertEquals(OnboardingStepId.AllReady, done.id)
        assertEquals(4 to 4, OnboardingStateMachine.readinessScore(
            OnboardingSnapshot(true, true, true, true, true, true, true),
        ))
    }

    @Test
    fun silentPermissionGrantorIncludesBootRecoveryAndOverlay() {
        val cmds = SilentPermissionGrantor.buildGrantCommands("com.mosen.phone", sdkInt = 34)
        assertTrue(cmds.any { it.contains("WRITE_SECURE_SETTINGS") })
        assertTrue(cmds.any { it.contains("SYSTEM_ALERT_WINDOW allow") })
        assertTrue(cmds.any { it.contains("deviceidle whitelist +'com.mosen.phone'") })
        assertTrue(cmds.any { it.contains("POST_NOTIFICATIONS") })
    }

    @Test
    fun virtualDisplayAudioMuterProtectsMainScreenAppsAndRestoresCleanly() {
        val executed = mutableListOf<String>()
        val muter = VirtualDisplayAudioMuter("com.mosen.phone") { cmd ->
            executed += cmd
            0 to ""
        }

        // Never mute own package or system UI
        assertFalse(muter.muteForVirtualDisplay("com.mosen.phone", emptySet()))
        assertFalse(muter.muteForVirtualDisplay("com.android.systemui", emptySet()))

        // Never mute an app currently visible on user's physical display 0
        assertFalse(muter.muteForVirtualDisplay("com.tencent.mm", setOf("com.tencent.mm")))

        // Mute Meituan on virtual display
        assertTrue(muter.muteForVirtualDisplay("com.sankuai.meituan", setOf("com.tencent.mm")))
        assertTrue("com.sankuai.meituan" in muter.mutedSnapshot())
        assertTrue(executed.last().contains("PLAY_AUDIO ignore"))

        // Restore on close
        muter.restoreAll()
        assertTrue(muter.mutedSnapshot().isEmpty())
        assertTrue(executed.last().contains("PLAY_AUDIO allow"))
    }

    @Test
    fun appToolboxClassifiesPopularAppsForBotLauncher() {
        assertEquals(BotAppCategory.Social, InstalledAppsRepository.classify("com.tencent.mm", "微信"))
        assertEquals(BotAppCategory.Life, InstalledAppsRepository.classify("com.sankuai.meituan", "美团"))
        assertEquals(BotAppCategory.Shopping, InstalledAppsRepository.classify("com.xingin.xhs", "小红书"))
        assertEquals(BotAppCategory.Work, InstalledAppsRepository.classify("com.android.settings", "设置"))
        assertEquals(BotAppCategory.Other, InstalledAppsRepository.classify("com.example.randomgame", "酷跑"))
    }
}
