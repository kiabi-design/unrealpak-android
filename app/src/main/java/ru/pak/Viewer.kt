package ru.pak

import android.app.*
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.*
import android.widget.*
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

class Viewer : Activity() {
    private val root = Environment.getExternalStorageDirectory()
    private val home = File(root, "UnrealPak")
    private var dir = home
    private var file: File? = null
    private lateinit var box: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); fitsSystemWindows = true }
        setContentView(box)
        home.mkdirs()
        folder(home)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (file != null) folder(dir)
        else if (dir != home && dir != root) folder(dir.parentFile!!)
        else finish()
    }

    private fun title(s: String) = box.addView(TextView(this).apply { text = s; textSize = 16f; setPadding(0, 8, 0, 8) })
    private fun button(s: String, f: () -> Unit) = box.addView(Button(this).apply {
        text = s; isAllCaps = false
        setOnClickListener { try { f() } catch (e: Exception) { toast("Ошибка: ${e.message}") } }
    })
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun list(items: List<String>, click: (Int) -> Unit) = box.addView(ListView(this).apply {
        adapter = ArrayAdapter(this@Viewer, android.R.layout.simple_list_item_1, items)
        setOnItemClickListener { _, _, i, _ -> click(i) }
    }, LinearLayout.LayoutParams(-1, 0, 1f))

    private fun folder(d: File) {
        dir = d; file = null; box.removeAllViews()
        title(d.path)
        val files = (d.listFiles() ?: emptyArray()).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        list(files.map { if (it.isDirectory) "📁 ${it.name}" else "📄 ${it.name}  (${it.length() / 1024} КБ)" }) {
            if (files[it].isDirectory) folder(files[it]) else open(files[it])
        }
    }

    private fun open(f: File) {
        file = f; box.removeAllViews()
        title("${f.name}: ${f.length()} байт")
        if (f.extension.lowercase() in listOf("png", "jpg", "jpeg", "webp", "bmp")) {
            val o = BitmapFactory.Options().apply { inSampleSize = 1 + (f.length() / 2_000_000).toInt() }
            box.addView(ImageView(this).apply { setImageBitmap(BitmapFactory.decodeFile(f.path, o)) })
            return
        }
        button("Строки внутри файла (поиск и замена)") { strings(f, "") }
        button("Байты (HEX)") { hex(f, 0) }
        if (f.length() <= 512 * 1024) text(f)
    }

    // копия оригинала вне папки с ассетами, чтобы она не попала в новый pak
    private fun backup(f: File) {
        val b = File(home, "_backup/" + f.path.removePrefix(root.path))
        if (!b.exists()) f.copyTo(b)
    }

    private fun text(f: File) {
        val data = f.readBytes()
        val bom = data.size > 1 && data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte()
        val cs = if (bom) Charsets.UTF_16LE else Charsets.UTF_8
        val s = try { cs.newDecoder().decode(ByteBuffer.wrap(data)).toString() } catch (e: Exception) { return }
        if (s.contains('\u0000')) return
        val edit = EditText(this).apply { setText(s); typeface = Typeface.MONOSPACE; textSize = 13f; gravity = 48 }
        button("Сохранить текст") { backup(f); f.writeBytes(edit.text.toString().toByteArray(cs)); toast("Сохранено") }
        box.addView(edit, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private class Str(val at: Int, val text: String, val wide: Boolean)

    private fun scan(data: ByteArray, query: String): List<Str> {
        val out = ArrayList<Str>()
        for (wide in listOf(false, true)) {
            val step = if (wide) 2 else 1
            var i = 0
            val cur = StringBuilder()
            while (i <= data.size && out.size < 3000) {
                var c = -1
                if (i + step <= data.size) {
                    c = data[i].toInt() and 255
                    if (wide) c = c or ((data[i + 1].toInt() and 255) shl 8)
                }
                if (c in 32..126 || (wide && c in 0x400..0x4FF)) { cur.append(c.toChar()); i += step }
                else {
                    if (cur.length >= 4 && cur.contains(query, true)) out.add(Str(i - cur.length * step, cur.toString(), wide))
                    cur.clear(); i++
                }
            }
        }
        return out
    }

    private fun read(f: File, at: Long, n: Int) = RandomAccessFile(f, "r").use { r ->
        val a = ByteArray(minOf(n.toLong(), r.length() - at).toInt()); r.seek(at); r.readFully(a); a
    }

    private fun write(f: File, at: Long, a: ByteArray) {
        backup(f)
        RandomAccessFile(f, "rw").use { it.seek(at); it.write(a) }
        toast("Сохранено")
    }

    private fun ask(title: String, value: String, done: (String) -> Unit) {
        val e = EditText(this).apply { setText(value) }
        AlertDialog.Builder(this).setTitle(title).setView(e).setNegativeButton("Отмена", null)
            .setPositiveButton("OK") { _, _ -> try { done(e.text.toString()) } catch (x: Exception) { toast("Ошибка: ${x.message}") } }.show()
    }

    private fun strings(f: File, query: String) {
        box.removeAllViews()
        title("${f.name}: строки из первых 8 МБ")
        button(if (query.isEmpty()) "Поиск" else "Поиск: $query") { ask("Что искать", query) { strings(f, it) } }
        val found = scan(read(f, 0, 8 * 1024 * 1024), query)
        list(found.map { it.text }) { i ->
            val s = found[i]
            ask("Новый текст, не длиннее ${s.text.length}", s.text) { new ->
                if (new.length > s.text.length) toast("Слишком длинно")
                else if (!s.wide && new.any { it.code > 126 }) toast("В этой строке возможна только латиница")
                else {
                    write(f, s.at.toLong(), new.padEnd(s.text.length).toByteArray(if (s.wide) Charsets.UTF_16LE else Charsets.US_ASCII))
                    strings(f, query)
                }
            }
        }
    }

    private fun hex(f: File, at: Long) {
        box.removeAllViews()
        val data = read(f, at, 512)
        title("Смещение $at из ${f.length()}")
        button("Дальше") { if (at + 512 < f.length()) hex(f, at + 512) }
        button("Назад") { hex(f, maxOf(0L, at - 512)) }
        button("Перейти к смещению") { ask("Смещение (число)", "$at") { hex(f, it.toLong().coerceIn(0, maxOf(0L, f.length() - 1))) } }
        button("Изменить байты") {
            ask("Смещение: байты HEX, например 16: 0A FF", "$at: ") { s ->
                val pos = s.substringBefore(':').trim().toLong()
                val a = s.substringAfter(':').trim().split(Regex("\\s+")).map { it.toInt(16).also { v -> require(v in 0..255) }.toByte() }.toByteArray()
                require(pos >= 0 && pos + a.size <= f.length()) { "за пределами файла" }
                write(f, pos, a); hex(f, at)
            }
        }
        val dump = data.toList().chunked(8).mapIndexed { n, row ->
            "%08d  ".format(at + n * 8) + row.joinToString(" ") { "%02X".format(it) }.padEnd(24) +
                row.map { val c = it.toInt().toChar(); if (c in ' '..'~') c else '.' }.joinToString("")
        }.joinToString("\n")
        box.addView(ScrollView(this).apply {
            addView(TextView(this@Viewer).apply { text = dump; typeface = Typeface.MONOSPACE; textSize = 10f; setTextIsSelectable(true) })
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }
}
