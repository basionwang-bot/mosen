#pragma once
#include <LovyanGFX.hpp>

enum class CompanionMood {
  Idle,
  Thinking,
  ApprovalPending,
  Done
};

// Palette synced with Mosen's Sunlit Cobalt Blue (#0F62FE) brand mark & crisp white horizontal eyes.
static constexpr uint32_t COLOR_BG_DARK      = 0x0A0B0E;
static constexpr uint32_t COLOR_MOSEN_COBALT = 0x0F62FE;
static constexpr uint32_t COLOR_MOSEN_EYES   = 0xFFFFFF;
static constexpr uint32_t COLOR_COBALT_BADGE = 0x1A78FF;
static constexpr uint32_t COLOR_AMBER_RING   = 0xF59E0B;
static constexpr uint32_t COLOR_EMERALD_OK   = 0x22C55E;

inline void drawMosenFace(
    lgfx::LGFX_Sprite& canvas,
    int centerX,
    int centerY,
    CompanionMood mood,
    bool blinking,
    int gazeOffsetX
) {
  const int faceSize = 112;
  const int x0 = centerX - faceSize / 2;
  const int y0 = centerY - faceSize / 2;

  // Status halo when waiting on human approval or finishing a task.
  if (mood == CompanionMood::ApprovalPending) {
    canvas.drawRoundRect(x0 - 5, y0 - 5, faceSize + 10, faceSize + 10, 34, COLOR_AMBER_RING);
  } else if (mood == CompanionMood::Done) {
    canvas.drawRoundRect(x0 - 5, y0 - 5, faceSize + 10, faceSize + 10, 34, COLOR_EMERALD_OK);
  }

  // Sunlit Cobalt Blue squircle body
  canvas.fillRoundRect(x0, y0, faceSize, faceSize, 32, COLOR_MOSEN_COBALT);

  // Signature horizontal white rectangular eyes
  const int eyeW = 24;
  const int eyeH = blinking ? 3 : (mood == CompanionMood::Thinking ? 12 : 16);
  const int eyeRadius = blinking ? 1 : 4;
  const int eyeY = centerY - eyeH / 2 + (mood == CompanionMood::Thinking ? -3 : 0);

  const int leftEyeX  = centerX - 18 - eyeW / 2 + gazeOffsetX;
  const int rightEyeX = centerX + 18 - eyeW / 2 + gazeOffsetX;

  canvas.fillRoundRect(leftEyeX, eyeY + 1, eyeW, eyeH, eyeRadius, COLOR_MOSEN_EYES);
  canvas.fillRoundRect(rightEyeX, eyeY - 1, eyeW, eyeH, eyeRadius, COLOR_MOSEN_EYES);
}
