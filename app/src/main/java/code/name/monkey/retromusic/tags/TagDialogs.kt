package code.name.monkey.retromusic.tags

import android.content.Context
import android.text.InputType
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.extensions.colorButtons

/** Small dialog with one text field. */
internal fun Context.askText(
    title: Int,
    initial: String = "",
    multiline: Boolean = false,
    suggestions: List<String> = emptyList(),
    onText: (String) -> Unit
) {
    val context = this
    val input: EditText = if (suggestions.isEmpty()) {
        EditText(context)
    } else {
        android.widget.AutoCompleteTextView(context).apply {
            threshold = 1
            setAdapter(
                ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, suggestions)
            )
        }
    }
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
    input.setText(initial)
    input.setHint(title)
    val padding = (20 * resources.displayMetrics.density).toInt()
    val container = FrameLayout(context).apply {
        setPadding(padding, padding / 2, padding, 0)
        addView(input)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val text = input.text.toString().trim()
            if (text.isNotEmpty()) onText(text)
        }
        .create()
        .colorButtons()
        .show()
}
