package io.github.sayururehan.wally

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import io.github.sayururehan.wally.core.Statement
import io.github.sayururehan.wally.core.Statement.Companion.money
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hands something to another app, such as WhatsApp. Android asks the user which one. */
object Share {
    fun text(context: Context, text: String) = send(context, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))

    suspend fun picture(context: Context, s: Statement) {
        val uri = withContext(Dispatchers.Default) {
            val folder = File(context.cacheDir, "shared").apply { deleteRecursively(); mkdirs() } // Only the latest is kept.
            val name = s.group.filter { it.isLetterOrDigit() || it == ' ' }.trim().take(40).ifEmpty { "Shared expenses" }
            val file = File(folder, "$name.png")
            val bitmap = StatementPicture(s, context.resources.getFont(R.font.hanken_grotesk)).draw()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
        send(context, Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(null, uri) })
    }

    private fun send(context: Context, i: Intent) = context.startActivity(Intent.createChooser(i, null))
}

/** A group on one tall picture. Always light, because nobody knows what it will be looked at on. */
private class StatementPicture(private val s: Statement, private val face: Typeface) {
    private var canvas: Canvas? = null
    private var y = 0f
    private val title = pen(68f, 600, INK)
    private val heading = pen(42f, 600, INK)
    private val body = pen(40f, 400, INK)
    private val strong = pen(40f, 600, INK)
    private val note = pen(32f, 400, SOFT)

    private fun pen(size: Float, weight: Int, ink: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face; textSize = size; color = ink; fontVariationSettings = "'wght' $weight"
    }

    fun draw(): Bitmap {
        paint() // Without a canvas this only measures.
        val bitmap = Bitmap.createBitmap(WIDTH, y.toInt(), Bitmap.Config.ARGB_8888)
        canvas = Canvas(bitmap).apply { drawColor(PAGE) }
        y = 0f
        paint()
        return bitmap
    }

    private fun paint() {
        y = 72f
        line(title, s.group)
        line(note, "Shared expenses on ${s.on.format(Statement.DAY)}, ${money(s.totalMinor)} in total")
        y += 36
        panel {
            if (s.debts.isEmpty()) line(strong, "Everyone is settled up")
            s.debts.forEachIndexed { i, d -> if (i > 0) y += 20; line(body, "${s.name(d.from)} pays ${s.name(d.to)}", strong to money(d.minor)) }
            if (s.payNote.isNotBlank() && s.debts.any { it.to == s.me.toLong() }) { y += 28; line(note, "How to pay ${s.people[s.me]}"); wrapped(s.payNote.trim(), body) }
        }
        if (s.lines.isNotEmpty()) {
            head("Expenses")
            panel {
                s.lines.take(MOST).forEachIndexed { i, l ->
                    if (i > 0) y += 28
                    val day = l.day.format(Statement.DAY)
                    line(body, if (l.settlement) s.settled(l) else l.title, body to money(l.minor))
                    line(note, if (l.settlement) "Settling up, $day" else "${s.payers(l)} paid, $day")
                    if (!l.settlement) wrapped(s.shares(l), note)
                }
                if (s.lines.size > MOST) { y += 28; line(note, "and ${s.lines.size - MOST} older ones") }
            }
            head("Everyone")
            panel {
                row(note, "", "Paid", "Their part")
                s.people.forEachIndexed { i, p -> y += 16; row(body, p, money(s.totals[i].paidMinor), money(s.totals[i].owedMinor)) }
            }
        }
        y += 36
        line(note, "Made with Wally")
        y += 56
    }

    private fun head(text: String) { y += 44; line(heading, text); y += 20 }

    private fun line(pen: TextPaint, text: String, right: Pair<TextPaint, String>? = null) {
        val end = if (right == null) RIGHT else { val x = RIGHT - right.first.measureText(right.second); put(right.first, right.second, x, pen); x - 32 }
        put(pen, TextUtils.ellipsize(text, pen, end - LEFT, TextUtils.TruncateAt.END).toString(), LEFT, pen)
        y += height(pen)
    }

    private fun row(pen: TextPaint, name: String, paid: String, part: String) {
        put(pen, TextUtils.ellipsize(name, pen, 340f, TextUtils.TruncateAt.END).toString(), LEFT, pen)
        put(pen, paid, 690f - pen.measureText(paid), pen); put(pen, part, RIGHT - pen.measureText(part), pen)
        y += height(pen)
    }

    private fun wrapped(text: String, pen: TextPaint) {
        val l = StaticLayout.Builder.obtain(text, 0, text.length, pen, (RIGHT - LEFT).toInt()).setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).build()
        canvas?.run { save(); translate(LEFT, y); l.draw(this); restore() }
        y += l.height
    }

    private fun height(p: TextPaint) = p.textSize * 1.35f
    /** Puts text on the line that [on] has, so that a smaller amount sits level with its label. */
    private fun put(p: TextPaint, text: String, x: Float, on: TextPaint) { canvas?.drawText(text, x, y + on.textSize * 1.02f, p) }

    private fun panel(content: () -> Unit) {
        val top = y
        val real = canvas
        canvas = null
        y = top + PAD; content()
        val bottom = y + PAD
        canvas = real
        real?.drawRoundRect(EDGE, top, WIDTH - EDGE, bottom, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        y = top + PAD; content()
        y = bottom
    }

    private companion object {
        const val WIDTH = 1080
        const val EDGE = 40f
        const val PAD = 40f
        const val LEFT = 84f
        const val RIGHT = WIDTH - LEFT
        const val MOST = 20
        val PAGE = Color.rgb(0xF5, 0xF7, 0xF6)
        val INK = Color.rgb(0x17, 0x20, 0x1D)
        val SOFT = Color.rgb(0x56, 0x63, 0x5E)
    }
}
