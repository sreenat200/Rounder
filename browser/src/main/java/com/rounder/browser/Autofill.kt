package com.rounder.browser

import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult

/** Gives the engine the saved passwords, cards and addresses that fit a page's form, and keeps new ones. */
object Autofill : Autocomplete.StorageDelegate {
    private val vault get() = Browser.vault

    override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> {
        val fitting = vault?.logins.orEmpty().filter { login ->
            val host = hostOf(login.origin)
            host == domain || host.endsWith(".$domain")
        }
        return GeckoResult.fromValue(fitting.map(::entry).toTypedArray())
    }

    override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>> = GeckoResult.fromValue(vault?.logins.orEmpty().map(::entry).toTypedArray())

    override fun onLoginSave(login: Autocomplete.LoginEntry) {
        if (!Browser.prefs.savePasswords) return
        vault?.put(Login(login.guid ?: newId(), login.origin, login.username, login.password, login.httpRealm.orEmpty(), login.formActionOrigin.orEmpty(), System.currentTimeMillis()))
    }

    override fun onCreditCardFetch(): GeckoResult<Array<Autocomplete.CreditCard>> = GeckoResult.fromValue(
        vault?.cards.orEmpty().map {
            Autocomplete.CreditCard.Builder().guid(it.id).name(it.name).number(it.number).expirationMonth(it.month).expirationYear(it.year).build()
        }.toTypedArray(),
    )

    /** The code on the back is never kept. */
    override fun onCreditCardSave(card: Autocomplete.CreditCard) {
        if (Browser.prefs.saveCards) vault?.put(Card(card.guid ?: newId(), card.name, card.number, card.expirationMonth, card.expirationYear))
    }

    override fun onAddressFetch(): GeckoResult<Array<Autocomplete.Address>> = GeckoResult.fromValue(
        vault?.addresses.orEmpty().map {
            Autocomplete.Address.Builder().guid(it.id).name(it.name).streetAddress(it.street).addressLevel2(it.city).addressLevel1(it.region)
                .postalCode(it.postcode).country(it.country).tel(it.phone).email(it.email).build()
        }.toTypedArray(),
    )

    override fun onAddressSave(address: Autocomplete.Address) {
        if (!Browser.prefs.saveAddresses) return
        vault?.put(
            Address(
                address.guid ?: newId(), address.name, address.streetAddress, address.addressLevel2, address.addressLevel1,
                address.postalCode, address.country, address.tel, address.email, System.currentTimeMillis(),
            ),
        )
    }

    private fun entry(login: Login) = Autocomplete.LoginEntry.Builder().guid(login.id).origin(login.origin).username(login.user).password(login.password)
        .httpRealm(login.realm.ifEmpty { null }).formActionOrigin(login.action.ifEmpty { null }).build()
}
