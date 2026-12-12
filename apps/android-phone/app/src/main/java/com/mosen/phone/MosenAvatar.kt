package com.mosen.phone

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mosen.phone.face.BotAvatarShapes
import com.mosen.phone.face.BotBodyShape
import com.mosen.phone.face.BotSilhouetteFace
import com.mosen.phone.face.FaceMode
import com.mosen.phone.face.ResolvedBotLook

/**
 * Compact Mosen living avatar backed by the canonical 60fps `MosenFaceEngine`
 * (authentic high-contrast white dual-eyes, thinking vignettes, speaking & ringing states).
 */
@Composable
fun MosenLivingAvatar(
    mood: String,
    rmsLevel: Float = 0f,
    size: Dp = 128.dp,
    modifier: Modifier = Modifier,
) {
    val faceMode = remember(mood, rmsLevel) {
        when (mood) {
            "speaking" -> FaceMode.SPEAKING
            "listening", "waiting_greeting" -> FaceMode.LISTENING
            "thinking" -> FaceMode.THINKING
            "operating" -> FaceMode.TOOL
            "dialing", "ringing" -> FaceMode.RINGING
            "handoff" -> FaceMode.APPROVAL
            "happy" -> FaceMode.DELIGHTED
            "offline" -> FaceMode.SLEEPY
            else -> FaceMode.IDLE
        }
    }
    val look = remember {
        ResolvedBotLook(
            bodyColor = BotAvatarShapes.MosenBrandBlue,
            bodyHex = BotAvatarShapes.MOSEN_BRAND_BLUE_HEX,
            eyeColor = androidx.compose.ui.graphics.Color.White,
            shape = BotBodyShape.MOSEN_HERO,
            isMosenMascot = true,
        )
    }
    BotSilhouetteFace(
        look = look,
        mode = faceMode,
        modifier = modifier.size(size),
        animate = true,
        darkBackdrop = true,
    )
}
