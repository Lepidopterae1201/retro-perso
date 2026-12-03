package code.name.monkey.retromusic.tags

import android.content.Context
import android.widget.EditText
import android.widget.FrameLayout
import code.name.monkey.retromusic.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Asks for separators; an empty answer means "do not split", [onReset] restores the default. */
fun Context.askSeparators(
    title: String,
    current: String,
    onReset: () -> Unit,
    onChosen: (String) -> Unit
) {
    val input = EditText(this).apply { setText(current) }
    val padding = (20 * resources.displayMetrics.density).toInt()
    val container = FrameLayout(this).apply {
        setPadding(padding, 0, padding, 0)
        addView(input)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(R.string.separators_help)
        .setView(container)
        .setNeutralButton(R.string.separators_reset) { _, _ -> onReset() }
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> onChosen(input.text.toString().trim()) }
        .show()
}
