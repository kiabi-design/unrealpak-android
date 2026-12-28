import SwiftUI

let home = URL.documentsDirectory

@main struct UnrealPakApp: App { var body: some Scene { WindowGroup { NavigationStack { MainView() } } } }

let ops = ["Распаковать .pak", "Собрать .pak", "Распаковать .utoc в блоки", "Собрать .utoc из блоков", "Извлечь ассеты из IoStore", "Ассеты обратно в IoStore", "Сведения о файле"]

struct MainView: View {
    @State var op = 0
    @State var src: URL?
    @State var picking = false
    @State var aes = ""
    @State var pakVer = "V11"
    @State var ueVer = "UE5_4"
    @State var mount = ""
    @State var zlib = false
    @State var log = ""
    @State var busy = false
    var pickDir: Bool { [1, 3, 4, 5].contains(op) }

    var body: some View {
        Form {
            Picker("Что сделать", selection: $op) { ForEach(0..<ops.count, id: \.self) { Text(ops[$0]).tag($0) } }
                .onChange(of: op) { _ in src = nil }
            Button(src?.lastPathComponent ?? (pickDir ? "Выбрать папку" : "Выбрать файл")) { picking = true }
            Section("Настройки") {
                TextField("Ключ AES, если зашифровано", text: $aes).autocorrectionDisabled()
                Picker("Версия pak", selection: $pakVer) { ForEach(["V11", "V10", "V9", "V8B", "V8A", "V7", "V5", "V4", "V3"], id: \.self) { Text($0) } }
                Picker("Версия движка", selection: $ueVer) { ForEach(["UE5_7", "UE5_6", "UE5_5", "UE5_4", "UE5_3", "UE5_2", "UE5_1", "UE5_0", "UE4_27", "UE4_26", "UE4_25"], id: \.self) { Text($0) } }
                TextField("Точка монтирования: оставьте пустым", text: $mount)
                Toggle("Сжимать .pak (Zlib)", isOn: $zlib)
            }
            Button(busy ? "Работаю, не сворачивайте…" : "Запустить") { start() }.disabled(busy || src == nil)
            NavigationLink("📂 Мои файлы: просмотр и правка") { Browser(dir: home) }
            Section("Ход работы") { Text(log).font(.caption.monospaced()).textSelection(.enabled) }
        }
        .navigationTitle("UnrealPak")
        .sheet(isPresented: $picking) { NavigationStack { Browser(dir: home, pickDir: pickDir) { src = $0; picking = false } } }
    }

    func start() {
        guard var s = src else { return }
        if s.pathExtension.lowercased() == "ucas" { s = s.deletingPathExtension().appendingPathExtension("utoc") }
        let name = s.deletingPathExtension().lastPathComponent
        let out = home.appending(path: "Output/\(name)_\(Int(Date().timeIntervalSince1970))")
        let fm = FileManager.default
        try? fm.createDirectory(at: op == 2 ? out.deletingLastPathComponent() : out, withIntermediateDirectories: true)
        let o = out.path, utoc = o + "/\(name)_P.utoc"
        let isPak = op < 2 || (op == 6 && s.pathExtension.lowercased() == "pak")
        var a: [String]
        switch op {
        case 0: a = ["unpack", s.path, "--output", o]
        case 1: a = ["pack", s.path, "\(o)/\(name)_P.pak", "--version", pakVer, "--mount-point", mount.isEmpty ? "../../../" : mount] + (zlib ? ["--compression", "Zlib"] : [])
        case 2: a = ["unpack-raw", s.path, o]
        case 3: a = ["pack-raw", s.path, utoc]
        case 4: a = ["to-legacy", s.path, o]
        case 5: a = ["to-zen", s.path, utoc, "--version", ueVer]
        default: a = ["info", s.path]
        }
        let key = aes.trimmingCharacters(in: .whitespaces)
        if !key.isEmpty { a = ["--aes-key", key] + a }
        log = op == 6 && isPak ? check(s) + "\n" : ""
        busy = true
        UIApplication.shared.isIdleTimerDisabled = true
        let args = [isPak ? "repak" : "retoc"] + a
        DispatchQueue.global().async {
            let code = engine(args) { t in DispatchQueue.main.async { log = String((log + t).suffix(20000)) } }
            DispatchQueue.main.async {
                log += code == 0 ? "\nГотово: \(o)" : "\nНе получилось (код \(code))"
                busy = false
                UIApplication.shared.isIdleTimerDisabled = false
            }
        }
    }

