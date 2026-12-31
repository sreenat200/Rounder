package com.rounder.browser

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

fun MainActivity.toolActions() = listOf(
    Body.Tile(R.drawable.home_lens, "Scan a QR code") { closeAllScreens(); openScanner() },
    Body.Tile(R.drawable.ic_workflow, "Automations") { openAutomations() },
    Body.Tile(R.drawable.ic_schedule, "Scheduled pages") { openSchedule() },
    Body.Tile(R.drawable.ic_video, if (RecorderService.isOn) "Stop recording" else "Record the screen") { if (RecorderService.isOn) RecorderService.stop() else { closeAllScreens(); RecorderService.start(this) } },
    Body.Tile(R.drawable.ic_remote, "Remote control") { openRemote() },
    Body.Tile(R.drawable.ic_sync, "Sync") { openSync() },
    Body.Tile(R.drawable.ic_cloud, "Cloud browser") { openCloud() },
    Body.Tile(R.drawable.ic_shield, "VPN") { openVpn() },
)

fun MainActivity.openTools() {
    val about = mapOf(
        "Scan a QR code" to "With the camera, or from a photo",
        "Automations" to "Record your taps on a site and play them again",
        "Scheduled pages" to "Open a page or run an automation at a set time",
        "Record the screen" to "A video of your browsing, without sound",
        "Remote control" to "Drive this browser from a computer on your Wi-Fi",
        "Sync" to if (SyncFile.isOn) "On" else "Bookmarks, passwords and tabs on all your devices",
        "Cloud browser" to "Use a browser that runs on your own server",
        "VPN" to "Protects the whole phone, set up in Android",
    )
    screen("Tools") { for (tool in toolActions()) row(tool.name, about[tool.name], tool.icon) { tool.action() } }
}

// Automations

fun MainActivity.openAutomations() {
    screen("Automations") {
        val tab = Browser.tabs.current
        val all = Automations.all
        if (all.isEmpty()) empty(R.drawable.ic_workflow, "No automations yet", "Open the page to start from, come back here and record. Everything you tap and type there can then be repeated.")
        for (one in all) row(one.name, "${one.steps.size} steps", R.drawable.ic_workflow, end = endButton(R.drawable.ic_play, "Run ${one.name}") { Automations.start(one) }) { openAutomation(one) }
        if (tab != null && isWeb(tab.url) && !tab.isPrivate) button("Record on " + siteOf(tab.url)) { closeAllScreens(); Automations.record(tab) }
        button("Build one by hand", strong = false) { askText("New automation", "Name") { name -> Automation(newId(), name, emptyList()).let { Automations.save(it); openAutomation(it) } } }
        note("Automations run while the browser is open. Passwords and card numbers are never recorded. Some sites don't allow automated use, so check their rules.")
    }
}

