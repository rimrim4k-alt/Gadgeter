package top.wsdx233.gadgeter.ui.components

import android.graphics.Typeface
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsolePrompt
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess

/**
 * High-performance Sora Code Editor surface styled to match Gadgeter's
 * obsidian-titanium console aesthetic (hardware-accelerated rendering,
 * line numbers, pinch-to-zoom, and smooth scrolling for huge XML / Smali files).
 */
@Composable
fun SoraCodeSurface(
    code: String,
    modifier: Modifier = Modifier,
    height: Dp = 380.dp,
    editable: Boolean = false,
    wordWrap: Boolean = false,
    onTextChanged: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val bgArgb = ConsoleBackground.toArgb()
    val textArgb = ConsoleText.toArgb()
    val gutterTextArgb = ConsolePrompt.toArgb()
    val accentArgb = EmeraldSuccess.toArgb()
    val lineCurrentArgb = 0xFF1E242D.toInt()
    val dividerArgb = 0xFF282E38.toInt()
    val selectionArgb = EmeraldSuccess.copy(alpha = 0.28f).toArgb()

    val editor = remember {
        CodeEditor(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            val scheme = EditorColorScheme().apply {
                setColor(EditorColorScheme.WHOLE_BACKGROUND, bgArgb)
                setColor(EditorColorScheme.TEXT_NORMAL, textArgb)
                setColor(EditorColorScheme.LINE_NUMBER, gutterTextArgb)
                setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, bgArgb)
                setColor(EditorColorScheme.LINE_DIVIDER, dividerArgb)
                setColor(EditorColorScheme.CURRENT_LINE, lineCurrentArgb)
                setColor(EditorColorScheme.SELECTION_INSERT, accentArgb)
                setColor(EditorColorScheme.SELECTION_HANDLE, accentArgb)
                setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND, selectionArgb)
                setColor(EditorColorScheme.HIGHLIGHTED_DELIMITERS_FOREGROUND, accentArgb)
                setColor(EditorColorScheme.SCROLL_BAR_THUMB, dividerArgb)
                setColor(EditorColorScheme.SCROLL_BAR_THUMB_PRESSED, accentArgb)
            }
            colorScheme = scheme
            typefaceText = Typeface.MONOSPACE
            typefaceLineNumber = Typeface.MONOSPACE
            setTextSize(11.5f)
            isEditable = editable
            isWordwrap = wordWrap
            isLineNumberEnabled = true
            setPinLineNumber(true)
            isScalable = true
            setText(code)
        }
    }

    DisposableEffect(editor) {
        onDispose {
            runCatching { editor.release() }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        shape = RoundedCornerShape(14.dp),
        color = ConsoleBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        AndroidView(
            factory = { editor },
            update = { view ->
                view.isEditable = editable
                view.isWordwrap = wordWrap
                if (view.text.toString() != code) {
                    view.setText(code)
                }
                if (onTextChanged != null && editable) {
                    view.subscribeEvent(io.github.rosemoe.sora.event.ContentChangeEvent::class.java) { _, _ ->
                        onTextChanged(view.text.toString())
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(height)
        )
    }
}
