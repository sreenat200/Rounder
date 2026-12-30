package com.rounder.browser

import android.text.InputType
import java.security.SecureRandom

// Passwords, cards and addresses. The list is only shown after the phone has checked who is looking.

fun MainActivity.openPasswords() {
    val vault = Browser.vault ?: return say("Guests can't save passwords")
    checkOwner { ok ->
        if (!ok) return@checkOwner
        // Nobody else should catch these in a screenshot or the list of recent apps.
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val words = Body.Words()
        val screen = screen("Passwords and autofill", actions = {
            addView(iconButton(R.drawable.ic_plus, "Add", Look.now.ink) {
                sheet("Add") { close ->
                    row("Password", icon = R.drawable.ic_key) { close(); editLogin(null) }
                    row("Card", icon = R.drawable.ic_card) { close(); editCard(null) }
                    row("Address", icon = R.drawable.ic_contact) { close(); editAddressCard(null) }
                }
            })
        }) {
            val logins = vault.logins.sortedBy { siteOf(it.origin) }
            if (logins.isEmpty() && vault.cards.isEmpty() && vault.addresses.isEmpty())
                empty(R.drawable.ic_key, "Nothing saved yet", "When you sign in, pay or fill in an address, the browser offers to remember it.")
            if (logins.isNotEmpty()) {
                section("Passwords")
                search("Search passwords", words) { typed ->
                    for (login in logins.filter { typed.lowercase() in (it.origin + it.user).lowercase() }) row(siteOf(login.origin), login.user.ifEmpty { "No user name" }, site = login.origin) { editLogin(login) }
                }
            }
            if (vault.cards.isNotEmpty()) section("Cards")
            for (card in vault.cards) row(card.label, "${card.name}, until ${card.month}/${card.year.takeLast(2)}", R.drawable.ic_card) { editCard(card) }
            if (vault.addresses.isNotEmpty()) section("Addresses")
            for (address in vault.addresses) row(address.name, listOf(address.street, address.city).filter(String::isNotBlank).joinToString(", "), R.drawable.ic_contact) { editAddressCard(address) }
            section("Offer to save")
            val prefs = Browser.prefs
            toggle("Passwords", null, prefs.savePasswords) { prefs.savePasswords = it }
            toggle("Cards", "Never the code on the back", prefs.saveCards) { prefs.saveCards = it }
            toggle("Addresses", null, prefs.saveAddresses) { prefs.saveAddresses = it }
            note("Locked with a key that only this phone holds. Cards are filled in only after your fingerprint, face or PIN.")
        }
        screen.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) {
                if (Browser.tabs.current?.isPrivate != true) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        })
    }
}

private const val SECRET = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
private const val SHOWN = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD

private fun MainActivity.editLogin(login: Login?) {
    val vault = Browser.vault ?: return
    var site = login?.origin.orEmpty()
    var user = login?.user.orEmpty()
    var password = login?.password.orEmpty()
    sheet(if (login == null) "Add password" else siteOf(login.origin)) { close ->
        if (login == null) input("Website", "", InputType.TYPE_TEXT_VARIATION_URI) { site = it }
        input("User name or email", user, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_CLASS_TEXT) { user = it }
        val field = input("Password", password, SECRET) { password = it }
        toggle("Show password", null, false) { on -> field.inputType = if (on) SHOWN else SECRET; field.setSelection(field.length()) }
        if (login != null) {
            row("Copy user name", icon = R.drawable.ic_copy) { copy(user) }
            row("Copy password", icon = R.drawable.ic_copy) { copy(password, secret = true) }
        }
        row("Make a strong password", icon = R.drawable.ic_reset) { field.inputType = SHOWN; field.setText(strongPassword()) }
        button("Save") {
            val origin = originOf(site) ?: return@button say("Type the website's address, such as example.com")
            if (password.isEmpty()) return@button say("Type a password")
            // A changed user name is a different entry, and other devices need to hear that the old one is gone.
            if (login != null && user != login.user) vault.remove(login)
            vault.put(Login(login?.id ?: newId(), origin, user, password, login?.realm.orEmpty(), login?.action.orEmpty(), System.currentTimeMillis()))
            close()
        }
        if (login != null) row("Remove", icon = R.drawable.ic_trash, danger = true) { ask("Remove this password?", "${login.user} on ${siteOf(login.origin)}", "Remove") { vault.remove(login); close() } }
    }
}

/** "example.com/sign-in" becomes "https://example.com". */
fun originOf(site: String): String? {
    val url = addressFor(site, SEARCH_ENGINES.first()).takeIf { site.isNotBlank() && isWeb(it) && ("." in hostOf(it) || hostOf(it) == "localhost") } ?: return null
    if (" " in site.trim() || SEARCH_ENGINES.first().find(site.trim()) == url) return null
    return url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore("/").substringBefore("?").substringBefore("#").substringAfterLast("@")
}

