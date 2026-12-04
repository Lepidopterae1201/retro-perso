package code.name.monkey.retromusic.extensions

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.SeekBar
import code.name.monkey.retromusic.util.PreferenceUtil.materialYou
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputLayout

/**
 * Gives every control under this view the accent colour chosen in the settings.
 * Does nothing with Material You, which colours them itself.
 */
fun View.applyAccent() {
    if (materialYou) return
    when (this) {
        // Checked before MaterialButton and Button: a check box is also a button.
        is CheckBox -> addAccentColor()
        is MaterialButton -> applyAccentStyle()
        is SeekBar -> addAccentColor()
        is LinearProgressIndicator -> {
            setIndicatorColor(context.accentColor())
            trackColor = context.accentColor().addAlpha(0.2f)
        }
        is ProgressBar -> accentColor()
        is TextInputLayout -> {
            setTint(false)
            for (i in 0 until childCount) getChildAt(i).applyAccent()
        }
        is ViewGroup -> for (i in 0 until childCount) getChildAt(i).applyAccent()
    }
}

/** Keeps the button's kind: filled, outlined (possibly a toggle) or bare. */
private fun MaterialButton.applyAccentStyle() {
    val accent = context.accentColor()
    // The default of the list is the disabled colour: ask for the enabled one.
    val background = backgroundTintList
        ?.getColorForState(intArrayOf(android.R.attr.state_enabled), Color.TRANSPARENT)
        ?: Color.TRANSPARENT
    when {
        strokeWidth > 0 -> {
            accentOutlineColor()
            if (isCheckable) {
                backgroundTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(accent.addAlpha(0.25f), Color.TRANSPARENT)
                )
            }
        }
        Color.alpha(background) == 255 -> accentColor()
        else -> {
            setTextColor(accent)
            iconTint = ColorStateList.valueOf(accent)
            rippleColor = ColorStateList.valueOf(accent.addAlpha(0.2f))
        }
    }
}
