package com.apkat.app.presentation.theme

import androidx.compose.ui.graphics.Color

// Mirrors css_tokens.css. Monochrome chrome; color is reserved for status.
object Tokens {
    object Light {
        val ink = Color(0xFF0D0D0D)
        val ink2 = Color(0xFF5D5D5D)
        val ink3 = Color(0xFF8F8F8F)
        val canvas = Color(0xFFFCFCFC)
        val surface = Color(0xFFFFFFFF)
        val soft = Color(0xFFF3F3F3)
        val soft2 = Color(0xFFEBEBEB)
        val border = Color(0xFFE8E8E8)
        val borderStrong = Color(0x330D0D0D)
        val primary = Color(0xFF0D0D0D)
        val onPrimary = Color(0xFFFFFFFF)
        val primaryHover = Color(0xFF2E2E2E)
        val overlay = Color(0x660D0D0D)
        val infoBg = Color(0x1A0285FF)
        val successBg = Color(0x1A00A240)
        val dangerBg = Color(0x1AE02E2A)
        val warningBg = Color(0x1AE25507)
    }

    object Dark {
        val ink = Color(0xFFFFFFFF)
        val ink2 = Color(0xFFCDCDCD)
        val ink3 = Color(0xFF8F8F8F)
        val canvas = Color(0xFF000000)
        val surface = Color(0xFF212121)
        val soft = Color(0xFF2F2F2F)
        val soft2 = Color(0xFF414141)
        val border = Color(0x1AFFFFFF)
        val borderStrong = Color(0x3DFFFFFF)
        val primary = Color(0xFFFFFFFF)
        val onPrimary = Color(0xFF0D0D0D)
        val primaryHover = Color(0xFFE3E3E3)
        val overlay = Color(0x99000000)
        val infoBg = Color(0x2E0285FF)
        val successBg = Color(0x2E00A240)
        val dangerBg = Color(0x2EE02E2A)
        val warningBg = Color(0x2EE25507)
    }

    val info = Color(0xFF0285FF)
    val infoStrong = Color(0xFF0169CC)
    val success = Color(0xFF00A240)
    val danger = Color(0xFFE02E2A)
    val warning = Color(0xFFE25507)
}