    // разбор конца .pak и сохранение оглавления для поиска ошибок
    func check(_ f: URL) -> String {
        guard let h = try? FileHandle(forReadingFrom: f), let size = try? h.seekToEnd() else { return "Проверка не удалась" }
        let n = min(size, 12 << 20)
        try? h.seek(toOffset: size - n)
        guard let d = try? h.readToEnd() else { return "Проверка не удалась" }
        let dump = home.appending(path: f.deletingPathExtension().lastPathComponent + "_index.bin")
        try? d.write(to: dump)
        let t = [UInt8](d.suffix(300))
        func num(_ at: Int, _ len: Int) -> UInt64 { (0..<len).reversed().reduce(0) { $0 << 8 | UInt64(t[at + $1]) } }
        guard t.count > 24, let m = (1...(t.count - 24)).reversed().first(where: { num($0, 4) == 0x5A6F12E1 }) else { return "Проверка: конец .pak не найден, размер \(size)" }
        return "Проверка: размер \(size), версия \(num(m + 4, 4)), оглавление с \(num(m + 8, 8)) длиной \(num(m + 16, 8)), шифрование: \(t[m - 1] != 0 ? "да" : "нет")\nСохранено: \(dump.lastPathComponent)"
    }
}

typealias Run = @convention(c) (Int32, UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>) -> Int32

func engine(_ args: [String], _ out: @escaping (String) -> Void) -> Int32 {
    let dir = Bundle.main.bundlePath + "/Frameworks/"
    setenv("OODLE_PATH", dir + "liboodle.dylib", 1)
    guard let lib = dlopen(dir + "lib\(args[0])_lib.dylib", RTLD_NOW), let sym = dlsym(lib, "ue_run") else { out(String(cString: dlerror())); return -1 }
    let pipe = Pipe()
    pipe.fileHandleForReading.readabilityHandler = { h in
        let d = h.availableData
        if d.isEmpty { h.readabilityHandler = nil } else { out(String(decoding: d, as: UTF8.self)) }
    }
    let old1 = dup(1), old2 = dup(2)
    dup2(pipe.fileHandleForWriting.fileDescriptor, 1); dup2(pipe.fileHandleForWriting.fileDescriptor, 2)
    var argv: [UnsafeMutablePointer<CChar>?] = args.map { strdup($0) }
    let code = argv.withUnsafeMutableBufferPointer { unsafeBitCast(sym, to: Run.self)(Int32(args.count), $0.baseAddress!) }
    fflush(stdout)
    dup2(old1, 1); dup2(old2, 2); close(old1); close(old2)
    try? pipe.fileHandleForWriting.close()
    argv.forEach { free($0) }
    return code
}

struct Browser: View {
    let dir: URL
    var pickDir = false
    var pick: ((URL) -> Void)? = nil
    @State var items: [URL] = []
    var body: some View {
        List(items, id: \.self) { u in
            if u.hasDirectoryPath { NavigationLink("📁 " + u.lastPathComponent) { Browser(dir: u, pickDir: pickDir, pick: pick) } }
            else if let pick { if !pickDir { Button("📄 " + u.lastPathComponent) { pick(u) } } }
            else { NavigationLink("📄 " + u.lastPathComponent) { FileView(url: u) } }
        }
        .navigationTitle(dir.lastPathComponent)
        .toolbar { if pickDir, let pick { Button("Эту папку") { pick(dir) } } }
        .onAppear { items = ((try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil)) ?? []).sorted { $0.lastPathComponent < $1.lastPathComponent } }
    }
}

// копия оригинала перед первой правкой
func backup(_ u: URL) throws {
    let b = home.appending(path: "_backup" + u.path.replacingOccurrences(of: home.path, with: ""))
    if FileManager.default.fileExists(atPath: b.path) { return }
    try FileManager.default.createDirectory(at: b.deletingLastPathComponent(), withIntermediateDirectories: true)
    try FileManager.default.copyItem(at: u, to: b)
}

func read(_ u: URL, _ at: Int, _ n: Int) -> [UInt8] {
    guard let h = try? FileHandle(forReadingFrom: u) else { return [] }
    try? h.seek(toOffset: UInt64(at))
    return [UInt8]((try? h.read(upToCount: n)) ?? Data())
}

func write(_ u: URL, _ at: Int, _ d: Data) -> String {
    do {
        try backup(u)
        let h = try FileHandle(forUpdating: u)
        try h.seek(toOffset: UInt64(at)); try h.write(contentsOf: d); try h.close()
        return "Сохранено"
    } catch { return error.localizedDescription }
}

