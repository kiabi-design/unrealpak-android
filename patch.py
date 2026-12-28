import re,pathlib
def sub(f,a,b):
    p=pathlib.Path(f); s,n=re.subn(a,b,p.read_text())
    assert n, (f,a); p.write_text(s)
o='repak/oodle_loader/src/lib.rs'
sub(o,r'all\(target_os = "linux", target_arch = "aarch64"\)','all(any(target_os = "linux", target_os = "android"), target_arch = "aarch64")')
# Android: только библиотека, выбранная пользователем, без скачивания
sub(o,r'fn fetch_oodle\(\) -> Result<std::path::PathBuf> \{','fn fetch_oodle() -> Result<std::path::PathBuf> {\n    if let Some(p) = std::env::var_os("OODLE_PATH") { return Ok(p.into()); }\n    if cfg!(target_os = "android") { return Err(std::io::Error::new(std::io::ErrorKind::NotFound, "Oodle library not selected").into()); }')
sub('retoc/Cargo.toml',r'(?m)^oodle_loader = .*$','oodle_loader = { path = "../repak/oodle_loader" }')
sub('retoc/Cargo.toml',r'(?m)^repak = \{ git.*$','repak = { path = "../repak/repak", features = ["oodle"] }')
