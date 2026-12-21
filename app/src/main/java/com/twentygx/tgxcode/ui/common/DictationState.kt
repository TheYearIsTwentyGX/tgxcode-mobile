package com.twentygx.tgxcode.ui.common

/**
 * The pure half of dictation: what a spoken sentence does to a text box, and the
 * start / partial / final / error / stop machine that decides when it does it.
 *
 * `SpeechRecognizer` is a callback soup — partial results that replace one another, a
 * final result that arrives *after* stop is asked for, an error that is sometimes just
 * silence — so the rules live here as plain functions the JVM can test, and the
 * Android half ([rememberDictation]) only translates callbacks into [DictationEvent]s.
 */

/** A box's contents and where its caret goes. The same shape a `TextFieldValue` carries. */
data class Merged(val text: String, val caret: Int)

/**
 * Put [spoken] between [before] and [after], the two halves of the box around the
 * cursor when dictation began.
 *
 * Recognizers return a bare phrase, so the spaces are ours to add: one on each side
 * where a word would otherwise be glued on, none where the neighbour is already
 * whitespace — or, after the phrase, a closing mark that belongs against it. The caret
 * lands after the phrase and the space that follows it, so typing carries straight on.
 * Merging again from the same halves with a longer phrase gives a longer result, which
 * is what lets partial results *replace* each other instead of piling up.
 */
fun mergeAtCursor(before: String, spoken: String, after: String): Merged {
    val phrase = spoken.trim()
    if (phrase.isEmpty()) return Merged(before + after, before.length)
    val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
    val trail = if (after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in CLOSERS) " " else ""
    return Merged(before + lead + phrase + trail + after, before.length + lead.length + phrase.length + trail.length)
}

/** Characters that sit against the word before them, so no space goes in front. */
private const val CLOSERS = ".,;:!?)]}"

/** What the recognizer is doing, from the person's side of the mic. */
enum class DictationPhase {
    Idle,

    /** The mic is open and words are coming in. */
    Listening,

    /**
     * Stop was tapped and the recognizer is finishing what it has heard. `stopListening`
     * is not instant: the final result still arrives, so the box must stay claimed
     * until it does or a late result would land in a box that has moved on.
     */
    Finishing,
}

/** Why a recognition ended without a result, reduced to what the person is told. */
enum class DictationFailure(val notice: String?) {
    /** Nothing was said, or nothing was understood; [reduceDictation] words it, if at all. */
    NoSpeech(null),
    Busy("The speech recognizer is busy. Try again in a moment."),
    Network("Speech recognition needs a connection on this phone."),
    Language("This phone has no speech model for your language."),
    Permission("Microphone access was turned off."),
    Other("Dictation stopped unexpectedly."),
}

sealed interface DictationEvent {
    /**
     * The mic button was tapped while idle. [selStart]..[selEnd] is the box's selection,
     * or null where there is none to speak of (the New-session prompt), which appends.
     */
    data class Start(val text: String, val selStart: Int?, val selEnd: Int?) : DictationEvent

    /** The recognizer's best guess so far; each one replaces the last. */
    data class Partial(val spoken: String) : DictationEvent

    /** The recognizer is done and this is what it settled on. */
    data class Final(val spoken: String) : DictationEvent

    /** The mic button was tapped while listening. */
    data object Stop : DictationEvent

    data class Failed(val failure: DictationFailure) : DictationEvent

    /** The person typed, sent, or left: whatever has been heard stays, and listening ends. */
    data object Cancel : DictationEvent
}

/**
 * Dictation's whole state. [before] and [after] are the box around the cursor at the
 * moment of Start — held fixed so that every partial result is merged from the same
 * place, and so a result that arrives late cannot drift to wherever the caret has gone.
 */
data class DictationState(
    val phase: DictationPhase = DictationPhase.Idle,
    val before: String = "",
    val after: String = "",
    /** The latest partial or final phrase; empty until something is heard. */
    val heard: String = "",
    /** A sentence for the person, set when a session ends badly. Cleared by the next Start. */
    val notice: String? = null,
    /**
     * The contents the box should now have, set only by the event that changed them.
     * The caller applies it and moves on; it is not a second copy of the text to keep.
     */
    val edit: Merged? = null,
) {
    val active: Boolean get() = phase != DictationPhase.Idle

    /** The status line while dictating or after a failure, or null when there is nothing to say. */
    val status: String?
        get() = when (phase) {
            DictationPhase.Listening -> "Listening…"
            DictationPhase.Finishing -> "Finishing…"
            DictationPhase.Idle -> notice
        }
}

/**
 * One step of the machine. Events that make no sense in the current phase — a late
 * partial after Cancel, a second Start — are ignored rather than trusted, because a
 * recognizer's callbacks are not ordered with the UI's.
 */
