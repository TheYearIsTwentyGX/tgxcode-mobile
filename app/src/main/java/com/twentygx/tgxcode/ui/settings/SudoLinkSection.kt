package com.twentygx.tgxcode.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.data.sudo.SudoLinkState
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.OnOrange
import com.twentygx.tgxcode.ui.theme.Orange
import com.twentygx.tgxcode.ui.theme.Pill
import com.twentygx.tgxcode.ui.theme.tgx
import java.text.DateFormat
import java.util.Date

/** The link form's own progress and last outcome. Holds no code and no key. */
data class SudoLinkUi(val busy: Boolean = false, val note: String? = null, val ok: Boolean = false)

/**
 * Settings › Sudo on the phone: link it to the password saved on the computer with the
 * one-time code the computer shows, see the link, and forget it.
 *
 * Linking starts at the computer — Settings › Sudo › Link a phone…, then Show a code —
 * because only a window that holds the password can make a code. The phone never sees
 * the password, and its key is never shown here: there is nothing to copy.
 *
 * The code is held in `remember`, not `rememberSaveable`, so it is never written into
 * the saved-state Bundle, and it is emptied once it is sent.
 *
 * @param allowRemote `sudo.allowRemote` from prefs; null until read.
 */
@Composable
fun SudoLinkSection(
    state: SudoLinkState,
    ui: SudoLinkUi,
    allowRemote: Boolean?,
    onLink: (code: String, label: String) -> Unit,
    onForget: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = tgx
    LaunchedEffect(Unit) { onRefresh() }

    // Folded when the phone is linked and nothing about the link needs a look; the
    // header's own choice lasts as long as this screen.
    val health = SectionRules.sudo(state, allowRemote)
    var chosen by remember { mutableStateOf<Boolean?>(null) }
    val open = SectionRules.expanded(health, chosen)

    CollapsibleSection(
        title = "Sudo",
        summary = state.link?.let { "Linked as “${it.label}”" } ?: "Not linked",
        health = health,
        expanded = open,
        onToggle = { chosen = !open },
        modifier = Modifier.padding(top = 8.dp),
    ) {
        val link = state.link
        if (link != null) {
            Text(
                "This phone is linked as “${link.label}”, since " +
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(link.linkedAt)) +
                    ". It can approve an agent's sudo with a one-second hold, using the password " +
                    "saved on the computer. The password never comes to the phone.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
            state.device?.lockedUntil?.let {
                Text(
                    "Locked until " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) +
                        " after five wrong keys for this phone. Someone may be trying keys; check " +
                        "Settings › Sudo on the computer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.red,
                )
            }
            if (allowRemote == false) {
                Text(
                    "Phone approval is off on the computer, so this phone can only deny for now. " +
                        "Turn on Settings › Sudo › Let a linked phone approve there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.yellow,
                )
            }
            TextButton(onClick = onForget, enabled = !ui.busy) {
                Text("Forget on this phone", color = colors.red)
            }
        } else {
            state.dropped?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Orange) }
            state.otherBridge?.let {
                Text(
                    "This phone was linked on another bridge (${it.origin}). Link it again for this one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.yellow,
                )
            }
            Text(
                "Link this phone to approve an agent's sudo from here. On the computer, open " +
                    "Settings › Sudo, choose Link a phone…, then Show a code. Type the eight " +
                    "characters below within five minutes.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
            if (allowRemote == false) {
                Text(
                    "Phone approval is off on the computer. Turn on Settings › Sudo › Let a linked " +
                        "phone approve there first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.yellow,
                )
            }
            var code by remember { mutableStateOf("") }
            var label by remember { mutableStateOf(defaultLabel()) }
            val canLink = !ui.busy && code.count { it.isLetterOrDigit() } == 8
            val link = {
                if (canLink) {
                    onLink(code, label)
                    code = ""
                }
            }
            OutlinedTextField(
                value = code,
                onValueChange = { code = formatCode(it) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Metrics.FieldHeight),
                singleLine = true,
                label = { Text("Code from the computer") },
                placeholder = { Text("XXXX-XXXX") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { link() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(60) },
                modifier = Modifier.fillMaxWidth().heightIn(min = Metrics.FieldHeight),
                singleLine = true,
                label = { Text("Name for this phone, shown on the computer") },
                textStyle = MaterialTheme.typography.bodyMedium,
            )
            Button(
                onClick = { link() },
                enabled = canLink,
                shape = Pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Orange,
                    contentColor = OnOrange,
                    disabledContainerColor = colors.s4,
                    disabledContentColor = colors.textFaint,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = Metrics.TouchTarget),
            ) { Text(if (ui.busy) "Linking…" else "Link this phone") }
        }

        ui.note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = if (ui.ok) colors.green else colors.red)
        }
    }
}

private fun defaultLabel(): String =
    listOfNotNull(Build.MANUFACTURER?.replaceFirstChar { it.uppercase() }, Build.MODEL)
        .distinct().joinToString(" ").ifBlank { "Phone" }.take(60)

/** Upper case, letters and digits only, with the computer's hyphen after the fourth. */
internal fun formatCode(input: String): String {
    val raw = input.uppercase().filter { it.isLetterOrDigit() }.take(8)
    return if (raw.length > 4) raw.take(4) + "-" + raw.drop(4) else raw
}