fun MainActivity.openAutomation(first: Automation) {
    var one = first
    fun change(name: String = one.name, steps: List<Step> = one.steps) {
        one = Automation(one.id, name, steps)
        Automations.save(one)
        refreshAll()
    }
    screen(one.name, actions = {
        addView(iconButton(R.drawable.ic_more, "More", Look.now.ink) {
            sheet(one.name) { close ->
                row("Rename", icon = R.drawable.ic_edit) { close(); askText("Rename automation", "Name", one.name) { change(name = it); say("Renamed to $it") } }
                row("Run at a set time", icon = R.drawable.ic_schedule) { close(); editTask(Task(newId(), one.name, "", one.id, LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0), "daily")) }
                row("Delete", icon = R.drawable.ic_trash, danger = true) { close(); ask("Delete ${one.name}?", null, "Delete") { Automations.remove(one); goBack() } }
            }
        })
    }) {
        for ((i, step) in one.steps.withIndex()) row("${i + 1}.  ${step.about}", end = endButton(R.drawable.ic_more, "Change step ${i + 1}") {
            sheet(step.about) { close ->
                fun moved(to: Int) = one.steps.toMutableList().apply { add(to, removeAt(i)) }
                if (step.type == "type") row("Change the text", icon = R.drawable.ic_edit) { close(); askText("Text to type", "Text", step.json.optString("value")) { text -> change(steps = one.steps.toMutableList().apply { this[i] = Step(org.json.JSONObject(step.json.toString()).put("value", text)) }) } }
                if (step.type == "type") toggle("Press Enter after it", null, step.json.optBoolean("enter")) { on -> change(steps = one.steps.toMutableList().apply { this[i] = Step(org.json.JSONObject(step.json.toString()).put("enter", on)) }) }
                if (i > 0) row("Move up", icon = R.drawable.ic_undo) { close(); change(steps = moved(i - 1)) }
                if (i < one.steps.lastIndex) row("Move down", icon = R.drawable.ic_scroll) { close(); change(steps = moved(i + 1)) }
                row("Remove", icon = R.drawable.ic_trash, danger = true) { close(); change(steps = one.steps.filterIndexed { at, _ -> at != i }) }
            }
        })
        if (one.steps.isEmpty()) note("Add the first step. It is usually opening a page.")
        button("Add step", strong = false) { addStep { change(steps = one.steps + it) } }
        if (one.steps.isNotEmpty()) button("Run") { Automations.start(one) }
    }
}

private fun MainActivity.addStep(add: (Step) -> Unit) = sheet("Add step") { close ->
    val address = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
    row("Open a page", icon = R.drawable.ic_globe) { close(); askText("Open a page", "Address", Browser.tabs.current?.url.orEmpty(), address) { add(Step.of("open", "url" to addressFor(it, searchEngine(Browser.prefs)))) } }
    row("Tap something", "By the words on it", R.drawable.ic_tap) { close(); askText("Tap something", "The words on the button or link") { add(Step.of("tap", "words" to it)) } }
    row("Wait until words appear", icon = R.drawable.ic_find) { close(); askText("Wait until words appear", "Words on a button or link") { add(Step.of("find", "words" to it)) } }
    row("Wait", icon = R.drawable.ic_timer) { close(); askText("Wait", "Seconds, up to 120", "3", InputType.TYPE_CLASS_NUMBER) { add(Step.of("wait", "seconds" to (it.toIntOrNull() ?: 1).coerceIn(1, 120))) } }
    row("Scroll down", icon = R.drawable.ic_scroll) { close(); add(Step.of("scroll")) }
    row("Scroll to the end", icon = R.drawable.ic_scroll) { close(); add(Step.of("scroll", "to" to "end")) }
    row("Reload", icon = R.drawable.ic_reload) { close(); add(Step.of("reload")) }
    row("Save as PDF", icon = R.drawable.ic_file) { close(); add(Step.of("pdf")) }
    row("Keep for offline", icon = R.drawable.ic_offline) { close(); add(Step.of("offline")) }
}

// Schedule

private val REPEATS = listOf("once" to "Once", "daily" to "Every day", "weekdays" to "Monday to Friday", "weekly" to "Every week")

private fun MainActivity.timeText(at: LocalTime): String = at.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"))

fun MainActivity.openSchedule() {
    screen("Scheduled pages") {
        val all = Schedule.all().sortedBy { it.next(LocalDateTime.now()) ?: LocalDateTime.MAX }
        if (all.isEmpty()) empty(R.drawable.ic_schedule, "Nothing scheduled", "Have a page or an automation ready at a set time, such as the news each morning.")
        for (task in all) {
            val next = task.next(LocalDateTime.now())
            val repeat = REPEATS.first { it.first == task.repeat }.second
            row(task.name, when {
                !task.on -> "Off"
                next == null -> "Done"
                task.repeat == "once" -> next.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) + " at " + timeText(next.toLocalTime())
                else -> "$repeat at " + timeText(next.toLocalTime())
            }, if (task.url.isEmpty()) R.drawable.ic_workflow else R.drawable.ic_globe) { editTask(task) }
        }
        val page = Browser.tabs.current?.takeIf { isWeb(it.url) && !it.isPrivate }
        button("Schedule a page") {
            editTask(Task(newId(), page?.name.orEmpty(), page?.url.orEmpty().ifEmpty { "https://" }, "", LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0), "once"))
        }
        note("At the set time you get a notification, and one tap opens the page. Android doesn't let apps open by themselves. It may arrive a few minutes late to save battery.")
    }
}

