package com.jumergeconflict.omnipay.ui.screens.everyday

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.withTranslation
import androidx.core.content.res.ResourcesCompat
import com.jumergeconflict.omnipay.R
import com.jumergeconflict.omnipay.util.Lang
import com.jumergeconflict.omnipay.data.Statement
import com.jumergeconflict.omnipay.data.Txn
import com.jumergeconflict.omnipay.data.TxnStatus
import com.jumergeconflict.omnipay.util.BanglaFormat
import java.io.File

/**
 * A month's account as an A4 PDF, in the app's language, then the phone's share sheet so it can be saved, printed or sent.
 * Drawn with the app's own Bangla font, so it reads the same on every phone.
 */
object StatementPdf {
    private const val W = 595
    private const val H = 842
    private const val MARGIN = 40f

    fun share(context: Context, s: Statement, lang: Lang) {
        val file = write(context, s, lang)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, lang.pick("OmniPay স্টেটমেন্ট, ${s.monthBn}", "OmniPay statement, ${s.monthEn}"))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(Intent.createChooser(send, lang.pick("স্টেটমেন্ট", "Statement")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: ActivityNotFoundException) { }
    }

    fun write(context: Context, s: Statement, lang: Lang): File {
        val regular = font(context, R.font.hind_siliguri_regular)
        val bold = font(context, R.font.hind_siliguri_semibold)
        val doc = PdfDocument()
        var number = 0
        lateinit var page: PdfDocument.Page
        var y = 0f
        fun canvas(): Canvas = page.canvas
        fun newPage() {
            number++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
            y = MARGIN
            text(canvas(), "OmniPay", MARGIN, y, 20f, bold, BRAND); y += 30
            text(canvas(), lang.pick("মাসিক স্টেটমেন্ট · ${s.monthBn}", "Monthly statement · ${s.monthEn}"), MARGIN, y, 13f, bold); y += 20
            text(canvas(), BanglaFormat.digits("${lang.pick(s.nameBn, s.nameEn)} · ${s.phone}", lang), MARGIN, y, 11f, regular, GREY); y += 16
            text(canvas(), lang.pick("পাতা ", "Page ") + BanglaFormat.digits("$number", lang), W - MARGIN - 60, MARGIN + 4, 9f, regular, GREY)
            y += 12
        }
        fun endPage() {
            text(canvas(), lang.pick("এটা OmniPay-এর ডেমো অ্যাকাউন্টের স্টেটমেন্ট; টাকাটা আসল নয়।", "This is a statement of an OmniPay demo account; the money isn't real."), MARGIN, H - 28f, 8f, regular, GREY)
            doc.finishPage(page)
        }

        newPage()
        // The month in four numbers.
        val boxes = listOf(
            lang.pick("শুরুর ব্যালান্স", "Opening balance") to s.opening,
            lang.pick("এসেছে", "Money in") to s.moneyIn,
            lang.pick("গেছে", "Money out") to s.moneyOut,
            lang.pick("শেষের ব্যালান্স", "Closing balance") to s.closing,
        )
        val boxW = (W - 2 * MARGIN - 3 * 8) / 4
        boxes.forEachIndexed { i, (label, amount) ->
            val x = MARGIN + i * (boxW + 8)
            canvas().drawRoundRect(x, y, x + boxW, y + 52, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TINT })
            text(canvas(), label, x + 10, y + 8, 9f, regular, GREY)
            text(canvas(), BanglaFormat.money(amount, lang), x + 10, y + 24, 13f, bold)
        }
        y += 72

        val cols = floatArrayOf(MARGIN, MARGIN + 110, MARGIN + 330, W - MARGIN - 90)
        fun header() {
            listOf(lang.pick("তারিখ", "Date"), lang.pick("বিবরণ", "Details"), lang.pick("ধরন", "Type"), lang.pick("টাকা", "Amount")).forEachIndexed { i, h ->
                if (i < 3) text(canvas(), h, cols[i], y, 9f, bold, GREY) else text(canvas(), h, cols[i], y, 9f, bold, GREY, width = 90, align = Layout.Alignment.ALIGN_OPPOSITE)
            }
            y += 16
            canvas().drawLine(MARGIN, y, W - MARGIN, y, Paint().apply { color = LINE })
            y += 6
        }
        header()
        if (s.txns.isEmpty()) { text(canvas(), lang.pick("এই মাসে কোনো লেনদেন নেই।", "No transactions this month."), MARGIN, y + 4, 11f, regular); y += 24 }
        // Oldest first, like a bank statement.
        s.txns.sortedBy { it.timestamp }.forEach { t ->
            if (y > H - 70) { endPage(); newPage(); header() }
            val details = listOfNotNull(t.name(lang).takeIf { it.isNotBlank() }, t.phone.takeIf { it.isNotBlank() && it != t.nameEn }, t.note?.takeIf { it.isNotBlank() && t.phone.isNotBlank() })
                .joinToString(" · ")
            val used = text(canvas(), BanglaFormat.digits(details, lang), cols[1], y, 10f, regular, width = (cols[2] - cols[1] - 10).toInt())
            text(canvas(), BanglaFormat.dateTime(t.timestamp, lang), cols[0], y, 9f, regular, GREY, width = 105)
            text(canvas(), lang.pick(t.type.bn, t.type.en) + if (t.status == TxnStatus.SUCCESS) "" else " (${lang.pick(t.status.bn, t.status.en)})", cols[2], y, 9f, regular, GREY, width = (cols[3] - cols[2] - 10).toInt())
            text(canvas(), signed(t, lang), cols[3], y, 10f, bold, if (t.type.isCredit) GREEN else Color.BLACK, width = 90, align = Layout.Alignment.ALIGN_OPPOSITE)
            y += maxOf(used, 16f) + 8
            canvas().drawLine(MARGIN, y - 4, W - MARGIN, y - 4, Paint().apply { color = LINE })
        }
        endPage()

        val dir = File(context.cacheDir, "statements").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // only the latest one is kept
        val file = File(dir, "OmniPay-${s.month}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        return file
    }

    /** Money that went back to the sender changed nothing. */
    private fun signed(t: Txn, lang: Lang): String = when {
        t.status == TxnStatus.FAILED || t.status == TxnStatus.RETURNED -> BanglaFormat.money(0, lang)
        t.type.isCredit -> "+" + BanglaFormat.money(t.amount, lang)
        else -> "−" + BanglaFormat.money(t.amount, lang)
    }

    private fun font(context: Context, id: Int): Typeface = runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: Typeface.DEFAULT

    /** Draws wrapped, shaped text with its top at [y]; returns the height it took. */
    private fun text(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float, face: Typeface, colour: Int = Color.BLACK, width: Int = W - (2 * MARGIN).toInt(),
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ): Float {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; color = colour }
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width).setAlignment(align).build()
        canvas.withTranslation(x, y) { layout.draw(this) }
        return layout.height.toFloat()
    }

    private val BRAND = Color.rgb(0x29, 0x6A, 0x48) // the app's primary
    private val GREEN = Color.rgb(0x1B, 0x7F, 0x3B)
    private val GREY = Color.rgb(0x5F, 0x5F, 0x68)
    private val TINT = Color.rgb(0xE8, 0xF3, 0xEC)
    private val LINE = Color.rgb(0xE3, 0xE1, 0xE8)
}
