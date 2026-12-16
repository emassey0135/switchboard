//! Setting Switchboard up on a BrailleSense: Switchboard and the screen readers chosen are downloaded on this computer and
//! installed over adb, Switchboard is given the permissions only adb can give, and then Switchboard itself, started with
//! the screen reader to use, does the rest on the BrailleSense, as when it is chosen there: it asks the screen reader to
//! let Switchboard be its braille display, turns it on, and offers its step aside script. What it says on the way comes
//! back through the log ([`follow`]).
//!
//! Apps installed over adb aren't held back by Android's restricted settings, which keep an app installed some other
//! way from being an accessibility service until the person allows it; screen readers installed before, by Switchboard
//! on the BrailleSense, are allowed here too.

use std::io::{BufRead, BufReader};
use std::path::PathBuf;
use std::sync::mpsc;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};

use crate::adb::Adb;
use crate::device::{self, BACKTALK, MOBILE_SCREEN_READER, SANDFLY, SWITCHBOARD};

/// The latest release of Switchboard, or its development build until there is a release.
const SWITCHBOARD_URLS: [&str; 2] = [
    "https://github.com/emassey0135/switchboard/releases/latest/download/switchboard.apk",
    "https://github.com/emassey0135/switchboard/releases/download/dev/switchboard.apk",
];
const SWITCHBOARD_ACTIVITY: &str = "com.extra.han.switchboard/dev.emassey0135.switchboard.SwitchboardActivity";
/// The Mobile Screen Reader's accessibility service (Reader in Switchboard).
const MOBILE_SCREEN_READER_SERVICE: &str = "com.selvashc.screenreader/com.selvashc.screenreader.ScreenReaderService";
/// A screen of the Mobile Screen Reader's own, which closes by itself (as in Switchboard).
const MOBILE_SCREEN_READER_SCREEN: &str =
    "com.selvashc.screenreader/com.google.android.accessibility.talkback.NotificationActivity";
/// Where Switchboard Setup's code for a run goes, which Switchboard checks (SetupRun in Switchboard).
const RUN_SETTING: &str = "switchboard_setup_run";
const LOG_TAG: &str = "SwitchboardSetup";

/// A screen reader for Android apps that Switchboard Setup can install.
#[derive(Clone, Copy)]
enum App {
    Backtalk,
    Sandfly,
}

impl App {
    fn name(self) -> &'static str {
        match self {
            App::Backtalk => "Backtalk",
            App::Sandfly => "SandFly",
        }
    }

    fn package(self) -> &'static str {
        match self {
            App::Backtalk => BACKTALK,
            App::Sandfly => SANDFLY,
        }
    }

    /// The same as Switchboard downloads on the BrailleSense (Reader in Switchboard).
    fn url(self) -> &'static str {
        match self {
            App::Backtalk => "https://github.com/trypsynth/backtalk/releases/download/dev/backtalk.apk",
            App::Sandfly => "https://github.com/aaron-gh/SandFly/releases/latest/download/sandfly.apk",
        }
    }
}

/// The screen reader for Android apps once setup is done.
#[derive(Deserialize, Clone, Copy, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Choice {
    /// HIMS's own Mobile Screen Reader.
    Hims,
    Backtalk,
    Sandfly,
}

impl Choice {
    /// How Switchboard names it.
    fn id(self) -> &'static str {
        match self {
            Choice::Hims => "hims",
            Choice::Backtalk => "backtalk",
            Choice::Sandfly => "sandfly",
        }
    }

    fn app(self) -> Option<App> {
        match self {
            Choice::Hims => None,
            Choice::Backtalk => Some(App::Backtalk),
            Choice::Sandfly => Some(App::Sandfly),
        }
    }
}

/// The user's choices.
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Options {
    /// Whether to install or update each screen reader.
    pub backtalk: bool,
    pub sandfly: bool,
    pub reader: Choice,
    pub switchboard_apk: Option<PathBuf>,
    pub backtalk_apk: Option<PathBuf>,
    pub sandfly_apk: Option<PathBuf>,
}

