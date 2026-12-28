import pathlib,re
def sub(f,a,b):
    p=pathlib.Path(f); s=p.read_text(); assert a in s,(f,a); p.write_text(s.replace(a,b,1))
sub('repak/oodle_loader/src/lib.rs','target_os = "android"), target_arch','target_os = "android", target_os = "ios"), target_arch')
# CLI -> динамическая библиотека: iOS не даёт запускать отдельные программы
for n in ['repak','retoc']:
    d=f'{n}/{n}_cli'
    c=pathlib.Path(d+'/Cargo.toml')
    t=re.sub(r'\[\[bin\]\]\nname = .*\npath = .*\n',f'[lib]\nname = "{n}_lib"\npath = "src/main.rs"\n',c.read_text())
    assert '[lib]' in t; c.write_text(t)
    m=d+'/src/main.rs'
    sub(m,'fn main()','pub fn run(argv: Vec<String>)')
    sub(m,'let args = Args::parse();','let args = match Args::try_parse_from(argv) { Ok(a) => a, Err(e) => { println!("{e}"); return Ok(()); } };')
    with open(m,'a') as f: f.write('''
#[unsafe(no_mangle)]
pub extern "C" fn ue_run(argc: i32, argv: *const *const std::ffi::c_char) -> i32 {
    let v: Vec<String> = (0..argc as usize).map(|i| unsafe { std::ffi::CStr::from_ptr(*argv.add(i)) }.to_string_lossy().into_owned()).collect();
    match std::panic::catch_unwind(|| run(v)) { Ok(Ok(())) => 0, Ok(Err(e)) => { println!("Error: {e:?}"); 1 } Err(_) => 2 }
}
''')
