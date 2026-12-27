package app.antresol.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Type scale modelled on SF Pro Display/Text as used by the web and iOS apps. Android has no SF Pro,
 * so the system sans (Roboto / Google Sans on TV) is used with matching weights and tight tracking.
 * Sizes are for phones; TV screens use [AntresolTypography.tv].
 */
@Immutable
data class AntresolTypography(
    val heroTitle: TextStyle,
    val pageTitle: TextStyle,
    val sectionTitle: TextStyle,
    val eyebrow: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodyEmphasis: TextStyle,
    val caption: TextStyle,
    val badge: TextStyle,
    val button: TextStyle,
    val avatarInitial: TextStyle,
) {
    companion object {
        private val sans = FontFamily.SansSerif

        private fun style(size: Int, weight: FontWeight, tracking: Double = 0.0, lineHeight: Double = 1.2) = TextStyle(
            fontFamily = sans,
            fontWeight = weight,
            fontSize = size.sp,
            letterSpacing = tracking.em,
            lineHeight = (size * lineHeight).sp,
            color = AntresolColors.Label,
        )

        val phone = AntresolTypography(
            heroTitle = style(34, FontWeight.Bold, -0.02, 1.08),
            pageTitle = style(30, FontWeight.Bold, -0.02, 1.1),
            sectionTitle = style(20, FontWeight.Bold, -0.01),
            eyebrow = style(12, FontWeight.SemiBold, 0.06).copy(color = AntresolColors.LabelSecondary),
            title = style(15, FontWeight.SemiBold),
            body = style(15, FontWeight.Normal, lineHeight = 1.35),
            bodyEmphasis = style(15, FontWeight.SemiBold, lineHeight = 1.35),
            caption = style(13, FontWeight.Normal).copy(color = AntresolColors.LabelSecondary),
            badge = style(11, FontWeight.SemiBold, 0.02),
            button = style(16, FontWeight.SemiBold),
            avatarInitial = style(22, FontWeight.Bold),
        )

        /**
         * TV sizes in sp for the 960×540 dp TV canvas: roughly half the web app's 1920 px values,
         * nudged up for 10-foot reading. Nothing under 12 sp, the smallest a TV shows legibly.
         */
        val tv = AntresolTypography(
            heroTitle = style(46, FontWeight.Bold, -0.025, 1.05),
            pageTitle = style(32, FontWeight.Bold, -0.02, 1.1),
            sectionTitle = style(19, FontWeight.Bold, -0.01),
            eyebrow = style(12, FontWeight.SemiBold, 0.08).copy(color = AntresolColors.LabelSecondary),
            title = style(14, FontWeight.SemiBold),
            body = style(14, FontWeight.Normal, lineHeight = 1.4),
            bodyEmphasis = style(14, FontWeight.SemiBold, lineHeight = 1.4),
            caption = style(12, FontWeight.Normal).copy(color = AntresolColors.LabelSecondary),
            badge = style(12, FontWeight.SemiBold, 0.02),
            button = style(15, FontWeight.SemiBold),
            avatarInitial = style(30, FontWeight.Bold),
        )
    }
}

/** Sizes one element of its own has, outside the type scale; each is used with a style of [AntresolTypography]. */
object AntresolTextSizes {
    /** The wordmark on the splash screen. */
    val splashWordmark = 52.sp

    /** TV: the name beside the brand tile in the top navigation, and the line of its now-playing pill. */
    val tvBrand = 17.sp
    val tvNowPlayingPill = 13.sp

    /** TV: the programme's title at the head of the Channels page. */
    val tvChannelHeadline = 26.sp

    /** TV: the space between the letters of a sign-in code. */
    val tvCodeTracking = 6.sp

    /** TV: the diagnostics log, small enough for whole lines to fit. */
    val tvLog = 8.sp
    val tvLogLine = 11.sp

    /** Phone: the label under a tab of the bottom bar. */
    val phoneTabLabel = 10.sp
    val phoneTabLabelLine = 12.sp

    /** Phone: the title of a tab's header. */
    val phoneTabTitle = 21.sp

    /** Phone: the seconds inside a skip button. */
    val phoneSkipSeconds = 10.sp

    /** A button with a second line under its word («Watch», then what it starts): the lines, and the TV's small one. */
    val tvPillLine = 18.sp
    val tvPillDetail = 12.sp
    val tvPillDetailLine = 15.sp
    val phonePillLine = 19.sp
    val phonePillDetailLine = 17.sp
}