private fun MainActivity.editTask(old: Task) {
    var name = old.name
    var url = old.url
    var at = if (old.repeat != "once" || old.at > LocalDateTime.now()) old.at else LocalDateTime.now().plusHours(1).withNano(0)
    var repeat = old.repeat
    var on = old.on
    val known = Schedule.all().any { it.id == old.id }
    sheet(if (known) "Edit" else "Schedule") { close ->
        input("Name", name) { name = it }
        if (old.automation.isEmpty()) input("Address", url, InputType.TYPE_TEXT_VARIATION_URI) { url = it }
        val times = Body(ui, look, sides)
        fun showTimes() {
            times.removeAllViews()
            times.row("Time", timeText(at.toLocalTime()), R.drawable.ic_schedule) {
                TimePickerDialog(this@editTask, { _, hour, minute -> at = at.with(LocalTime.of(hour, minute)); showTimes() }, at.hour, at.minute, DateFormat.is24HourFormat(this@editTask)).show()
            }
            if (repeat == "once" || repeat == "weekly") times.row(if (repeat == "once") "Day" else "Starting", at.format(DateTimeFormatter.ofPattern("EEEE d MMMM")), R.drawable.ic_schedule) {
                DatePickerDialog(this@editTask, { _, year, month, day -> at = at.with(LocalDate.of(year, month + 1, day)); showTimes() }, at.year, at.monthValue - 1, at.dayOfMonth).show()
            }
            times.pick("Repeat", REPEATS, repeat, R.drawable.ic_reload) { repeat = it; showTimes() }
        }
        addView(times)
        showTimes()
        if (known) toggle("On", null, on) { on = it }
        button("Save") {
            val address = if (old.automation.isEmpty()) originOf(url)?.let { addressFor(url, SEARCH_ENGINES.first()) } ?: return@button say("Type the page's address") else ""
            if (repeat == "once" && at <= LocalDateTime.now()) return@button say("That time has passed")
            // Days before the first one don't matter for something that repeats.
            if (repeat != "once" && repeat != "weekly") at = LocalDate.now().atTime(at.toLocalTime())
            Schedule.save(Task(old.id, name.ifBlank { siteOf(address) }, address, old.automation, at, repeat, on))
            close()
            askAndroid(listOf("android.permission.POST_NOTIFICATIONS")) { if (!it) say("Allow notifications in Android's settings, or you won't be told") }
        }
        if (known) row("Delete", icon = R.drawable.ic_trash, danger = true) { Schedule.remove(old); close() }
    }
}

// Remote control

fun MainActivity.openRemote() {
    val remote = RemoteActions.remote
    val screen = screen("Remote control") {
        val address = RemoteControl.address()
        toggle("Allow remote control", if (remote.isOn) "On until you close the app, or after 30 minutes without use" else "Off", remote.isOn, R.drawable.ic_remote) { on ->
            if (on && address == null) say("Connect to Wi-Fi first") else if (on) remote.start() else remote.stop()
            refreshAll()
        }
        if (remote.isOn && address != null) {
            section("On your computer, open")
            row("http://$address:${remote.port}", "Tap to copy", R.drawable.ic_desktop) { copy("http://$address:${remote.port}") }
            section("and type this code")
            view(label(remote.code.chunked(3).joinToString(" "), 44f, look.ink, bold = true).apply { contentDescription = remote.code.toList().joinToString(" "); letterSpacing = 0.06f; setPadding(0, dp(4), 0, dp(4)) })
            note(if (remote.isPaired) "A device is connected. A new code disconnects it when someone uses it." else "The code works once, for one device.")
        }
        note("Both devices have to be on the same Wi-Fi. The other one can open, close and scroll pages and see what is on this screen. Private tabs are never shown. Traffic between them isn't encrypted, so use this only on a network you trust.")
    }
    remote.onChange = { Browser.main.post { if (screen.isAttachedToWindow) screen.refresh() } }
}