impl Options {
    fn wanted(&self) -> Vec<(App, &Option<PathBuf>)> {
        let mut apps = Vec::new();
        if self.backtalk {
            apps.push((App::Backtalk, &self.backtalk_apk));
        }
        if self.sandfly {
            apps.push((App::Sandfly, &self.sandfly_apk));
        }
        apps
    }
}

/// What the installer tells the user as setup goes.
#[derive(Serialize, Clone)]
pub struct Progress {
    /// "said": something Switchboard said on the BrailleSense; "info": something the installer is doing; "done";
    /// "stopped".
    pub kind: &'static str,
    pub text: String,
}

fn progress(kind: &'static str, text: impl Into<String>) -> Progress {
    Progress {
        kind,
        text: text.into(),
    }
}

/// Sets Switchboard up on the device with serial number `serialno`, telling `report` how it goes.
pub fn run(adb: &Adb, serialno: &str, options: &Options, report: &dyn Fn(Progress)) {
    if let Err(message) = set_up(adb, serialno, options, report) {
        report(progress("stopped", message));
    }
}

fn set_up(adb: &Adb, serialno: &str, options: &Options, report: &dyn Fn(Progress)) -> Result<(), String> {
    let serial = device::find(adb, serialno).ok_or("The BrailleSense isn't connected any more.")?;

    // Backtalk or SandFly loses the BrailleSense's keys and display while Switchboard is replaced, so the Mobile Screen
    // Reader reads until Switchboard turns the chosen one on again. Switchboard is stopped first, so that it doesn't put
    // its old choice back.
    adb.shell(&serial, &format!("am force-stop {SWITCHBOARD}"));
    let services = enabled_services(adb, &serial);
    if services
        .iter()
        .any(|s| is_reader(s) && !s.starts_with(MOBILE_SCREEN_READER))
    {
        report(progress(
            "info",
            "Turning the Mobile Screen Reader on while Switchboard is installed.",
        ));
        use_mobile_screen_reader(adb, &serial, &services);
    }

    // The screen readers first: Android gives Switchboard the permission each defines for being its braille display
    // only as Switchboard is installed, so one installed after it wouldn't let Switchboard be its display.
    for (app, file) in options.wanted() {
        let (apk, downloaded) = match file {
            Some(path) => (path.clone(), false),
            None => {
                report(progress(
                    "info",
                    format!("Downloading {} on this computer.", app.name()),
                ));
                (download(app.url(), &format!("{}.apk", app.package()))?, true)
            }
        };
        report(progress("info", format!("Installing {}.", app.name())));
        let installed = install(adb, &serial, &apk, app.name(), report, false);
        if downloaded {
            let _ = std::fs::remove_file(&apk);
        }
        installed?;
    }
    let (apk, downloaded) = match &options.switchboard_apk {
        Some(path) => (path.clone(), false),
        None => {
            report(progress("info", "Downloading Switchboard."));
            (download_first(&SWITCHBOARD_URLS, "switchboard.apk")?, true)
        }
    };
    report(progress("info", "Installing Switchboard."));
    let installed = install(adb, &serial, &apk, "Switchboard", report, true);
    if downloaded {
        let _ = std::fs::remove_file(&apk);
    }
    installed?;

    ensure_display_permissions(adb, &serial, report)?;

    // Changing which screen reader is on, and installing Backtalk, SandFly and its own updates on the BrailleSense.
    let granted = adb.shell(
        &serial,
        &format!(
            "pm grant {SWITCHBOARD} android.permission.WRITE_SECURE_SETTINGS && \
             appops set {SWITCHBOARD} REQUEST_INSTALL_PACKAGES allow && echo granted"
        ),
    );
    if !granted.text.contains("granted") {
        return Err(format!(
            "Couldn't give Switchboard its permissions: {}",
            granted.text.trim()
        ));
    }

    // On the full-size 6, HIMS's system UI can't tell Switchboard which app is in front.
    if adb.shell(&serial, "getprop ro.product.model").text.trim() == "H632B" {
        report(progress(
            "info",
            "Giving Switchboard usage access to identify the foreground app.",
        ));
        let access = adb.shell(
            &serial,
            &format!("appops set {SWITCHBOARD} GET_USAGE_STATS allow && appops get {SWITCHBOARD} GET_USAGE_STATS"),
        );
        if !access.text.contains("GET_USAGE_STATS: allow") {
            return Err("Couldn't give Switchboard usage access to identify the foreground app.".into());
        }
    } else {
        // Android 15 can restrict screen readers installed on the device before Setup ran.
        for app in [App::Backtalk, App::Sandfly] {
            adb.shell(
                &serial,
                &format!("appops set {} ACCESS_RESTRICTED_SETTINGS allow", app.package()),
            );
        }
    }

    if let Some(app) = options.reader.app() {
        let path = adb.shell(&serial, &format!("pm path {}", app.package()));
        if !path.text.contains("package:") {
            return Err(format!(
                "{} isn't installed on the BrailleSense, so it can't be the screen reader. Choose to install it.",
                app.name()
            ));
        }
    }
    hand_over(adb, &serial, options.reader, report)
}

