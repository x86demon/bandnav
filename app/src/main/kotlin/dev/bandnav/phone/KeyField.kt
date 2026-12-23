package dev.bandnav.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The user's key for one service: hidden unless asked for, and tried with one request. */
@Composable
fun KeyField(keys: Keys, provider: Provider, test: suspend (Provider, String) -> String) = Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
    // Not saved with the state of the screen, so the key has one place only.
    var key by remember(provider) { mutableStateOf(keys[provider]) }
    var shown by remember(provider) { mutableStateOf(false) }
    var result by remember(provider) { mutableStateOf<String?>(null) }
    var work by remember(provider) { mutableStateOf<Job?>(null) }
    var testing by remember(provider) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        key,
        {
            key = Keys.clean(it)
            keys[provider] = key
            work?.cancel()
            testing = false
            result = null
        },
        Modifier.fillMaxWidth(), singleLine = true, textStyle = Type.body, shape = RoundedCornerShape(16.dp), label = { Text("${provider.title} key") },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton({ shown = !shown }) { Text(if (shown) "Hide" else "Show", style = Type.strong) } },
    )
    QuietButton(if (testing) "Testing" else "Test", modifier = Modifier.fillMaxWidth(), enabled = !testing) {
        testing = true
        result = null
        work = scope.launch {
            result = test(provider, key)
            testing = false
        }
    }
    result?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.small) }
}