struct FileView: View {
    let url: URL
    @State var text: String?
    @State var enc = String.Encoding.utf8
    @State var note = ""
    var body: some View {
        VStack {
            NavigationLink("Строки: поиск и замена") { Strings(url: url) }
            NavigationLink("Байты (HEX)") { Hex(url: url) }
            Text(note)
            if let img = UIImage(contentsOfFile: url.path) { Image(uiImage: img).resizable().scaledToFit() }
            else if text != nil {
                Button("Сохранить текст") {
                    do {
                        try backup(url)
                        var d = text!.data(using: enc)!
                        if enc == .utf16LittleEndian { d = Data([0xFF, 0xFE]) + d }
                        try d.write(to: url); note = "Сохранено"
                    } catch { note = error.localizedDescription }
                }
                TextEditor(text: Binding(get: { text ?? "" }, set: { text = $0 })).font(.body.monospaced()).autocorrectionDisabled()
            }
            Spacer()
        }
        .navigationTitle(url.lastPathComponent)
        .onAppear {
            let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            note = "\(size) байт"
            if text == nil, size <= 512 * 1024, var d = try? Data(contentsOf: url) {
                if d.starts(with: [0xFF, 0xFE]) { enc = .utf16LittleEndian; d = d.dropFirst(2) }
                if let s = String(data: d, encoding: enc), !s.contains("\0") { text = s }
            }
        }
    }
}

struct Str: Identifiable { let id = UUID(); let at: Int; let text: String; let wide: Bool }

struct Strings: View {
    let url: URL
    @State var query = ""
    @State var found: [Str] = []
    @State var edit: Str?
    @State var new = ""
    @State var note = "Поиск по первым 8 МБ"
    var body: some View {
        List {
            Text(note)
            ForEach(found) { s in Button(s.text) { new = s.text; edit = s } }
        }
        .searchable(text: $query)
        .onSubmit(of: .search) { scan() }
        .onAppear { scan() }
        .alert("Новый текст", isPresented: Binding(get: { edit != nil }, set: { if !$0 { edit = nil } }), presenting: edit) { s in
            TextField("", text: $new)
            Button("Отмена", role: .cancel) {}
            Button("OK") {
                if new.utf16.count > s.text.utf16.count { note = "Слишком длинно" }
                else if !s.wide && !new.allSatisfy(\.isASCII) { note = "Здесь возможна только латиница" }
                else {
                    let p = new + String(repeating: " ", count: s.text.utf16.count - new.utf16.count)
                    note = write(url, s.at, p.data(using: s.wide ? .utf16LittleEndian : .ascii)!); scan()
                }
            }
        }
    }
    func scan() {
        let d = read(url, 0, 8 << 20)
        var out: [Str] = []
        for wide in [false, true] {
            let step = wide ? 2 : 1
            var i = 0
            var cur: [UInt16] = []
            while i <= d.count && out.count < 3000 {
                var c = -1
                if i + step <= d.count { c = Int(d[i]) | (wide ? Int(d[i + 1]) << 8 : 0) }
                if (32...126).contains(c) || (wide && (0x400...0x4FF).contains(c)) { cur.append(UInt16(c)); i += step; continue }
                if cur.count >= 4 {
                    let s = String(decoding: cur, as: UTF16.self)
                    if query.isEmpty || s.localizedCaseInsensitiveContains(query) { out.append(Str(at: i - cur.count * step, text: s, wide: wide)) }
                }
                cur = []; i += 1
            }
        }
        found = out
    }
}

struct Hex: View {
    let url: URL
    @State var at = 0
    @State var pos = ""
    @State var bytes = ""
    @State var dump = ""
    var body: some View {
        ScrollView {
            VStack {
                HStack { Button("Назад") { at = max(0, at - 512); load() }; Spacer(); Button("Дальше") { at += 512; load() } }
                TextField("Смещение", text: $pos).keyboardType(.numberPad)
                Button("Перейти") { at = max(0, Int(pos) ?? 0); load() }
                TextField("Новые байты: 0A FF", text: $bytes).autocorrectionDisabled()
                Button("Записать по смещению") {
                    let parts = bytes.split(separator: " ")
                    let b = parts.compactMap { UInt8($0, radix: 16) }
                    let size = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
                    if let p = Int(pos), p >= 0, !b.isEmpty, b.count == parts.count, p + b.count <= size { bytes = write(url, p, Data(b)); load() }
                    else { bytes = "Ошибка в смещении или байтах" }
                }
                Text(dump).font(.system(size: 10, design: .monospaced)).textSelection(.enabled)
            }.padding()
        }
        .onAppear { load() }
    }
    func load() {
        let d = read(url, at, 512)
        dump = stride(from: 0, to: d.count, by: 8).map { i in
            let row = d[i..<min(i + 8, d.count)]
            let h = row.map { String(format: "%02X", $0) }.joined(separator: " ")
            let a = row.map { (32...126).contains($0) ? String(UnicodeScalar($0)) : "." }.joined()
            return String(format: "%08d  ", at + i) + h + "  " + a
        }.joined(separator: "\n")
    }
}