/// Makes sure Switchboard has the permission of each screen reader installed for being its braille display. Android
/// gives it only as Switchboard is installed, so a screen reader installed after Switchboard, as on the BrailleSense, or
/// a newer Switchboard kept rather than installed here, leaves it without: Switchboard is installed again, from its own
/// copy on the BrailleSense, which gives it.
fn ensure_display_permissions(adb: &Adb, serial: &str, report: &dyn Fn(Progress)) -> Result<(), String> {
    let missing = |adb: &Adb| {
        adb.shell(serial, &format!("dumpsys package {SWITCHBOARD}"))
            .text
            .lines()
            .any(|l| l.contains("permission.BRAILLE_DISPLAY: granted=false"))
    };
    if !missing(adb) {
        return Ok(());
    }
    report(progress(
        "info",
        "Installing Switchboard again, so that Android lets it be the screen readers' braille display.",
    ));
    let path = adb.shell(serial, &format!("pm path {SWITCHBOARD}"));
    let apk = path
        .text
        .lines()
        .find_map(|l| l.trim().strip_prefix("package:"))
        .ok_or("Couldn't find Switchboard on the BrailleSense.")?
        .to_string();
    let again = adb.shell(serial, &format!("pm install -r {apk}"));
    if !again.text.contains("Success") || missing(adb) {
        return Err(format!(
            "Android didn't let Switchboard be the screen readers' braille display: {}",
            again.text.trim()
        ));
    }
    Ok(())
}

/// Installs `apk`, saying what happens if it isn't simply installed. A copy signed with another key is replaced only
/// for Switchboard (`replace_other`), such as a build from someone's own computer: Backtalk and SandFly keep their
/// settings in theirs.
fn install(
    adb: &Adb,
    serial: &str,
    apk: &std::path::Path,
    name: &str,
    report: &dyn Fn(Progress),
    replace_other: bool,
) -> Result<(), String> {
    let out = adb.install(serial, apk);
    if out.text.contains("Success") {
        return Ok(());
    }
    if out.text.contains("INSTALL_FAILED_VERSION_DOWNGRADE") {
        report(progress(
            "info",
            format!("The BrailleSense has a newer {name} already, which is kept."),
        ));
        return Ok(());
    }
    if out.text.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE") {
        if !replace_other {
            return Err(format!(
                "The BrailleSense has a copy of {name} signed by someone else. Uninstall it first, or choose its \
                 own file under the files to use."
            ));
        }
        report(progress(
            "info",
            format!(
                "The BrailleSense has a copy of {name} signed by someone else, which is replaced. Backtalk or SandFly \
                 asks again whether it may be its braille display."
            ),
        ));
        adb.on(serial, &["uninstall", SWITCHBOARD]);
        let again = adb.install(serial, apk);
        if again.text.contains("Success") {
            return Ok(());
        }
        return Err(format!("Couldn't install {name}: {}", again.text.trim()));
    }
    Err(format!("Couldn't install {name}: {}", out.text.trim()))
}

