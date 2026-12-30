package com.rounder.browser

import android.util.AtomicFile
import java.io.File
import java.util.UUID
import javax.crypto.SecretKey
import org.json.JSONArray
import org.json.JSONObject

class Login(val id: String, val origin: String, val user: String, val password: String, val realm: String, val action: String, val changed: Long)
class Card(val id: String, val name: String, val number: String, val month: String, val year: String) {
    /** Enough to recognise the card by. */
    val label get() = "Card ending " + number.filter(Char::isDigit).takeLast(4)
}
class Address(val id: String, val name: String, val street: String, val city: String, val region: String, val postcode: String, val country: String, val phone: String, val email: String, val changed: Long)

/** One profile's passwords, cards and addresses, kept in a file only this phone can open. */
class Vault(private val path: File, private val removed: (kind: String, key: String) -> Unit, private val key: () -> SecretKey) {
    private val file = AtomicFile(path)
    private val data: JSONObject by lazy {
        if (!path.exists()) JSONObject()
        else runCatching { JSONObject(String(unseal(key(), this.file.readFully()))) }.getOrElse {
            // Set aside rather than written over, in case it is only unreadable for now.
            path.copyTo(File(path.path + ".unreadable"), overwrite = true)
            JSONObject()
        }
    }

    var logins: List<Login>
        @Synchronized get() = list("logins") { Login(getString("id"), getString("origin"), getString("user"), getString("password"), optString("realm"), optString("action"), optLong("changed")) }
        @Synchronized set(value) = save("logins", value) { put("id", it.id).put("origin", it.origin).put("user", it.user).put("password", it.password).put("realm", it.realm).put("action", it.action).put("changed", it.changed) }

    var cards: List<Card>
        @Synchronized get() = list("cards") { Card(getString("id"), getString("name"), getString("number"), getString("month"), getString("year")) }
        @Synchronized set(value) = save("cards", value) { put("id", it.id).put("name", it.name).put("number", it.number).put("month", it.month).put("year", it.year) }

    var addresses: List<Address>
        @Synchronized get() = list("addresses") {
            Address(getString("id"), getString("name"), getString("street"), getString("city"), getString("region"), getString("postcode"), getString("country"), getString("phone"), getString("email"), optLong("changed"))
        }
        @Synchronized set(value) = save("addresses", value) {
            put("id", it.id).put("name", it.name).put("street", it.street).put("city", it.city).put("region", it.region)
                .put("postcode", it.postcode).put("country", it.country).put("phone", it.phone).put("email", it.email).put("changed", it.changed)
        }

    /** Other small secrets, such as the sync password. */
    @Synchronized fun secret(name: String): String = data.optString("secret-$name")
    @Synchronized fun setSecret(name: String, value: String) {
        data.put("secret-$name", value)
        write()
    }

    /** A new password for a name already saved on the same site replaces the old one. */
    fun put(login: Login) {
        logins = logins.filterNot { it.id == login.id || (it.origin == login.origin && it.user == login.user) } + login
    }

    fun put(card: Card) {
        cards = cards.filterNot { it.id == card.id || it.number == card.number } + card
    }

    fun put(address: Address) {
        addresses = addresses.filterNot { it.id == address.id } + address
    }

    fun remove(login: Login) {
        logins = logins.filterNot { it.id == login.id }
        removed("login", login.key)
    }

    fun remove(card: Card) {
        cards = cards.filterNot { it.id == card.id }
    }

    fun remove(address: Address) {
        addresses = addresses.filterNot { it.id == address.id }
        removed("address", address.id)
    }

    private fun <T> list(name: String, read: JSONObject.() -> T): List<T> {
        val all = data.optJSONArray(name) ?: return emptyList()
        return (0 until all.length()).map { all.getJSONObject(it).read() }
    }

    private fun <T> save(name: String, values: List<T>, write: JSONObject.(T) -> Unit) {
        data.put(name, JSONArray(values.map { JSONObject().apply { write(it) } }))
        write()
    }

    private fun write() {
        val out = file.startWrite()
        try {
            out.write(seal(key(), data.toString().toByteArray()))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}

val Login.key get() = "$origin $user"
fun newId(): String = UUID.randomUUID().toString()
