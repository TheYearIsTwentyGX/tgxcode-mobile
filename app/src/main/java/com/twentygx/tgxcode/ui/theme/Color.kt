package com.twentygx.tgxcode.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Every custom property from `claude-sessions/web/mobile.css`, read from source
 * rather than approximated. The phone client and this app should be
 * indistinguishable side by side — that is the point of a second native client
 * rather than a redesign.
 */

// Tonal surface ramp.
val Bg = Color(0xFF131314)          // --bg
val S1 = Color(0xFF1B1C1D)          // --s1   bars, composer, tool row, system chip
val S2 = Color(0xFF202124)          // --s2   cards, filter, form fields, code
val S3 = Color(0xFF282A2C)          // --s3   ask card, mode chip, prompt field
val S4 = Color(0xFF303134)          // --s4   disabled button
val S5 = Color(0xFF3C3E41)          // --s5   neutral ask button, toast

val Outline = Color(0xFF444746)     // --outline
val OutlineSoft = Color(0xFF2B2D2F) // --outline-soft

// Text ramp. M3 offers one muted slot; mobile.css uses two, so both survive in
// TgxColors below.
val TextHi = Color(0xFFE3E3E3)      // --text
val Text2 = Color(0xFFC4C7C5)       // --text-2
val Text3 = Color(0xFF9AA0A6)       // --text-3
val Text4 = Color(0xFF6F7579)       // --text-4

// Accents.
val Blue = Color(0xFFA8C7FA)        // --blue        tool names, active tab
val OnBlue = Color(0xFF062E6F)      // --on-blue     text on solid --blue (M3 onPrimary)
val BlueDeep = Color(0xFF0B57D0)    // --blue-deep   affirmative buttons, send
val OnBlueDeep = Color(0xFFFFFFFF)  // --on-blue-deep
val BlueCont = Color(0xFF1F3760)    // --blue-cont   the user message bubble
val BlueTint = Color(0xFF16233A)    // --blue-tint   remote banner, ask-dot halo

val Green = Color(0xFF6DD58C)       // --green   live / running
val Yellow = Color(0xFFFDD663)      // --yellow  busy, ask, the tab badge
val Red = Color(0xFFF28B82)         // --red     errors, deny, stop
val Purple = Color(0xFFD0BCFF)      // --purple
val Peach = Color(0xFFF8B995)       // --peach

// The sudo card's own colours, from the desktop's web/css/base.css: an ask for root
// must not pass for an ordinary (yellow) one.
val Orange = Color(0xFFFFAB5C)      // --orange       stripe, shield, text
val OrangeTint = Color(0xFF291C10)  // --orange-tint  the card's ground
val OrangeCont = Color(0xFF4A2E12)  // --orange-cont  Hold to approve, at rest
val OnOrange = Color(0xFF2E1600)    // --on-orange    the ROOT pill's text

/**
 * Paper, the desktop's light theme (`web/css/base.css`, `:root[data-theme="paper"]`),
 * token for token. As the desktop puts it, re-derived for a light page rather than
 * inverted from the dark one:
 *
 * - Raised surfaces get *lighter*: white cards ([S1], [S2]) on an off-white page ([Bg]).
 *   [S3] and up get darker again, because they are the pressed and chip grounds, and a
 *   step that lightened white would be invisible.
 * - Every hue is dark enough to be text on white, AA (4.5:1) or better on [S2], [S1]
 *   and [Bg]; `ThemeContrastTest` holds it to that. The `-cont` and `-tint` grounds are
 *   pale, and the text on them is the dark end of the same hue.
 */
object Paper {
    val Bg = Color(0xFFF4F2ED)
    val S1 = Color(0xFFFBFAF7)
    val S2 = Color(0xFFFFFFFF)
    val S3 = Color(0xFFECE9E2)
    val S4 = Color(0xFFE2DED5)
    val S5 = Color(0xFFD3CEC3)

    val Outline = Color(0xFFC4BDAF)
    val OutlineSoft = Color(0xFFDDD8CD)

    val TextHi = Color(0xFF1D1C1A)
    val Text2 = Color(0xFF3D3A35)
    val Text3 = Color(0xFF5F5B53)
    val Text4 = Color(0xFF6D685F)

    val Blue = Color(0xFF1A56C4)
    val OnBlue = Color(0xFFFFFFFF)
    val BlueDeep = Color(0xFF14469F)
    val OnBlueDeep = Color(0xFFFFFFFF)
    val BlueCont = Color(0xFFDBE6FB)
    val OnBlueCont = Color(0xFF0D2F6E)
    val BlueTint = Color(0xFFEDF2FC)

    val Green = Color(0xFF1C783C)
    val Yellow = Color(0xFF7A5600)
    val Red = Color(0xFFB3261E)
    val Purple = Color(0xFF6B4FBB)
    val Peach = Color(0xFFA1432B)

    val Orange = Color(0xFFA34A00)
    val OrangeTint = Color(0xFFFDF2E8)
    val OrangeCont = Color(0xFFFDE3CC)
    val OnOrange = Color(0xFFFFFFFF)

    // --diff-add-bg and --diff-del-bg: opaque, because the dark theme's 10% wash of
    // green over cream leaves green text at 4.3:1, under AA.
    val DiffAdd = Color(0xFFE3F3E6)
    val DiffDel = Color(0xFFFBE4E2)
}
