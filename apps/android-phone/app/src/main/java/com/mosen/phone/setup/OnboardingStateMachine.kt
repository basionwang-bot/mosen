package com.mosen.phone.setup

/**
 * Pure-Kotlin state machine driving the foolproof beginner onboarding flow.
 * Always exposes ONE single primary step & plain-Chinese action (zero geek jargon).
 */
enum class OnboardingStepId {
    PairAccount,
    ConnectWifi,
    EnableAccessibility,
    AutoConfigureSystem,
    SetDefaultDialer,
    SetDefaultLauncher,
    AllReady,
}

data class OnboardingSnapshot(
    val accountPaired: Boolean,
    val wifiConnected: Boolean,
    val accessibilityEnabled: Boolean,
    val helperConnected: Boolean,
    val helperPreviouslyPaired: Boolean,
    val isDefaultDialer: Boolean,
    val isDefaultLauncher: Boolean,
    val wirelessDebuggingSupported: Boolean = true,
)

data class OnboardingGuideStep(
    val id: OnboardingStepId,
    val stepIndex: Int,
    val totalSteps: Int,
    val title: String,
    val subtitle: String,
    val primaryActionLabel: String,
    val secondaryActionLabel: String? = null,
    val canSkip: Boolean = false,
)

object OnboardingStateMachine {
    fun evaluate(s: OnboardingSnapshot): OnboardingGuideStep {
        val total = 4
        if (!s.accountPaired) {
            return OnboardingGuideStep(
                id = OnboardingStepId.PairAccount,
                stepIndex = 1,
                totalSteps = total,
                title = "连接你的 Mosen 账号",
                subtitle = "用你的主力手机扫一下码，这台手机就能听你指挥。",
                primaryActionLabel = "刷新二维码",
            )
        }

        if (!s.helperConnected && s.wirelessDebuggingSupported) {
            if (!s.wifiConnected) {
                return OnboardingGuideStep(
                    id = OnboardingStepId.ConnectWifi,
                    stepIndex = 2,
                    totalSteps = total,
                    title = "先连一下 Wi-Fi",
                    subtitle = "只需连这一分钟帮 Mosen 唤醒全能模式，以后出门用流量照常打电话和干活。",
                    primaryActionLabel = "去连 Wi-Fi",
                    secondaryActionLabel = "先跳过，只用基础功能",
                    canSkip = true,
                )
            }
            if (!s.helperPreviouslyPaired && !s.accessibilityEnabled) {
                return OnboardingGuideStep(
                    id = OnboardingStepId.EnableAccessibility,
                    stepIndex = 2,
                    totalSteps = total,
                    title = "让 Mosen 能操作并自动配好手机",
                    subtitle = "打开一次「Mosen 引导协助」即可免无线调试直接操作手机，还能自动帮你配好后台虚拟屏。",
                    primaryActionLabel = "打开引导协助",
                    secondaryActionLabel = "我自己手动配对",
                    canSkip = true,
                )
            }
            return OnboardingGuideStep(
                id = OnboardingStepId.AutoConfigureSystem,
                stepIndex = 2,
                totalSteps = total,
                title = if (s.helperPreviouslyPaired) {
                    "一键唤醒后台虚拟屏"
                } else {
                    "免无线操机已就绪 · 可升级后台虚拟屏"
                },
                subtitle = if (s.helperPreviouslyPaired) {
                    "点一下就能恢复静音通话与后台虚拟屏。"
                } else {
                    "现在已经可以直接操作手机；点下方可再自动升级后台虚拟屏与静音通话，也可先跳过直接用。"
                },
                primaryActionLabel = if (s.helperPreviouslyPaired) "一键唤醒" else "自动升级全能模式",
                secondaryActionLabel = "改用手动配对码",
                canSkip = true,
            )
        }

        if (!s.isDefaultDialer) {
            return OnboardingGuideStep(
                id = OnboardingStepId.SetDefaultDialer,
                stepIndex = 3,
                totalSteps = total,
                title = "允许 Mosen 帮你接打电话",
                subtitle = "在弹窗里选中「Mosen」并点设为默认，以后直接喊名字就能替你拨号。",
                primaryActionLabel = "设为默认电话",
                secondaryActionLabel = "稍后再设",
                canSkip = true,
            )
        }

        if (!s.isDefaultLauncher) {
            return OnboardingGuideStep(
                id = OnboardingStepId.SetDefaultLauncher,
                stepIndex = 4,
                totalSteps = total,
                title = "把这台手机交给 Mosen 当桌面",
                subtitle = "设为默认桌面后，点亮屏幕就是 Mosen 灵动主界面，上滑照常打开全部应用。",
                primaryActionLabel = "设为 Mosen 桌面",
                secondaryActionLabel = "先不设桌面",
                canSkip = true,
            )
        }

        return OnboardingGuideStep(
            id = OnboardingStepId.AllReady,
            stepIndex = total,
            totalSteps = total,
            title = "Mosen 手机已全面就绪",
            subtitle = "静音通话、后台虚拟屏与专属桌面全部就位。",
            primaryActionLabel = "进入 Mosen 桌面",
        )
    }

    fun readinessScore(s: OnboardingSnapshot): Pair<Int, Int> {
        val checks = listOf(
            s.accountPaired,
            s.helperConnected || s.accessibilityEnabled,
            s.isDefaultDialer,
            s.isDefaultLauncher,
        )
        return checks.count { it } to checks.size
    }
}
