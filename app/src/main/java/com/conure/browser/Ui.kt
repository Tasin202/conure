// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)

fun Context.rounded(fill: Int, radius: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

/** Adds a touch ripple on top of an optional background. */
fun Context.pressable(background: GradientDrawable?, radius: Int = 16): RippleDrawable {
    val mask = rounded(-1, radius)
    return RippleDrawable(ColorStateList.valueOf(0x33808080), background, mask)
}

fun Context.label(
    value: CharSequence,
    size: Float = 15f,
    colorId: Int = R.color.text,
    bold: Boolean = false,
    lines: Int = 0
): TextView = TextView(this).apply {
    text = value
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    setTextColor(color(colorId))
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    if (lines > 0) {
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }
}

fun Context.iconButton(icon: Int, description: String, onClick: (View) -> Unit): ImageButton =
    ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color(R.color.text))
        background = pressable(null, 24)
        contentDescription = description
        scaleType = ImageView.ScaleType.CENTER
        setOnClickListener(onClick)
    }

fun Context.column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun lp(width: Int = MATCH, height: Int = WRAP, weight: Float = 0f): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(width, height, weight)

class Field(val label: String, val value: String, val isUrl: Boolean = false)

/** A small form dialog. The callback receives the trimmed values in field order. */
fun Context.form(title: String, fields: List<Field>, onSave: (List<String>) -> Unit) {
    val body = column().apply { setPadding(dp(24), dp(8), dp(24), 0) }
    val inputs = fields.map { field ->
        EditText(this).apply {
            hint = field.label
            setText(field.value)
            isSingleLine = true
            if (field.isUrl) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }.also { body.addView(it, lp()) }
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(body)
        .setPositiveButton("Save") { _, _ -> onSave(inputs.map { it.text.toString().trim() }) }
        .setNegativeButton("Cancel", null)
        .show()
}

fun Context.confirm(title: String, message: String, action: String, onYes: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(action) { _, _ -> onYes() }
        .setNegativeButton("Cancel", null)
        .show()
}

fun Context.choose(title: String, options: List<Pair<String, () -> Unit>>) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setItems(options.map { it.first as CharSequence }.toTypedArray()) { _, index -> options[index].second() }
        .show()
}