// Sync

fun MainActivity.openSync() {
    if (Browser.vault == null) return say("Guests can't sync")
    screen("Sync") {
        if (SyncFile.isOn) {
            row("On", if (SyncFile.last == 0L) "Not yet synced" else "Last synced " + ago(SyncFile.last), R.drawable.ic_check)
            button("Sync now") { SyncFile.sync { problem -> say(problem ?: "Synced"); refreshAll() } }
            if (SyncFile.otherTabs().isNotEmpty()) row("Tabs on your other devices", icon = R.drawable.ic_layers) { openOtherTabs() }
            row("Turn off", "Everything stays on this phone", R.drawable.ic_close) { SyncFile.disconnect(); refreshAll() }
        } else {
            note("Keeps bookmarks, passwords, addresses and open tabs the same on your devices, through one locked file in a place they can all reach, such as Google Drive. Only your password opens it.")
            button("Start on this device") {
                newPassword { password ->
                    forResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, "Rounder Browser sync.rbs")) { connect(it, password) }
                }
            }
            button("Join from another device", strong = false) {
                forResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")) { file ->
                    if (file != null) askText("The sync password", "Password", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { connect(file, it) }
                }
            }
        }
        note("Syncs when you open and leave the app. Cards stay on this phone. If you forget the password the file can't be opened, but nothing on your devices is lost.")
    }
}

private fun MainActivity.newPassword(done: (String) -> Unit) = askText("Choose a sync password", "At least 10 characters", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { first ->
    if (first.length < 10) return@askText say("Use at least 10 characters. It protects your passwords")
    askText("Type it once more", "Password", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { if (it == first) done(first) else say("The two passwords weren't the same") }
}

private fun MainActivity.connect(result: Intent?, password: String) {
    val file = result?.data ?: return
    say("Syncing")
    SyncFile.connect(file, password) { problem -> say(problem ?: "Sync is on"); refreshAll() }
}

// Cloud browser and VPN: both need a server, which an app can't bring along

private fun MainActivity.openCloud() {
    screen("Cloud browser") {
        val prefs = Browser.prefs
        note("A cloud browser runs on a server and sends you only the picture, so websites never touch your phone. The server has to be yours or one you rent; this app doesn't come with one. Neko and Kasm are free programs that turn a server into one.")
        var address = prefs.cloudBrowser
        input("Your server's address", address, InputType.TYPE_TEXT_VARIATION_URI) { address = it }
        button("Open") {
            val url = originOf(address)?.let { addressFor(address, SEARCH_ENGINES.first()) } ?: return@button say("Type the server's address first")
            prefs.cloudBrowser = url
            closeAllScreens()
            Browser.tabs.open(url)
        }
        row("About Neko", "github.com/m1k1o/neko", R.drawable.ic_external) { closeAllScreens(); Browser.tabs.open("https://github.com/m1k1o/neko") }
    }
}

private fun MainActivity.openVpn() {
    screen("VPN") {
        note("A VPN needs a company's or your own servers, so it comes as its own app or a profile in Android. It then covers this browser and everything else on the phone.")
        row("Open Android's VPN settings", icon = R.drawable.ic_external) { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
        row("Use a proxy in this browser only", "In Settings, Connection", R.drawable.ic_server) { openSettings("Connection") }
    }
}
