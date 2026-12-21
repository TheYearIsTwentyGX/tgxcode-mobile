package com.twentygx.tgxcode.ui.conversation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

// What the sudo and secret cards share to keep what they show, and what is typed into
// the secret card, off the screen recorder, out of autofill and out of the keyboard's
// memory.

/**
 * Asks the keyboard not to learn from what is typed here: `IME_FLAG_NO_PERSONALIZED_LEARNING`.
 *
 * `KeyboardOptions` has no switch for it — Compose's `EditorInfo` mapping sets the
 * password variation and, with `autoCorrectEnabled = false`, no auto-correct, but never
 * this flag — so it is added to the request on its way to the IME, the way the
 * platform-input interceptor's own documentation does it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun NoLearningTextInput(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(
                PlatformTextInputMethodRequest { info: EditorInfo ->
                    request.createInputConnection(info).also {
                        info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    }
                },
            )
        },
        content = content,
    )
}

/**
 * `FLAG_SECURE` on the window, and the window's views out of autofill, for as long as
 * any sudo or secret card is composed — counted, because the board can draw several at once.
 *
 * Secure keeps the card out of screenshots, screen recording and the recents thumbnail.
 * Excluding the view from autofill means the password field is never in the structure
 * an autofill service is shown, so there is nothing for it to offer to save; and the
 * session is cancelled as the card goes, which ends one without a save prompt.
 */
@Composable
fun SecureWhileShown() {
    val view = LocalView.current
    val autofill = LocalAutofillManager.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        SecureHolds.hold(window, view)
        onDispose {
            autofill?.cancel()
            SecureHolds.release(window, view)
        }
    }
}

private object SecureHolds {
    private var count = 0
    private var autofillBefore = View.IMPORTANT_FOR_AUTOFILL_AUTO

    fun hold(window: Window?, view: View) {
        if (count++ == 0) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            autofillBefore = view.importantForAutofill
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
    }

    fun release(window: Window?, view: View) {
        if (count == 0) return
        if (--count == 0) {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            view.importantForAutofill = autofillBefore
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
