package com.rounder.browser

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.text.InputType
import android.widget.GridLayout
import android.widget.TimePicker
import android.widget.DatePicker
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.*

/** The questions a page can ask: alerts, sign-ins, lists, dates, files, and offers to fill in or save details. */
class Prompts(private val tab: Tab) : PromptDelegate {
    private val site get() = siteOf(tab.url)

    /**
     * Shows a dialog and completes with the answer it gives, or as dismissed. An answer that comes later,
     * after another screen, calls [later] first so that closing the dialog doesn't count as a no.
     */
    private fun dialog(
        prompt: BasePrompt, title: String?, message: String? = null,
        build: AlertDialog.Builder.(ui: MainActivity, done: (PromptResponse) -> Unit, later: () -> Unit) -> Unit,
    ): GeckoResult<PromptResponse> {
        val ui = Browser.ui?.takeUnless { it.isFinishing } ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        var settled = false
        val dialog = AlertDialog.Builder(ui).setTitle(title?.ifBlank { null }).setMessage(message?.ifBlank { null })
            .apply { build(ui, { settled = true; result.complete(it) }, { settled = true }) }
            .setOnDismissListener { if (!settled) result.complete(prompt.dismiss()) }
            .show()
        prompt.delegate = object : PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) = dialog.dismiss()
        }
        return result
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt) =
        dialog(prompt, "$site says", prompt.message) { _, _, _ -> setPositiveButton("OK", null) }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) = dialog(prompt, "$site asks", prompt.message) { _, done, _ ->
        setPositiveButton("OK") { _, _ -> done(prompt.confirm(ButtonPrompt.Type.POSITIVE)) }
        setNegativeButton("Cancel") { _, _ -> done(prompt.confirm(ButtonPrompt.Type.NEGATIVE)) }
    }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt) = dialog(prompt, "$site asks", prompt.message) { ui, done, _ ->
        val input = ui.field("", prompt.defaultValue.orEmpty())
        setView(ui.framed(input))
        setPositiveButton("OK") { _, _ -> done(prompt.confirm(input.text.toString())) }
        setNegativeButton("Cancel", null)
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt): GeckoResult<PromptResponse> {
        val options = prompt.authOptions
        val onlyPassword = options.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        val proxy = options.flags and AuthPrompt.AuthOptions.Flags.PROXY != 0
        val wrong = options.flags and AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED != 0
        return dialog(prompt, if (proxy) "The proxy needs a sign-in" else "Sign in to " + siteOf(options.uri ?: tab.url), if (wrong) "That wasn't right. Try again." else null) { ui, done, _ ->
            val user = ui.field("User name", options.username.orEmpty())
            val password = ui.field("Password", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            setView(ui.framed(*if (onlyPassword) arrayOf(password) else arrayOf(user, password)))
            setPositiveButton("Sign in") { _, _ ->
                done(if (onlyPassword) prompt.confirm(password.text.toString()) else prompt.confirm(user.text.toString(), password.text.toString()))
            }
            setNegativeButton("Cancel", null)
        }
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt): GeckoResult<PromptResponse> {
        // Option groups become one flat list.
        val choices = prompt.choices.flatMap { it.items?.toList() ?: listOf(it) }.filter { !it.separator }
        val labels = choices.map { it.label }.toTypedArray<CharSequence>()
        // A dialog shows either a message or a list, so the message becomes the title.
        return dialog(prompt, prompt.title ?: prompt.message) { _, done, _ ->
            if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
                val picked = BooleanArray(choices.size) { choices[it].selected }
                setMultiChoiceItems(labels, picked) { _, i, on -> picked[i] = on }
                setPositiveButton("Done") { _, _ -> done(prompt.confirm(choices.filterIndexed { i, _ -> picked[i] }.map { it.id }.toTypedArray())) }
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

    override fun onColorPrompt(session: GeckoSession, prompt: ColorPrompt) = dialog(prompt, "Choose a colour") { ui, done, _ ->
        val input = ui.field("#rrggbb", prompt.defaultValue.orEmpty())
        val grid = GridLayout(ui).apply { columnCount = 6 }
        val offered = prompt.predefinedValues.orEmpty().toList().ifEmpty { COLOURS }
        for (colour in offered.take(30)) {
            val value = runCatching { Color.parseColor(colour) }.getOrNull() ?: continue
            grid.addView(android.view.View(ui).apply {
                background = rounded(value, ui.dp(20f), ui.dp(1), Look.now.line)
                contentDescription = colour
                setOnClickListener { input.setText(colour) }
            }, GridLayout.LayoutParams().apply { width = ui.dp(36); height = ui.dp(36); setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4)) })
        }
        setView(ui.framed(grid, input))
        setPositiveButton("Choose") { _, _ ->
            val chosen = input.text.toString().trim().lowercase()
            done(if (Regex("#[0-9a-f]{6}").matches(chosen)) prompt.confirm(chosen) else prompt.dismiss())
        }
        setNegativeButton("Cancel", null)
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        var answered = false
        fun answer(value: String?) {
            if (answered) return
            answered = true
            result.complete(if (value == null) prompt.dismiss() else prompt.confirm(value))
        }
        val old = prompt.defaultValue.orEmpty()
        val time = runCatching { LocalTime.parse(old.substringAfter("T")) }.getOrDefault(LocalTime.now())
        fun askTime(then: (String) -> Unit) {
            var chosen: String? = null
            TimePickerDialog(ui, { _: TimePicker, hour, minute -> chosen = "%02d:%02d".format(hour, minute) }, time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(ui))
                .apply { setOnDismissListener { chosen?.let(then) ?: answer(null) } }.show()
        }
        if (prompt.type == DateTimePrompt.Type.TIME) return result.also { askTime(::answer) }
        val day = when (prompt.type) {
            DateTimePrompt.Type.MONTH -> runCatching { YearMonth.parse(old).atDay(1) }.getOrNull()
            DateTimePrompt.Type.WEEK -> runCatching { LocalDate.parse("$old-1", DateTimeFormatter.ISO_WEEK_DATE) }.getOrNull()
            else -> runCatching { LocalDate.parse(old.substringBefore("T")) }.getOrNull()
        } ?: LocalDate.now()
        var chosen: LocalDate? = null
        DatePickerDialog(ui, { _: DatePicker, year, month, date -> chosen = LocalDate.of(year, month + 1, date) }, day.year, day.monthValue - 1, day.dayOfMonth).apply {
            fun limit(value: String?) = runCatching { LocalDate.parse(value.orEmpty().substringBefore("T")).toEpochDay() * 86_400_000L }.getOrNull()
            limit(prompt.minValue)?.let { datePicker.minDate = it }
            limit(prompt.maxValue)?.let { datePicker.maxDate = it }
            setOnDismissListener {
                val date = chosen ?: return@setOnDismissListener answer(null)
                when (prompt.type) {
                    DateTimePrompt.Type.MONTH -> answer(YearMonth.from(date).toString())
                    DateTimePrompt.Type.WEEK -> answer("%d-W%02d".format(date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)))
                    DateTimePrompt.Type.DATETIME_LOCAL -> askTime { answer("${date}T$it") }
                    else -> answer(date.toString())
                }
            }
        }.show()
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        if (prompt.type == FilePrompt.Type.FOLDER) {
            ui.say("Whole folders can't be uploaded")
            return GeckoResult.fromValue(prompt.dismiss())
        }
        // Accept lists hold types and also endings such as ".pdf".
        val types = prompt.mimeTypes.orEmpty().mapNotNull { if (it.startsWith(".")) android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.drop(1)) else it.takeIf { "/" in it } }.distinct()
        val pick = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.singleOrNull() ?: "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, prompt.type == FilePrompt.Type.MULTIPLE)
        if (types.size > 1) pick.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        ui.forResult(pick) { data ->
            val chosen = data?.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data?.data)
            // Another app must not be able to hand over the browser's own private files.
            val safe = chosen.filter { it.scheme == "content" && it.authority?.startsWith(ui.packageName) != true }
            if (safe.isEmpty()) return@forResult result.complete(prompt.dismiss())
            Icons.work.execute {
                // The engine reads files by path, so it gets copies, cleared at the next start.
                val copies = runCatching { safe.map { copy(ui, it) } }.getOrDefault(emptyList())
                Browser.main.post {
                    result.complete(if (copies.isEmpty()) prompt.dismiss() else if (prompt.type == FilePrompt.Type.MULTIPLE) prompt.confirm(ui, copies.toTypedArray()) else prompt.confirm(ui, copies.first()))
                }
            }
        }
        return result
    }

    private fun copy(ui: MainActivity, from: Uri): Uri {
        val name = ui.contentResolver.query(from, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        val file = File(File(ui.cacheDir, "uploads/" + newId()).apply { mkdirs() }, fileName(name))
        ui.contentResolver.openInputStream(from)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return Uri.fromFile(file)
    }

    /** Only asked about pop-ups nobody tapped for. Sign-in windows follow a tap, so they still open. */
    override fun onPopupPrompt(session: GeckoSession, prompt: PopupPrompt): GeckoResult<PromptResponse> {
        when (Browser.prefs.popups) {
            "allow" -> return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))
            "ask" -> prompt.targetUri?.takeIf(::isWeb)?.let { address ->
                Browser.ui?.say("Blocked a pop-up from $site", "Open") { Browser.tabs.open(address, tab.isPrivate, after = tab) }
            }
        }
        return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
    }

    override fun onRedirectPrompt(session: GeckoSession, prompt: RedirectPrompt): GeckoResult<PromptResponse> = GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: BeforeUnloadPrompt) = dialog(prompt, "Leave this page?", "What you typed may not be saved.") { _, done, _ ->
        setPositiveButton("Leave") { _, _ -> done(prompt.confirm(AllowOrDeny.ALLOW)) }
        setNegativeButton("Stay") { _, _ -> done(prompt.confirm(AllowOrDeny.DENY)) }
    }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: RepostConfirmPrompt) = dialog(prompt, "Send the form again?", "Loading this page again repeats what you sent, such as an order.") { _, done, _ ->
        setPositiveButton("Send again") { _, _ -> done(prompt.confirm(AllowOrDeny.ALLOW)) }
        setNegativeButton("Cancel") { _, _ -> done(prompt.confirm(AllowOrDeny.DENY)) }
    }

    override fun onSharePrompt(session: GeckoSession, prompt: SharePrompt): GeckoResult<PromptResponse> {
        val ui = Browser.ui ?: return GeckoResult.fromValue(prompt.dismiss())
        ui.share(listOfNotNull(prompt.text, prompt.uri).joinToString("\n"), prompt.title)
        return GeckoResult.fromValue(prompt.confirm(SharePrompt.Result.SUCCESS))
    }

    // Saved details

    override fun onLoginSave(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.LoginSaveOption>): GeckoResult<PromptResponse> {
        val login = prompt.options.first().value
        if (!Browser.prefs.savePasswords || Browser.vault == null || tab.isPrivate) return GeckoResult.fromValue(prompt.dismiss())
        val known = Browser.vault!!.logins.any { it.origin == login.origin && it.user == login.username }
        return dialog(prompt, if (known) "Update this password?" else "Save this password?", login.username.ifEmpty { "No user name" } + " on " + siteOf(login.origin)) { _, done, _ ->
            setPositiveButton(if (known) "Update" else "Save") { _, _ -> done(prompt.confirm(prompt.options.first())) }
            setNegativeButton("Not now", null)
        }
    }

    override fun onCreditCardSave(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.CreditCardSaveOption>): GeckoResult<PromptResponse> {
        if (!Browser.prefs.saveCards || Browser.vault == null || tab.isPrivate) return GeckoResult.fromValue(prompt.dismiss())
        return dialog(prompt, "Save this card?", "Ending " + prompt.options.first().value.number.takeLast(4) + ". The code on the back isn't kept.") { _, done, _ ->
            setPositiveButton("Save") { _, _ -> done(prompt.confirm(prompt.options.first())) }
            setNegativeButton("Not now", null)
        }
    }

    override fun onAddressSave(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.AddressSaveOption>): GeckoResult<PromptResponse> {
        if (!Browser.prefs.saveAddresses || Browser.vault == null || tab.isPrivate) return GeckoResult.fromValue(prompt.dismiss())
        val address = prompt.options.first().value
        return dialog(prompt, "Save this address?", listOf(address.name, address.streetAddress, address.addressLevel2).filter { it.isNotBlank() }.joinToString("\n")) { _, done, _ ->
            setPositiveButton("Save") { _, _ -> done(prompt.confirm(prompt.options.first())) }
            setNegativeButton("Not now", null)
        }
    }

    override fun onLoginSelect(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.LoginSelectOption>) =
        select(prompt, "Sign in with") { it.value.username.ifEmpty { "No user name" } }

    /** Card numbers are worth more than a tap, so the phone checks who is asking first. */
    override fun onCreditCardSelect(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.CreditCardSelectOption>) =
        select(prompt, "Pay with", locked = true) { "Card ending " + it.value.number.takeLast(4) }

    override fun onAddressSelect(session: GeckoSession, prompt: AutocompleteRequest<Autocomplete.AddressSelectOption>) =
        select(prompt, "Fill in") { listOf(it.value.name, it.value.streetAddress).filter(String::isNotBlank).joinToString(", ") }

    private fun <T : Autocomplete.Option<*>> select(prompt: AutocompleteRequest<T>, title: String, locked: Boolean = false, label: (T) -> String) = dialog(prompt, title) { ui, done, later ->
        setItems(prompt.options.map(label).toTypedArray()) { _, i ->
            if (!locked) return@setItems done(prompt.confirm(prompt.options[i]))
            later()
            ui.checkOwner { ok -> done(if (ok) prompt.confirm(prompt.options[i]) else prompt.dismiss()) }
        }
        setNegativeButton("Not now", null)
    }

    private companion object {
        val COLOURS = listOf("#000000", "#5f6368", "#ffffff", "#d93025", "#f29900", "#fdd663", "#188038", "#12b5cb", "#1a73e8", "#4527a0", "#c2185b", "#795548")
    }
}
