package dev.pocketbucket.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun ConnectionScreen(
    busy: Boolean, connect: (String, String, String, Boolean) -> Unit, clear: () -> Unit,
) {
    // Credentials must never survive through Compose saved state.
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(false) }
    var secret by remember(token) { mutableStateOf("") }
    val usernameFocus = remember { FocusRequester() }
    val secretFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val ready = !busy && server.isNotBlank() && secret.isNotEmpty() && (token || username.isNotBlank())
    val submit: () -> Unit = {
        focus.clearFocus()
        if (ready) connect(server, username, secret, token)
    }

    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 464.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Glyph.Bucket, null, Modifier.size(44.dp).background(colors.primary, ButtonShape).padding(8.dp),
                    tint = colors.onPrimary)
                Text("PocketBucket", style = type.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text("Connect to Bitbucket Data Center", Modifier.padding(top = 16.dp).semantics { heading() },
                style = type.titleMedium)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                server, { server = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                shape = ButtonShape, label = { Text("HTTPS server URL") },
                placeholder = { Text("https://code.example.org/bitbucket") },
                supportingText = { Text("Connect to your work VPN if required.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = {
                    if (token) secretFocus.requestFocus() else usernameFocus.requestFocus()
                }),
            )
            Spacer(Modifier.height(16.dp))
            SignInMethod(token, enabled = !busy) {
                focus.clearFocus()
                token = it
            }
            if (!token) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    username, { username = it }, Modifier.fillMaxWidth().focusRequester(usernameFocus),
                    enabled = !busy, singleLine = true, shape = ButtonShape, label = { Text("Username") },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { secretFocus.requestFocus() }),
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                secret, { secret = it }, Modifier.fillMaxWidth().focusRequester(secretFocus),
                enabled = !busy, singleLine = true, shape = ButtonShape,
                label = { Text(if (token) "Personal access token" else "Password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = submit, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = ButtonShape, enabled = ready) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) "Connecting…" else "Connect", fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Glyph.Lock, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Text("After sign-in, your credentials are stored securely on this device.",
                    style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            DividerLine()
            TextButton(onClick = {
                focus.clearFocus()
                secret = ""
                clear()
            }, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Remove saved connection", textAlign = TextAlign.Center)
            }
            Text("Unofficial client. Not affiliated with Atlassian. Bitbucket Cloud is not supported.",
                Modifier.fillMaxWidth(), style = type.bodySmall, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun SignInMethod(token: Boolean, enabled: Boolean, onSelect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainer, ButtonShape).padding(3.dp)) {
        for (useToken in listOf(false, true)) {
            val selected = token == useToken
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
                    .selectable(selected, enabled = enabled, role = Role.Tab, onClick = { onSelect(useToken) })
                    .heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (useToken) "Token" else "Account", style = type.labelLarge,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center)
            }
        }
    }
}
