package com.twentygx.tgxcode.ui.common

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.twentygx.tgxcode.ui.theme.tgx

/**
 * Dictation into a text box with Android's own `SpeechRecognizer`: no library, and on
 * the on-device recognizer wherever the phone has one. The rules (what a phrase does to
 * the box, when listening ends) are in `DictationState.kt`; this file is the callbacks.
 *
 * One of these per text box. [onText] is called with the box's new contents each time a
 * partial or final result changes them; the caller puts them in its field.
 */
@Composable
fun rememberDictation(onText: (text: String, caret: Int) -> Unit): Dictation {
    val context = LocalContext.current
    val dictation = remember { Dictation(context.applicationContext) }
    dictation.onText = rememberUpdatedState(onText).value

    // The mic is not ours once the app is out of sight, and a recognizer left running
    // there is both a privacy surprise and the next start's "busy".
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, dictation) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) dictation.cancel() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            dictation.release()
        }
    }
    return dictation
}

@Stable
class Dictation internal constructor(private val context: Context) {

    var state by mutableStateOf(DictationState())
        private set

    /** Why the microphone was refused, while the explanation is on screen. */
    internal var denial by mutableStateOf<MicDenial?>(null)

    internal var onText: (String, Int) -> Unit = { _, _ -> }

    /** Which recognizer would be used, decided once: the answer does not change while the screen is up. */
    private val standardAvailable = SpeechRecognizer.isRecognitionAvailable(context)
    private var choice = chooseRecognizer(
        sdk = Build.VERSION.SDK_INT,
        onDeviceAvailable = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context),
        standardAvailable = standardAvailable,
    )

    /** False on a phone with no recognizer at all, where the button is not drawn. */
    val available: Boolean get() = choice != RecognizerChoice.None

    private var recognizer: SpeechRecognizer? = null

    /** Set when a permission prompt is up: what to start once it is granted. */
    private var pendingStart: DictationEvent.Start? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The mic was tapped: stop if listening, otherwise begin at [selection] (null appends). */
    internal fun tap(text: String, selection: IntRange?, askPermission: () -> Unit) {
        when (state.phase) {
            DictationPhase.Listening -> {
                dispatch(DictationEvent.Stop)
                recognizer?.stopListening()
            }
            DictationPhase.Finishing -> Unit
            DictationPhase.Idle -> {
                val start = DictationEvent.Start(text, selection?.first, selection?.last?.plus(1))
                if (hasPermission()) begin(start) else {
                    pendingStart = start
                    askPermission()
                }
            }
        }
    }

    internal fun permissionAnswered(granted: Boolean, shouldShowRationale: Boolean) {
        val start = pendingStart.also { pendingStart = null }
        if (granted && start != null) begin(start) else if (!granted) denial = micDenial(shouldShowRationale)
    }

    /** The person typed, or sent: keep what was heard, stop listening. */
    fun cancel() {
        if (!state.active) return
        dispatch(DictationEvent.Cancel)
        recognizer?.cancel()
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    private fun begin(start: DictationEvent.Start) {
        dispatch(start)
        if (!startRecognizer()) dispatch(DictationEvent.Failed(DictationFailure.Other))
    }

    /**
     * Recognizers are one-shot, so each session gets a fresh one. Creating it here, on the
     * main thread, is what `SpeechRecognizer` demands of every call.
     */
    private fun startRecognizer(): Boolean {
        release()
        val created = when (choice) {
            RecognizerChoice.OnDevice ->
                if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else null
            RecognizerChoice.Standard -> SpeechRecognizer.createSpeechRecognizer(context)
            RecognizerChoice.None -> null
        } ?: return false
        created.setRecognitionListener(listener)
        recognizer = created
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            // Harmless to the on-device engine; the standard one uses it to avoid the network.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        return runCatching { created.startListening(intent) }.isSuccess
    }

    private fun dispatch(event: DictationEvent) {
        state = reduceDictation(state, event)
        state.edit?.let { onText(it.text, it.caret) }
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            firstResult(partialResults)?.let { dispatch(DictationEvent.Partial(it)) }
        }

        override fun onResults(results: Bundle?) {
            dispatch(DictationEvent.Final(firstResult(results).orEmpty()))
        }

        override fun onError(error: Int) {
            if (state.active && shouldFallBack(choice, error, standardAvailable)) {
                // The on-device engine lacks the language: the system's has it. Stay on
                // the standard one from here on, and begin again without a word.
                choice = RecognizerChoice.Standard
                if (startRecognizer()) return
            }
            dispatch(DictationEvent.Failed(classifyRecognizerError(error)))
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * The mic. Grey at rest, red and pulsing while it listens, dimmed while it finishes.
 * Draws nothing where the phone has no recognizer. [selection] is the box's selection at
 * the moment of the tap, or null to append.
 */
@Composable
fun DictationButton(
    dictation: Dictation,
    text: String,
    selection: IntRange?,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 40.dp,
) {
    if (!dictation.available) return
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Read after the refusal: it is only then that "show a rationale" tells a
        // second chance from a permanent no.
        val rationale = context.findActivity()?.let {
            androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO)
        } ?: false
        dictation.permissionAnswered(granted, rationale)
    }
    val phase = dictation.state.phase
    val listening = phase == DictationPhase.Listening

    val pulse = rememberInfiniteTransition(label = "mic")
    val ring by pulse.animateFloat(
        initialValue = 0.7f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "ring",
    )
    val colour = when (phase) {
        DictationPhase.Listening -> tgx.red
        DictationPhase.Finishing -> tgx.textFaint
        DictationPhase.Idle -> tgx.textMuted
    }

    val halo = tgx.red.copy(alpha = 0.22f)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (listening) {
            Canvas(Modifier.size(size).scale(ring)) { drawCircle(halo) }
        }
        IconButton(
            onClick = { dictation.tap(text, selection) { permission.launch(Manifest.permission.RECORD_AUDIO) } },
            enabled = phase != DictationPhase.Finishing,
            modifier = Modifier
                .size(size)
                .semantics { contentDescription = if (listening) "Stop dictation" else "Dictate" },
        ) { MicGlyph(colour) }
    }

    dictation.denial?.let { denial ->
        MicDeniedDialog(
            denial = denial,
            onRetry = {
                dictation.denial = null
                permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDismiss = { dictation.denial = null },
            onSettings = {
                dictation.denial = null
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }
}

/**
 * Said once, after a refusal, and in the app's own words: the system's prompt says
 * "record audio" and nothing of what for.
 */
@Composable
private fun MicDeniedDialog(denial: MicDenial, onRetry: () -> Unit, onSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Microphone needed") },
        text = {
            Text(
                "Dictation turns what you say into text in the message box, using Android's speech " +
                    "recognizer (on the phone itself where it can). TGXCode only listens while the " +
                    "mic is red, and never records or keeps the audio." + if (denial == MicDenial.OpenSettings) {
                    " Microphone access is blocked, so it has to be allowed in the app's settings."
                } else {
                    ""
                },
            )
        },
        confirmButton = {
            TextButton(onClick = if (denial == MicDenial.OpenSettings) onSettings else onRetry) {
                Text(if (denial == MicDenial.OpenSettings) "Open settings" else "Allow microphone")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/** A microphone, drawn: the icon set in use has none, and an icon library is a poor trade for one glyph. */
@Composable
private fun MicGlyph(colour: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = this.size.width
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
        // The capsule.
        drawRoundRect(
            colour,
            topLeft = Offset(w * 0.36f, w * 0.04f),
            size = Size(w * 0.28f, w * 0.54f),
            cornerRadius = CornerRadius(w * 0.14f),
        )
        // The cradle around it, the stem, and the foot.
        drawArc(
            colour, startAngle = 0f, sweepAngle = 180f, useCenter = false,
            topLeft = Offset(w * 0.22f, w * 0.22f), size = Size(w * 0.56f, w * 0.5f), style = stroke,
        )
        drawLine(colour, Offset(w * 0.5f, w * 0.72f), Offset(w * 0.5f, w * 0.92f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(colour, Offset(w * 0.36f, w * 0.94f), Offset(w * 0.64f, w * 0.94f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