fun reduceDictation(state: DictationState, event: DictationEvent): DictationState = when (event) {
    is DictationEvent.Start ->
        if (state.active) state.copy(edit = null) else {
            val start = event.selStart?.coerceIn(0, event.text.length) ?: event.text.length
            val end = event.selEnd?.coerceIn(0, event.text.length) ?: event.text.length
            DictationState(
                phase = DictationPhase.Listening,
                // A selection is replaced by what is said, as typing over it would.
                before = event.text.substring(0, minOf(start, end)),
                after = event.text.substring(maxOf(start, end)),
            )
        }

    is DictationEvent.Partial ->
        if (!state.active) state.copy(edit = null) else heardNow(state, event.spoken, state.phase)

    is DictationEvent.Final ->
        // An empty final after a good partial keeps the partial: engines do send both.
        if (!state.active) state.copy(edit = null)
        else heardNow(state, event.spoken.ifBlank { state.heard }, DictationPhase.Idle)

    DictationEvent.Stop ->
        if (state.phase == DictationPhase.Listening) state.copy(phase = DictationPhase.Finishing, edit = null)
        else state.copy(edit = null)

    is DictationEvent.Failed ->
        if (!state.active) state.copy(edit = null) else state.copy(
            phase = DictationPhase.Idle,
            // Silence after something was heard is just the end of the sentence.
            notice = when (event.failure) {
                DictationFailure.NoSpeech -> "Didn't catch that.".takeIf { state.heard.isBlank() }
                else -> event.failure.notice
            },
            edit = null,
        )

    DictationEvent.Cancel -> state.copy(phase = DictationPhase.Idle, notice = null, edit = null)
}

/** [state] having heard [spoken], moving to [phase], with the box's new contents. */
private fun heardNow(state: DictationState, spoken: String, phase: DictationPhase): DictationState =
    state.copy(
        phase = phase,
        heard = spoken,
        edit = mergeAtCursor(state.before, spoken, state.after),
    )

// ------------------------------------------------------------------ engine choice

/** Which recognizer to ask for. */
enum class RecognizerChoice { OnDevice, Standard, None }

/**
 * The on-device recognizer where there is one — audio that never leaves the phone, and
 * no wait for a network — otherwise the system's default, otherwise nothing and the
 * button is not drawn. `createOnDeviceSpeechRecognizer` is API 31; the app's floor is 30.
 */
fun chooseRecognizer(sdk: Int, onDeviceAvailable: Boolean, standardAvailable: Boolean): RecognizerChoice = when {
    sdk >= 31 && onDeviceAvailable -> RecognizerChoice.OnDevice
    standardAvailable -> RecognizerChoice.Standard
    else -> RecognizerChoice.None
}

/**
 * An on-device recognizer without the person's language installed fails at the first
 * word, and the system recognizer would have handled it, so that one failure is worth a
 * quiet second try rather than an error.
 */
fun shouldFallBack(choice: RecognizerChoice, errorCode: Int, standardAvailable: Boolean): Boolean =
    choice == RecognizerChoice.OnDevice && standardAvailable &&
        (errorCode == ERROR_LANGUAGE_NOT_SUPPORTED || errorCode == ERROR_LANGUAGE_UNAVAILABLE)

/** `SpeechRecognizer.ERROR_*`, as plain constants so the mapping can be tested off-device. */
const val ERROR_NETWORK_TIMEOUT = 1
const val ERROR_NETWORK = 2
const val ERROR_NO_MATCH = 7
const val ERROR_RECOGNIZER_BUSY = 8
const val ERROR_INSUFFICIENT_PERMISSIONS = 9
const val ERROR_SPEECH_TIMEOUT = 6
const val ERROR_SERVER_DISCONNECTED = 11
const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
const val ERROR_LANGUAGE_UNAVAILABLE = 13

fun classifyRecognizerError(code: Int): DictationFailure = when (code) {
    ERROR_NO_MATCH, ERROR_SPEECH_TIMEOUT -> DictationFailure.NoSpeech
    ERROR_RECOGNIZER_BUSY -> DictationFailure.Busy
    ERROR_NETWORK, ERROR_NETWORK_TIMEOUT -> DictationFailure.Network
    ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> DictationFailure.Language
    ERROR_INSUFFICIENT_PERMISSIONS -> DictationFailure.Permission
    else -> DictationFailure.Other
}

// ------------------------------------------------------------------ permission

/** What to tell someone who refused the microphone. */
enum class MicDenial {
    /** The system will ask again; say why it matters. */
    AskAgain,

    /** "Don't ask again" (or twice refused): only Settings can grant it now. */
    OpenSettings,
}

/**
 * [shouldShowRationale] is `shouldShowRequestPermissionRationale` read *after* the
 * refusal: true means the system will still show its dialog next time, false after a
 * refusal means it will not.
 */
fun micDenial(shouldShowRationale: Boolean): MicDenial =
    if (shouldShowRationale) MicDenial.AskAgain else MicDenial.OpenSettings