/** Twenty letters, digits and signs, without the ones that are easily mixed up. */
fun strongPassword(random: SecureRandom = SecureRandom()): String {
    val sets = listOf("abcdefghijkmnpqrstuvwxyz", "ABCDEFGHJKLMNPQRSTUVWXYZ", "23456789", "-_!@#%+=?")
    while (true) {
        val made = String(CharArray(20) { sets.joinToString("").let { all -> all[random.nextInt(all.length)] } })
        if (sets.all { set -> made.any { it in set } }) return made
    }
}

private fun MainActivity.editCard(card: Card?) {
    val vault = Browser.vault ?: return
    var name = card?.name.orEmpty()
    var number = card?.number.orEmpty()
    var month = card?.month.orEmpty()
    var year = card?.year.orEmpty()
    sheet(card?.label ?: "Add card") { close ->
        input("Name on the card", name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) { name = it }
        input("Card number", number, InputType.TYPE_CLASS_PHONE) { number = it }
        input("Month, such as 08", month, InputType.TYPE_CLASS_NUMBER) { month = it }
        input("Year, such as 2029", year, InputType.TYPE_CLASS_NUMBER) { year = it }
        button("Save") {
            val digits = number.filter(Char::isDigit)
            val fullYear = year.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            when {
                !isCardNumber(digits) -> say("That card number isn't right")
                month.toIntOrNull() !in 1..12 || fullYear !in 2000..2099 -> say("Check the month and year")
                else -> { vault.put(Card(card?.id ?: newId(), name.trim(), digits, month.toInt().toString(), fullYear.toString())); close() }
            }
        }
        if (card != null) row("Remove", icon = R.drawable.ic_trash, danger = true) { ask("Remove this card?", card.label, "Remove") { vault.remove(card); close() } }
    }
}

/** The check every card number carries in its last digit. */
fun isCardNumber(digits: String) = digits.length in 12..19 && digits.all(Char::isDigit) &&
    digits.reversed().mapIndexed { i, c -> (c - '0').let { if (i % 2 == 1) (it * 2).let { twice -> if (twice > 9) twice - 9 else twice } else it } }.sum() % 10 == 0

private fun MainActivity.editAddressCard(address: Address?) {
    val vault = Browser.vault ?: return
    val names = listOf("Name", "Street", "City", "State or region", "Postcode", "Country code, such as IN", "Phone", "Email")
    val values = address?.run { arrayOf(name, street, city, region, postcode, country, phone, email) } ?: Array(8) { "" }
    sheet(if (address == null) "Add address" else "Edit address") { close ->
        for ((i, label) in names.withIndex()) input(label, values[i], when (i) { 6 -> InputType.TYPE_CLASS_PHONE; 7 -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS }) { values[i] = it }
        button("Save") {
            if (values[0].isBlank()) return@button say("Type a name")
            vault.put(Address(address?.id ?: newId(), values[0], values[1], values[2], values[3], values[4], values[5].trim().uppercase(), values[6], values[7], System.currentTimeMillis()))
            close()
        }
        if (address != null) row("Remove", icon = R.drawable.ic_trash, danger = true) { ask("Remove this address?", address.name, "Remove") { vault.remove(address); close() } }
    }
}

// Profiles

fun MainActivity.openProfiles() {
    screen("Profiles") {
        note("Each profile has its own tabs, bookmarks, history, passwords and website sign-ins. Settings and extensions are shared.")
        for (profile in Browser.profiles) row(
            profile.name, if (profile.id == Browser.profile.id) "In use" else null, R.drawable.ic_user, chosen = profile.id == Browser.profile.id,
            end = endButton(R.drawable.ic_more, "Change ${profile.name}") { profileMenu(profile) },
        ) { switchProfile(profile) }
        if (Browser.profile.isGuest) row("Leave guest mode", "Clears everything the guest did", R.drawable.ic_close) { switchProfile(Browser.profiles.first()) }
        else row("Guest", "For lending your phone. Nothing is kept", R.drawable.ic_mask) { switchProfile(Profile(Profile.GUEST, "Guest")) }
        button("Add profile", strong = false) { askText("New profile", "Name") { switchProfile(Browser.addProfile(it)) } }
    }
}

private fun MainActivity.switchProfile(next: Profile) {
    if (next.id == Browser.profile.id) return closeAllScreens()
    closeAllScreens()
    Browser.switchTo(next)
}

private fun MainActivity.profileMenu(profile: Profile) = sheet(profile.name) { close ->
    row("Rename", icon = R.drawable.ic_edit) { close(); askText("Rename profile", "Name", profile.name) { Browser.renameProfile(profile, it); refreshAll() } }
    if (profile.id.isNotEmpty() && profile.id != Browser.profile.id) row("Delete", icon = R.drawable.ic_trash, danger = true) {
        close()
        ask("Delete ${profile.name}?", "Its tabs, bookmarks, history, passwords and sign-ins are gone for good.", "Delete") { Browser.removeProfile(profile); refreshAll() }
    } else note(if (profile.id.isEmpty()) "The first profile can't be deleted." else "Switch to another profile to delete this one.")
}
