package com.rounder.browser

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import java.io.InputStream
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoViewPrintDocumentAdapter

object Printing {
    fun print(ui: MainActivity, name: String, pdf: InputStream): GeckoResult<Boolean> {
        val finished = GeckoResult<Boolean>()
        // The activity itself has to ask; Android refuses the application context.
        val manager = ui.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print(name, GeckoViewPrintDocumentAdapter(pdf, ui, finished), PrintAttributes.Builder().build())
        return finished
    }

    fun savePdf(tab: Tab) {
        val session = tab.session ?: return
        val name = fileName(tab.name) + ".pdf"
        session.saveAsPdf().whenDone({ Browser.ui?.say("This page couldn't be saved as a PDF") }) { pdf ->
            if (pdf != null) Downloads.keep(tab.url, name, "application/pdf", -1, pdf)
        }
    }
}

/** A title made safe to use as a file name. */
fun fileName(title: String): String =
    title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(80).trim().ifEmpty { "Page" }
