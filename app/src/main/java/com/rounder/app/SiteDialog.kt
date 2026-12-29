package com.rounder.app

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Asks for a website's address and, unless [name] is null, what to call it.
 * [other] is one more button, such as Remove.
 */
fun askForSite(
    context: Context,
    title: String,
    address: String,
    name: String?,
    other: Pair<Int, () -> Unit>?,
    onSave: (address: String, name: String) -> Unit,
): AlertDialog {
    val form = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(24), context.dp(12), context.dp(24), 0)
    }
    fun field(label: Int, value: String, hint: String, type: Int) = EditText(context).apply {
        id = label
        inputType = InputType.TYPE_CLASS_TEXT or type
        isSingleLine = true
        this.hint = hint
        setText(value)
        setSelection(value.length)
        form.addView(TextView(context).apply {
            setText(label)
            textSize = 14f
            setTextColor(white(0.62f))
            labelFor = label
            setPadding(context.dp(4), context.dp(12), 0, 0)
        })
        form.addView(this)
    }
    val addressField = field(R.string.address, address, "example.com", InputType.TYPE_TEXT_VARIATION_URI)
    val nameField = name?.let {
        field(R.string.name, it, context.getString(R.string.optional), InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            .apply { filters = arrayOf(InputFilter.LengthFilter(30)) }
    }

    val dialog = AlertDialog.Builder(context)
        .setTitle(title)
        .setView(form)
        .setPositiveButton(R.string.save, null)
        .setNegativeButton(android.R.string.cancel, null)
        .apply { if (other != null) setNeutralButton(other.first) { _, _ -> other.second() } }
        .create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    addressField.requestFocus()
    // Set here, so that a mistyped address keeps the dialog open.
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val url = webAddress(addressField.text.toString())
        if (url == null) {
            addressField.error = context.getString(R.string.bad_address)
            addressField.requestFocus()
        } else {
            dialog.dismiss()
            onSave(url, nameField?.text?.toString()?.trim().orEmpty().ifEmpty { siteName(url) })
        }
    }
    return dialog
}
