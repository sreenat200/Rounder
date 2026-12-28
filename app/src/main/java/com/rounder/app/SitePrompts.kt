package com.rounder.app

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PopupPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

/** GeckoView leaves drawing drop-downs and alerts to the app. These are plain system dialogs. */
class SitePrompts(private val activity: Activity) : PromptDelegate {

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt) =
        dialog(prompt, prompt.message) { _ -> setPositiveButton(android.R.string.ok, null) }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) =
        dialog(prompt, prompt.message) { done ->
            setPositiveButton(android.R.string.ok) { _, _ -> done(prompt.confirm(ButtonPrompt.Type.POSITIVE)) }
            setNegativeButton(android.R.string.cancel) { _, _ -> done(prompt.confirm(ButtonPrompt.Type.NEGATIVE)) }
        }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt) =
        dialog(prompt, prompt.message) { done ->
            val input = EditText(activity).apply { setText(prompt.defaultValue) }
            setView(input)
            setPositiveButton(android.R.string.ok) { _, _ -> done(prompt.confirm(input.text.toString())) }
            setNegativeButton(android.R.string.cancel, null)
        }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse> {
        // Option groups become one flat list.
        val choices = prompt.choices.flatMap { it.items?.toList() ?: listOf(it) }.filter { !it.separator }
        val labels = choices.map { it.label }.toTypedArray<CharSequence>()
        // A dialog shows either a message or a list, so the message becomes the title.
        return dialog(prompt, null) { done ->
            setTitle(prompt.title ?: prompt.message)
            if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
                val picked = BooleanArray(choices.size) { choices[it].selected }
                setMultiChoiceItems(labels, picked) { _, i, on -> picked[i] = on }
                setPositiveButton(android.R.string.ok) { _, _ ->
                    done(prompt.confirm(choices.filterIndexed { i, _ -> picked[i] }.map { it.id }.toTypedArray()))
                }
            } else {
                setSingleChoiceItems(labels, choices.indexOfFirst { it.selected }) { box, i ->
                    if (!choices[i].disabled) {
                        done(prompt.confirm(choices[i].id))
                        box.dismiss()
                    }
                }
            }
        }
    }

    /** Only asked about pop-ups nobody tapped for. Sign-in windows follow a tap, so they still open. */
    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse> =
        GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))

    private fun dialog(
        prompt: BasePrompt,
        message: String?,
        build: AlertDialog.Builder.(done: (PromptResponse) -> Unit) -> Unit,
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        if (activity.isFinishing) return GeckoResult.fromValue(prompt.dismiss())
        AlertDialog.Builder(activity)
            .setTitle(prompt.title)
            .setMessage(message)
            .apply { build { if (!prompt.isComplete) result.complete(it) } }
            .setOnDismissListener { if (!prompt.isComplete) result.complete(prompt.dismiss()) }
            .show()
        return result
    }
}
