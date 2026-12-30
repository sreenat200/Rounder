package com.rounder.browser

import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** One thing an automation does. [json] is what the page tools understand. */
class Step(val json: JSONObject) {
    val type: String get() = json.getString("type")

    /** What the step does, in words. */
    val about: String
        get() = when (type) {
            "open" -> "Open " + siteOf(json.optString("url")) + json.optString("url").substringAfter("://").substringAfter("/", "").let { if (it.isEmpty()) "" else "/" + it.take(30) }
            "tap" -> "Tap “" + json.optString("words").ifEmpty { "a button" } + "”"
            "type" -> "Type “" + json.optString("value") + "”" + json.optString("label").let { if (it.isEmpty()) "" else " in $it" }
            "scroll" -> if (json.optString("to") == "end") "Scroll to the end" else "Scroll down"
            "wait" -> "Wait " + json.optInt("seconds", 1) + if (json.optInt("seconds", 1) == 1) " second" else " seconds"
            "find" -> "Wait until “" + json.optString("words") + "” appears"
            "pdf" -> "Save the page as a PDF"
            "offline" -> "Save the page for offline"
            else -> "Reload the page"
        }

    companion object {
        fun of(type: String, vararg with: Pair<String, Any>) = Step(JSONObject().put("type", type).apply { with.forEach { (key, value) -> put(key, value) } })
    }
}

class Automation(val id: String, val name: String, val steps: List<Step>)

/** Recording what the person does on a page, and doing it again. */
object Automations {
    private val file get() = AtomicFile(File(Browser.folder, "automations"))

    var all: List<Automation>
        get() = runCatching {
            val saved = JSONArray(String(file.readFully()))
            (0 until saved.length()).map { saved.getJSONObject(it) }.map { one ->
                val steps = one.getJSONArray("steps")
                Automation(one.getString("id"), one.getString("name"), (0 until steps.length()).map { Step(steps.getJSONObject(it)) })
            }
        }.getOrDefault(emptyList())
        set(value) {
            val json = JSONArray(value.map { one -> JSONObject().put("id", one.id).put("name", one.name).put("steps", JSONArray(one.steps.map { it.json })) })
            file.run {
                val out = startWrite()
                out.write(json.toString().toByteArray())
                finishWrite(out)
            }
        }

    fun save(one: Automation) {
        val list = all
        all = if (list.any { it.id == one.id }) list.map { if (it.id == one.id) one else it } else list + one
    }

    fun remove(one: Automation) {
        all = all.filterNot { it.id == one.id }
    }

    // Recording

    private var recordingTab: Tab? = null
    private val recorded = mutableListOf<Step>()
    val isRecording get() = recordingTab != null
    fun isRecording(tab: Tab) = tab === recordingTab

    fun record(tab: Tab) {
        recorded.clear()
        recorded += Step.of("open", "url" to tab.url)
        recordingTab = tab
        tab.isBusy = true
        tab.tools.ask("record", "on" to true)
        Browser.ui?.showTask("Recording your taps", "Done") { finishRecording() }
    }

    fun recorded(tab: Tab, step: JSONObject) {
        if (tab === recordingTab && recorded.size < 100) recorded += Step(step)
    }

    private fun finishRecording() {
        val tab = recordingTab ?: return
        recordingTab = null
        tab.isBusy = false
        tab.tools.ask("record", "on" to false)
        val steps = recorded.toList()
        Browser.ui?.run {
            hideTask()
            if (steps.size < 2) say("Nothing was recorded")
            else askText("Name this automation", "Name", siteOf(steps.first().json.optString("url"))) { name ->
                val new = Automation(newId(), name, steps)
                save(new)
                openAutomation(new)
            }
        }
    }

    // Running

    private class Run(val automation: Automation, val tab: Tab) {
        var next = 0
        /** What to do when the page finishes loading. */
        var onLoaded: (() -> Unit)? = null
        var ended = false
    }

    private var run: Run? = null

    fun start(automation: Automation) {
        if (run != null) return Browser.ui?.say("Another automation is still running") ?: Unit
        val tab = Browser.tabs.open(null)
        tab.isBusy = true
        run = Run(automation, tab)
        Browser.ui?.closeAllScreens()
        step()
    }

    private fun step() {
        val run = run ?: return
        val step = run.automation.steps.getOrNull(run.next) ?: return end(run, run.automation.name + " is done")
        Browser.ui?.showTask("${run.next + 1} of ${run.automation.steps.size}: ${step.about}", "Stop") { end(run, "Stopped") }
        run.next++
        val goOn = { ok: Boolean ->
            if (!run.ended) {
                if (ok) Browser.main.postDelayed({ if (!run.ended) step() }, 400)
                else end(run, "Couldn't do step ${run.next}: ${step.about}")
            }
        }
        when (step.type) {
            "open" -> whenLoaded(run, goOn) { run.tab.load(step.json.getString("url")) }
            "reload" -> whenLoaded(run, goOn) { run.tab.reload() }
            "wait" -> Browser.main.postDelayed({ goOn(true) }, step.json.optInt("seconds", 1).coerceIn(1, 120) * 1000L)
            "pdf" -> { Printing.savePdf(run.tab); goOn(true) }
            "offline" -> Offline.save(run.tab, goOn)
            else -> whenConnected(run) {
                // A tap can open a new page, which ends the old one before it can answer. That still counts.
                val maySwitchPage = step.type == "tap" || step.json.optBoolean("enter")
                run.tab.tools.ask("act", "step" to step.json) { goOn(it == true || it == null && maySwitchPage) }
            }
        }
    }

    private fun whenLoaded(run: Run, then: (Boolean) -> Unit, action: () -> Unit) {
        var called = false
        val once = { ok: Boolean -> if (!called) { called = true; run.onLoaded = null; then(ok) } }
        run.onLoaded = { once(true) }
        // Some pages never finish loading; carry on with what is there.
        Browser.main.postDelayed({ once(run.tab.tools.isConnected) }, 25_000)
        action()
    }

    /** Waits for the page's tools, which are away for a moment while one page replaces another. */
    private fun whenConnected(run: Run, tries: Int = 60, action: () -> Unit) {
        if (run.ended) return
        if (run.tab.tools.isConnected || tries == 0) action()
        else Browser.main.postDelayed({ whenConnected(run, tries - 1, action) }, 250)
    }

    fun pageLoaded(tab: Tab) {
        run?.takeIf { it.tab === tab }?.onLoaded?.invoke()
    }

    private fun end(run: Run, words: String) {
        run.ended = true
        run.tab.isBusy = false
        this.run = null
        Browser.ui?.hideTask()
        Browser.ui?.say(words)
    }
}
