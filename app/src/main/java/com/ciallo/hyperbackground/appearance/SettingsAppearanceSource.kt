package com.ciallo.hyperbackground.appearance

import android.net.Uri

data class SettingsAppearanceSource(
    val slot: String,
    val uri: Uri,
    val mime: String,
    val size: Long,
    val modified: Long,
    val enabled: Boolean,
    val opacity: Int,
    val blur: Float,
    val fontMode: Int,
    val scale: Int,
    val logoMode: Int,
    val lightCardOpacity: Int,
    val tutorialCardEnabled: Boolean,
    val tutorialCardTitle: String,
    val tutorialCardSlogan: String,
    val tutorialCardAuthor: String,
    val tutorialCardImageScale: Int,
    val tutorialCardLogoScale: Int,
    val tutorialCardLogoVerticalOffset: Int,
    val tutorialCardImageLogoSpacing: Int,
    val tutorialCardTextSpacing: Int,
    val tutorialCardInfoCardsEnabled: Boolean,
    val tutorialCardBackgroundBlur: Float,
    val tutorialCardBackgroundVerticalOffset: Int,
    val tutorialCardBackgroundHorizontalOffset: Int,
    val tutorialCardBackgroundScale: Int,
    val deviceInterfaceStyle: Int,
    val style2ImageScale: Int,
    val style2LogoVerticalOffset: Int,
    val style2ImageLogoSpacing: Int,
    val style2LogoHorizontalOffset: Int,
    val style2LogoAlignment: Int,
    val style2LogoVersionSpacing: Int,
    val style2TextEnabled: Boolean,
    val style2Text: String,
    val style2TextIndependent: Boolean,
    val style2TextScale: Int,
    val style2TextPosition: Int,
    val style2TextSpacingAbove: Int,
    val style2TextSpacingBelow: Int,
    val style2TextAlignment: Int,
    val style2TextHorizontalOffset: Int,
    val style2TextHorizontalOffsetLeft: Int,
    val style2TextHorizontalOffsetCenter: Int,
    val style2TextHorizontalOffsetRight: Int,
    val style2TextVerticalOffset: Int,
    val style2TextVerticalOffsetLeft: Int,
    val style2TextVerticalOffsetCenter: Int,
    val style2TextVerticalOffsetRight: Int,
    val style2LogoColorMode: Int,
    val style2VersionColorMode: Int,
    val style2TextColorMode: Int,
    val style2BackgroundBlur: Float,
    val style2BackgroundVerticalOffset: Int,
    val style2BackgroundHorizontalOffset: Int,
    val style2BackgroundScale: Int,
    val cosCardTitle: String,
    val cosCardSubtitle: String,
    val cosCardSignature: String,
) {
    val exists: Boolean get() = enabled && size >= 0L
    val isVideo: Boolean get() = mime.startsWith("video/")
    fun cacheKey(): String = "$slot:$mime:$size:$modified:$enabled:$opacity:$blur:$fontMode:$scale:$logoMode:$lightCardOpacity:$tutorialCardEnabled:$tutorialCardTitle:$tutorialCardSlogan:$tutorialCardAuthor:$tutorialCardImageScale:$tutorialCardLogoScale:$tutorialCardLogoVerticalOffset:$tutorialCardImageLogoSpacing:$tutorialCardTextSpacing:$tutorialCardInfoCardsEnabled:$tutorialCardBackgroundBlur:$tutorialCardBackgroundVerticalOffset:$tutorialCardBackgroundHorizontalOffset:$tutorialCardBackgroundScale:$deviceInterfaceStyle:$style2ImageScale:$style2LogoVerticalOffset:$style2ImageLogoSpacing:$style2LogoHorizontalOffset:$style2LogoAlignment:$style2LogoVersionSpacing:$style2TextEnabled:$style2Text:$style2TextIndependent:$style2TextScale:$style2TextPosition:$style2TextSpacingAbove:$style2TextSpacingBelow:$style2TextAlignment:$style2TextHorizontalOffset:$style2TextHorizontalOffsetLeft:$style2TextHorizontalOffsetCenter:$style2TextHorizontalOffsetRight:$style2TextVerticalOffset:$style2TextVerticalOffsetLeft:$style2TextVerticalOffsetCenter:$style2TextVerticalOffsetRight:$style2LogoColorMode:$style2VersionColorMode:$style2TextColorMode:$style2BackgroundBlur:$style2BackgroundVerticalOffset:$style2BackgroundHorizontalOffset:$style2BackgroundScale:$cosCardTitle:$cosCardSubtitle:$cosCardSignature"
}

fun SettingsAppearanceSource.style2TextHorizontalOffsetForAlignment(): Int = when (style2TextAlignment.coerceIn(0, 2)) {
    1 -> style2TextHorizontalOffsetLeft
    2 -> style2TextHorizontalOffsetRight
    else -> style2TextHorizontalOffsetCenter
}

fun SettingsAppearanceSource.style2TextVerticalOffsetForAlignment(): Int = when (style2TextAlignment.coerceIn(0, 2)) {
    1 -> style2TextVerticalOffsetLeft
    2 -> style2TextVerticalOffsetRight
    else -> style2TextVerticalOffsetCenter
}