/// Starts Switchboard with the screen reader to use, and follows what it says until it is done.
fn hand_over(adb: &Adb, serial: &str, reader: Choice, report: &dyn Fn(Progress)) -> Result<(), String> {
    let code = run_code();
    // Read before Switchboard starts, so that nothing it says is missed; earlier runs have other codes.
    let mut log = adb
        .spawn(serial, &["logcat", "-v", "raw", "-s", &format!("{LOG_TAG}:I")])
        .map_err(|e| format!("Couldn't read the BrailleSense's log: {e}"))?;
    let (lines, heard) = mpsc::channel();
    let stdout = log.stdout.take().ok_or("Couldn't read the BrailleSense's log.")?;
    std::thread::spawn(move || {
        for line in BufReader::new(stdout).lines().map_while(Result::ok) {
            if lines.send(line).is_err() {
                break;
            }
        }
    });
    let result = (|| {
        adb.shell(serial, &format!("settings put global {RUN_SETTING} {code}"));
        report(progress(
            "info",
            "Switchboard carries on on the BrailleSense, and says what it is doing.",
        ));
        let started = adb.shell(
            serial,
            &format!(
                "am start -n {SWITCHBOARD_ACTIVITY} --es reader {} --es run {code}",
                reader.id()
            ),
        );
        if started.text.contains("Error") {
            return Err(format!("Couldn't start Switchboard: {}", started.text.trim()));
        }
        follow(&heard, &code, report)
    })();
    let _ = log.kill();
    let _ = log.wait();
    result
}

/// Reports what Switchboard says, from its lines in the log under `code`, until it finishes or stops.
fn follow(heard: &mpsc::Receiver<String>, code: &str, report: &dyn Fn(Progress)) -> Result<(), String> {
    let prefix = format!("{code} ");
    let started = Instant::now();
    let mut last = Instant::now();
    let mut hinted = false;
    loop {
        match heard.recv_timeout(Duration::from_secs(1)) {
            Ok(line) => {
                let Some(message) = line.trim().strip_prefix(&prefix) else {
                    continue;
                };
                last = Instant::now();
                if let Some(text) = message.strip_prefix("said: ") {
                    report(progress("said", text));
                } else if let Some(text) = message.strip_prefix("finished: ") {
                    report(progress("done", format!("{text}. Switchboard is set up.")));
                    return Ok(());
                } else if let Some(text) = message.strip_prefix("stopped: ") {
                    return Err(text.to_string());
                }
            }
            Err(mpsc::RecvTimeoutError::Timeout) => {
                if !hinted && started == last && started.elapsed() > Duration::from_secs(20) {
                    hinted = true;
                    report(progress(
                        "info",
                        "Switchboard hasn't said anything yet. If the BrailleSense is locked, unlock it.",
                    ));
                }
                if last.elapsed() > Duration::from_secs(20 * 60) {
                    return Err("Switchboard didn't finish on the BrailleSense.".into());
                }
            }
            Err(mpsc::RecvTimeoutError::Disconnected) => {
                return Err(
                    "The BrailleSense isn't connected any more. Switchboard may still finish on it, and says so there."
                        .into(),
                )
            }
        }
    }
}

/// A code for this run, which only Switchboard Setup knows (see SetupRun in Switchboard): letters and digits alone, so
/// that it needs no quoting in a command.
fn run_code() -> String {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or_default();
    format!("{nanos:x}{:x}", std::process::id())
}

fn enabled_services(adb: &Adb, serial: &str) -> Vec<String> {
    adb.shell(serial, "settings get secure enabled_accessibility_services")
        .text
        .trim()
        .split(':')
        .filter(|s| !s.is_empty() && *s != "null")
        .map(str::to_string)
        .collect()
}

/// Whether the accessibility service `service` is one of the screen readers for Android apps.
fn is_reader(service: &str) -> bool {
    [BACKTALK, SANDFLY, MOBILE_SCREEN_READER]
        .iter()
        .any(|p| service.starts_with(&format!("{p}/")))
}

