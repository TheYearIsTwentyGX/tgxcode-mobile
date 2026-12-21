package com.twentygx.tgxcode.service

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What is in front of the user: whether the app is on screen at all, and which
 * conversation is up. The foreground service reads it to hold an ask's notification back
 * when the card is already showing.
 *
 * [openSession] comes from the conversation *screen* coming and going, not from
 * `BridgeRepository.conversation`: leaving by the system back gesture does not close the
 * repository's conversation, so that stays set on the sessions list.
 */
object Presence {
    private val _foreground = MutableStateFlow(false)
    val foreground: StateFlow<Boolean> = _foreground.asStateFlow()

    private val _openSession = MutableStateFlow<String?>(null)
    val openSession: StateFlow<String?> = _openSession.asStateFlow()

    /** Once, from `Application.onCreate` — the main thread, where the observer must be added. */
    fun start() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { _foreground.value = true }
            override fun onStop(owner: LifecycleOwner) { _foreground.value = false }
        })
    }

    fun opened(sessionId: String) { _openSession.value = sessionId }

    /** Only clears if [sessionId] is still the one up, so a late leave cannot undo the next open. */
    fun left(sessionId: String) { _openSession.compareAndSet(sessionId, null) }
}
