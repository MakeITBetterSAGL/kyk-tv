package app.kyktv.player

import android.view.KeyEvent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.VisualTransformation

@Composable
internal fun RemoteTextField(
    tv: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) {
        if (editing) {
            withFrameNanos {}
            keyboard?.show()
        }
    }
    val remoteModifier = if (!tv) modifier else modifier
        .onFocusChanged { if (!it.hasFocus) editing = false }
        .onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            val activate = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (activate && enabled && !editing) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) editing = true
                true
            } else false
        }
    OutlinedTextField(value, onValueChange, remoteModifier, enabled = enabled, readOnly = tv && !editing,
        singleLine = singleLine, label = label, placeholder = placeholder, trailingIcon = trailingIcon,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions)
}
