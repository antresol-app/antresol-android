package app.antresol.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Colour tokens from docs/design-ref/DESIGN.md. Antresol is dark only. */
@Immutable
object AntresolColors {
    val Background = Color(0xFF000000)
    val BackgroundRaised = Color(0xFF121214)
    val BackgroundElevated = Color(0xFF1C1C1E)
    val IdentityBackground = Color(0xFF0B0B10)

    val Label = Color(0xFFF5F5F7)
    val LabelSecondary = Color(0xFFEBEBF5).copy(alpha = 0.70f)
    val LabelTertiary = Color(0xFFEBEBF5).copy(alpha = 0.45f)
    val LabelInverse = Color(0xFF000000)

    val Accent = Color(0xFF0A84FF)
    val Green = Color(0xFF30D158)
    val Orange = Color(0xFFFF9F0A)
    val Red = Color(0xFFFF453A)

    val FillPrimary = Color(0xFF787880).copy(alpha = 0.36f)
    val FillSecondary = Color(0xFF787880).copy(alpha = 0.24f)
    val FillTertiary = Color(0xFF767680).copy(alpha = 0.16f)
    val FillQuaternary = Color(0xFF767680).copy(alpha = 0.10f)
    val Hairline = Color(0x1FFFFFFF)

    /** Glass surfaces (nav pill, secondary buttons): fill plus a faint border; blur where supported. */
    val Glass = Color(0xFF1C1C20).copy(alpha = 0.92f)
    val GlassLight = Color(0xFF282830).copy(alpha = 0.60f)
    val GlassBorder = Color(0x14FFFFFF)

    /** The round buttons and pills over a playing video, which shows through. */
    val GlassOverVideo = Glass.copy(alpha = 0.6f)

    /** The floating bars of the phone: near opaque, since nothing blurs what is behind them. */
    val BarGlass = BackgroundElevated.copy(alpha = 0.97f)

    /** The part of a slider's track that is not filled. */
    val SliderTrack = Label.copy(alpha = 0.25f)

    /** The part of a dark pill its countdown has filled. */
    val CountdownFill = Label.copy(alpha = 0.18f)

    /** Behind video, comic and book pages: the screen around the picture. */
    val Letterbox = Color(0xFF000000)

    /** Darkens artwork and video under text and panels; used with an alpha. */
    val Scrim = Color(0xFF000000)

    /** The dark end of the gradient under a title or a slider laid over a page, artwork or video. */
    val ScrimEdge = Scrim.copy(alpha = 0.85f)

    /** Pure white on artwork, generated tiles, switches and subtitles. */
    val OnMedia = Color(0xFFFFFFFF)

    /** The soft glow around a focused TV control; used with an alpha. */
    val FocusGlow = Color(0xFFFFFFFF)

    /** A page of a PDF book. */
    val Paper = Color(0xFFFFFFFF)

    /** Behind the pictures the TV app draws for the home screen (channel logos, artwork). */
    val LauncherArt = Color(0xFF111114)

    val BrandStart = Color(0xFF3A1C8C)
    val BrandEnd = Color(0xFF9B2FC9)
}
