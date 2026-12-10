//! Running adb, which comes from Google's platform-tools ([`crate::platform_tools`]).

use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};

/// What a command printed (its output and errors together) and whether it succeeded.
pub struct Output {
    pub ok: bool,
    pub text: String,
}

#[derive(Clone)]
pub struct Adb {
    path: PathBuf,
}

impl Adb {
    pub fn new(path: PathBuf) -> Self {
        Adb { path }
    }

    /// Runs adb with `args`.
    pub fn run(&self, args: &[&str]) -> Output {
        let mut command = Command::new(&self.path);
        command.args(args);
        hide_window(&mut command);
        match command.output() {
            Ok(out) => {
                let mut text = String::from_utf8_lossy(&out.stdout).into_owned();
                text.push_str(&String::from_utf8_lossy(&out.stderr));
                Output {
                    ok: out.status.success(),
                    text,
                }
            }
            Err(e) => Output {
                ok: false,
                text: e.to_string(),
            },
        }
    }

    /// Runs adb for the device `serial`.
    pub fn on(&self, serial: &str, args: &[&str]) -> Output {
        let mut all = vec!["-s", serial];
        all.extend_from_slice(args);
        self.run(&all)
    }

    /// Runs a shell command on the device, as the shell user. Its words are joined with spaces and read again by the
    /// device's shell, so nothing in it may need quoting.
    pub fn shell(&self, serial: &str, command: &str) -> Output {
        self.on(serial, &["shell", command])
    }

    /// Starts adb for the device `serial` without waiting for it, its output to be read as it comes, such as the log
    /// as it is written.
    pub fn spawn(&self, serial: &str, args: &[&str]) -> std::io::Result<Child> {
        let mut command = Command::new(&self.path);
        command
            .args(["-s", serial])
            .args(args)
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::null());
        hide_window(&mut command);
        command.spawn()
    }

    pub fn install(&self, serial: &str, apk: &Path) -> Output {
        self.on(serial, &["install", "-r", &apk.to_string_lossy()])
    }
}

#[cfg(windows)]
fn hide_window(command: &mut Command) {
    use std::os::windows::process::CommandExt;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    command.creation_flags(CREATE_NO_WINDOW);
}

#[cfg(not(windows))]
fn hide_window(_: &mut Command) {}