/// Turns the Mobile Screen Reader on in place of Backtalk or SandFly, as Switchboard would, the other accessibility
/// services left as they are. One of its own screens is opened first, which closes by itself: Android doesn't start an
/// app it has marked as crashing again and again until it is opened, and the setting alone wouldn't start it then.
fn use_mobile_screen_reader(adb: &Adb, serial: &str, services: &[String]) {
    adb.shell(serial, &format!("am start -n {MOBILE_SCREEN_READER_SCREEN}"));
    let mut kept: Vec<&str> = services.iter().map(String::as_str).filter(|s| !is_reader(s)).collect();
    kept.push(MOBILE_SCREEN_READER_SERVICE);
    adb.on(
        serial,
        &[
            "shell",
            "settings",
            "put",
            "secure",
            "enabled_accessibility_services",
            &kept.join(":"),
        ],
    );
    adb.shell(serial, "settings put secure accessibility_enabled 1");
}

/// Downloads `url` to a file named `name` in this computer's temporary folder.
fn download(url: &str, name: &str) -> Result<PathBuf, String> {
    download_first(&[url], name)
}

/// Downloads the first of `urls` that is there, to a file named `name` in this computer's temporary folder.
fn download_first(urls: &[&str], name: &str) -> Result<PathBuf, String> {
    let client = reqwest::blocking::Client::builder()
        .timeout(None)
        .build()
        .map_err(|e| e.to_string())?;
    let mut last = String::new();
    for url in urls {
        let response = match client.get(*url).send() {
            Ok(r) => r,
            Err(e) => return Err(offline(name, e)),
        };
        if response.status() == reqwest::StatusCode::NOT_FOUND {
            last = format!("{url} isn't there");
            continue;
        }
        let mut response = response.error_for_status().map_err(|e| offline(name, e))?;
        let path = std::env::temp_dir().join(format!("switchboard-setup-{name}"));
        let mut file = std::fs::File::create(&path).map_err(|e| e.to_string())?;
        std::io::copy(&mut response, &mut file).map_err(|e| offline(name, e))?;
        return Ok(path);
    }
    Err(format!("Couldn't download {name}: {last}"))
}

fn offline(name: &str, e: impl std::fmt::Display) -> String {
    format!("Couldn't download {name} ({e}). Check that this computer is connected to the internet.")
}

/// Takes Switchboard off the BrailleSense: the Mobile Screen Reader is turned back on, and Switchboard uninstalled.
/// Backtalk and SandFly stay installed.
pub fn remove(adb: &Adb, serialno: &str, report: &dyn Fn(Progress)) {
    let Some(serial) = device::find(adb, serialno) else {
        report(progress("stopped", "The BrailleSense isn't connected any more."));
        return;
    };
    report(progress(
        "info",
        "Turning the Mobile Screen Reader on, and removing Switchboard.",
    ));
    adb.shell(&serial, &format!("am force-stop {SWITCHBOARD}"));
    let services = enabled_services(adb, &serial);
    use_mobile_screen_reader(adb, &serial, &services);
    let removed = adb.on(&serial, &["uninstall", SWITCHBOARD]);
    adb.shell(&serial, &format!("settings delete global {RUN_SETTING}"));
    if !removed.text.contains("Success") && !removed.text.contains("Unknown package") {
        report(progress(
            "stopped",
            format!("Switchboard couldn't be removed: {}", removed.text.trim()),
        ));
        return;
    }
    report(progress(
        "done",
        "Switchboard is removed, and the Mobile Screen Reader reads Android apps. Backtalk and SandFly, if they were \
         installed, are still there; uninstall them in Android's settings if you don't want them.",
    ));
}

#[cfg(test)]
mod tests {
    use super::{is_reader, run_code};

    #[test]
    fn run_codes_need_no_quoting() {
        let code = run_code();
        assert!(!code.is_empty());
        assert!(code.chars().all(|c| c.is_ascii_hexdigit()));
    }

    #[test]
    fn readers() {
        assert!(is_reader(
            "io.github.aaron_gh.sandfly/com.google.android.marvin.talkback.TalkBackService"
        ));
        assert!(is_reader(
            "com.selvashc.screenreader/com.selvashc.screenreader.ScreenReaderService"
        ));
        assert!(!is_reader("com.example.other/.Service"));
        assert!(!is_reader("fyi.quin.backtalkextra/.Service"));
    }
}
