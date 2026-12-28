package ru.pak

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.io.File

class Op(val title: String, val hint: String, val pickDir: Boolean)

class MainActivity : Activity() {
    private val ops = listOf(
        Op("Распаковать .pak", "Выберите файл .pak", false),
        Op("Собрать .pak", "Выберите папку с распакованными файлами", true),
        Op("Распаковать .utoc/.ucas в блоки", "Выберите .utoc (рядом должен лежать .ucas)", false),
        Op("Собрать .utoc/.ucas из блоков", "Выберите папку, полученную распаковкой в блоки", true),
        Op("Извлечь ассеты из IoStore", "Выберите папку Paks, где есть global.utoc", true),
        Op("Ассеты обратно в IoStore", "Выберите папку с ассетами", true),
        Op("Сведения о файле", "Выберите .pak или .utoc", false))
    private var op = 0
    private var src: File? = null
    private var proc: java.lang.Process? = null
    private val root = Environment.getExternalStorageDirectory()
    private val oodle get() = File(filesDir, "oodle.so")
    private lateinit var srcBtn: Button
    private lateinit var runBtn: Button
    private lateinit var log: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 40) }
        fun <T : View> add(v: T): T { box.addView(v); return v }
        fun label(s: String) = add(TextView(this).apply { text = s; setPadding(0, 32, 0, 8) })
        fun button(s: String, f: () -> Unit) = add(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { f() } })
        fun spin(items: List<String>) = add(Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items) })
        fun field(h: String) = add(EditText(this).apply { hint = h; setSingleLine() })

        add(TextView(this).apply { text = "UnrealPak"; textSize = 28f })
        label("1. Что сделать")
        val opSpin = spin(ops.map { it.title })
        val help = label("")
        label("2. Откуда взять")
        srcBtn = button("Выбрать") { browse(root, ops[op].pickDir) {
                val f = if (it.extension.equals("ucas", true)) File(it.parentFile, "${it.nameWithoutExtension}.utoc") else it
                src = f; srcBtn.text = f.path
            } }
        label("3. Настройки (можно не менять)")
        val aes = field("Ключ AES, если файлы зашифрованы")
        label("Версия pak (для сборки)")
        val pakVer = spin(listOf("V11", "V10", "V9", "V8B", "V8A", "V7", "V5", "V4", "V3"))
        label("Версия движка (для ассетов в IoStore)")
        val ueVer = spin((7 downTo 0).map { "UE5_$it" } + listOf("UE4_27", "UE4_26", "UE4_25"))
        val mount = field("Точка монтирования: оставьте пустым")
        val zlib = add(CheckBox(this).apply { text = "Сжимать .pak (Zlib)" })
        button("Подключить библиотеку Oodle (.so)") {
            browse(root, false) { task { it.copyTo(oodle, true); say("Oodle подключена: ${it.name}") } }
        }
        runBtn = button("Запустить") {
            val s = src
            if (!Environment.isExternalStorageManager()) askAccess()
            else if (s == null) say("Сначала выберите, откуда взять файлы.")
            else {
                val out = File(root, "UnrealPak/${s.nameWithoutExtension}_${System.currentTimeMillis() / 1000}")
                // unpack-raw сам создаёт папку и падает, если она уже есть
                if (op == 2) out.parentFile!!.mkdirs() else out.mkdirs()
                val o = out.path
                val utoc = "$o/${s.nameWithoutExtension}_P.utoc"
                val key = aes.text.toString().trim().let { if (it.isEmpty()) emptyList() else listOf("--aes-key", it) }
                val isPak = op < 2 || (op == 6 && s.extension.equals("pak", true))
                val args = when (op) {
                    0 -> listOf("unpack", s.path, "--output", o)
                    1 -> listOf("pack", s.path, "$o/${s.name}_P.pak", "--version", "${pakVer.selectedItem}",
                        "--mount-point", mount.text.toString().ifBlank { "../../../" }) +
                        if (zlib.isChecked) listOf("--compression", "Zlib") else emptyList()
                    2 -> listOf("unpack-raw", s.path, o)
                    3 -> listOf("pack-raw", s.path, utoc)
                    4 -> listOf("to-legacy", s.path, o)
                    5 -> listOf("to-zen", s.path, utoc, "--version", "${ueVer.selectedItem}")
                    else -> listOf("info", s.path)
                }
                run(if (isPak) "librepak.so" else "libretoc.so", key + args, o)
                if (op == 6 && isPak) say(check(s))
            }
        }
        button("Остановить") { proc?.destroy() }
        button("📂 Мои файлы: просмотр и правка") {
            if (Environment.isExternalStorageManager()) startActivity(Intent(this, Viewer::class.java)) else askAccess()
        }
        label("Ход работы")
        log = add(TextView(this).apply { setTextIsSelectable(true); typeface = android.graphics.Typeface.MONOSPACE; textSize = 12f })
        opSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) {
                if (i != op) { src = null; srcBtn.text = "Выбрать" }
                op = i; help.text = ops[i].hint
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box) })
        if (!Environment.isExternalStorageManager()) askAccess()
    }

    // разбор конца .pak: магическое число, версия, положение оглавления
    private fun check(f: File): String = try {
        java.io.RandomAccessFile(f, "r").use { r ->
            val size = r.length()
            // конец файла с оглавлением: для разбора ошибок
            val dump = ByteArray(minOf(size, 12L * 1024 * 1024).toInt())
            r.seek(size - dump.size); r.readFully(dump)
            val dumpFile = File(root, "UnrealPak/${f.nameWithoutExtension}_index.bin")
            dumpFile.parentFile!!.mkdirs(); dumpFile.writeBytes(dump)
            say("Сохранено для разбора: ${dumpFile.path}")
            val t = ByteArray(minOf(size, 300L).toInt())
            r.seek(size - t.size); r.readFully(t)
            val b = java.nio.ByteBuffer.wrap(t).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val m = (t.size - 24 downTo 1).firstOrNull { b.getInt(it) == 0x5A6F12E1 }
            if (m == null) "Проверка: размер $size байт. Конец .pak не найден: файл обрезан или формат изменён игрой."
            else {
                val off = b.getLong(m + 8)
                val len = b.getLong(m + 16)
                val fits = off >= 0 && len >= 0 && off <= size && len <= size - off
                "Проверка: размер $size, версия ${b.getInt(m + 4)}, оглавление с $off длиной $len, " +
                    "шифрование: ${if (t[m - 1].toInt() != 0) "да" else "нет"}, в пределах файла: ${if (fits) "да" else "НЕТ"}"
            }
        }
    } catch (e: Exception) { "Проверка не удалась: ${e.message}" }

    private fun askAccess() = startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))

    private fun say(s: String) = runOnUiThread { log.append(s + "\n") }

    private fun task(f: () -> Unit) = Thread { try { f() } catch (e: Exception) { say("Ошибка: ${e.message}") } }.start()

    private fun browse(dir: File, pickDir: Boolean, done: (File) -> Unit) {
        val files = (dir.listFiles() ?: emptyArray()).filter { !pickDir || it.isDirectory }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        val names = listOf("⬆ Наверх") + files.map { (if (it.isDirectory) "📁 " else "📄 ") + it.name }
        val d = AlertDialog.Builder(this).setTitle(dir.path).setItems(names.toTypedArray()) { _, i ->
            if (i == 0) browse(if (dir == root) root else dir.parentFile!!, pickDir, done)
            else files[i - 1].let { if (it.isDirectory) browse(it, pickDir, done) else done(it) }
        }.setNegativeButton("Отмена", null)
        if (pickDir) d.setPositiveButton("Выбрать эту папку") { _, _ -> done(dir) }
        d.show()
    }

    private fun run(bin: String, args: List<String>, out: String) {
        runBtn.isEnabled = false
        log.text = "Работаю. Не закрывайте приложение.\n"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        task {
            try {
                val pb = ProcessBuilder(listOf("${applicationInfo.nativeLibraryDir}/$bin") + args).redirectErrorStream(true)
                pb.environment()["HOME"] = filesDir.path
                pb.environment()["TMPDIR"] = cacheDir.path
                pb.environment()["OODLE_PATH"] = if (oodle.exists()) oodle.path else "${applicationInfo.nativeLibraryDir}/liboodle.so"
                val p = pb.start().also { proc = it }
                var n = 0
                p.inputStream.bufferedReader().forEachLine { if (n++ < 500) say(it) }
                val code = p.waitFor()
                say(if (code == 0) "Готово. Результат: $out" else "Не получилось (код $code). Причина в строках выше.")
            } finally {
                runOnUiThread { runBtn.isEnabled = true; window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }
}
