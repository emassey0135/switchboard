//! Finding BrailleSenses connected to this computer, and what is installed on each.

use std::collections::HashMap;
use std::sync::Mutex;

use serde::Serialize;

use crate::adb::Adb;

/// Devices already checked, by adb's name for them, so that each isn't asked again every few seconds: a device is
/// checked when it appears, when it is connected differently, or when [`forget_checks`] says it has changed.
static CHECKED: Mutex<Option<HashMap<String, Device>>> = Mutex::new(None);

/// Checks every device again the next time they are listed, as after setting one up.
pub fn forget_checks() {
    *CHECKED.lock().unwrap() = None;
}

pub const SWITCHBOARD: &str = "com.extra.han.switchboard";
pub const BACKTALK: &str = "fyi.quin.backtalk";
pub const SANDFLY: &str = "io.github.aaron_gh.sandfly";
/// HIMS's Mobile Screen Reader, which comes with the BrailleSense.
pub const MOBILE_SCREEN_READER: &str = "com.selvashc.screenreader";

/// A device adb can see.
#[derive(Serialize, Clone)]
pub struct Device {
    /// adb's name for it, which changes with how it is connected.
    pub serial: String,
    /// The device's own serial number, which doesn't.
    pub serialno: String,
    /// "usb" or "wireless".
    pub connection: String,
    /// What adb reports: "device", "unauthorized", "offline", or "no permissions".
    pub state: String,
    pub model: String,
    /// Whether Switchboard supports this BrailleSense.
    pub braillesense: bool,
    /// The version of Switchboard installed on it, if it is.
    pub switchboard: Option<String>,
    pub backtalk: bool,
    pub sandfly: bool,
}

/// Every device adb can see, checked as far as its state allows.
pub fn list(adb: &Adb) -> Vec<Device> {
    let out = adb.run(&["devices", "-l"]);
    let mut checked = CHECKED.lock().unwrap();
    let previous = checked.take().unwrap_or_default();
    let mut devices = Vec::new();
    for line in out.text.lines().skip(1) {
        let mut words = line.split_whitespace();
        let Some(serial) = words.next() else { continue };
        let rest: Vec<&str> = words.collect();
        // "no permissions" is two words, followed by a reason in brackets.
        let state = if line.contains("no permissions") {
            "no permissions".to_string()
        } else {
            rest.first().map(|s| s.to_string()).unwrap_or_default()
        };
        let model = rest
            .iter()
            .find_map(|w| w.strip_prefix("model:"))
            .unwrap_or("")
            .replace('_', " ");
        let connection =
            if rest.iter().any(|w| w.starts_with("usb:")) || !serial.contains(':') && !serial.contains("._adb-tls") {
                "usb"
            } else {
                "wireless"
            };
        let mut device = Device {
            serial: serial.to_string(),
            serialno: String::new(),
            connection: connection.to_string(),
            state,
            model,
            braillesense: false,
            switchboard: None,
            backtalk: false,
            sandfly: false,
        };
        if device.state == "device" {
            match previous.get(serial) {
                Some(known) => device = known.clone(),
                None => check(adb, &mut device),
            }
        }
        devices.push(device);
    }
    *checked = Some(
        devices
            .iter()
            .filter(|d| d.state == "device")
            .map(|d| (d.serial.clone(), d.clone()))
            .collect(),
    );
    devices
}

/// What the device is, and what is installed on it, in one command.
fn check(adb: &Adb, device: &mut Device) {
    let out = adb.shell(
        &device.serial,
        &format!(
            "echo serialno=$(getprop ro.serialno); echo product=$(getprop ro.product.device); pm list packages; \
             dumpsys package {SWITCHBOARD} | grep -m1 versionName="
        ),
    );
    let mut packages = Vec::new();
    for line in out.text.lines().map(str::trim) {
        if let Some(serialno) = line.strip_prefix("serialno=") {
            device.serialno = serialno.to_string();
        } else if let Some(product) = line.strip_prefix("product=") {
            device.braillesense = supported(product, &device.model);
        } else if let Some(package) = line.strip_prefix("package:") {
            packages.push(package.to_string());
        } else if let Some(version) = line.strip_prefix("versionName=") {
            device.switchboard = Some(version.to_string());
        }
    }
    let has = |p: &str| packages.iter().any(|q| q == p);
    device.braillesense &= has(MOBILE_SCREEN_READER);
    device.backtalk = has(BACKTALK);
    device.sandfly = has(SANDFLY);
    if !has(SWITCHBOARD) {
        device.switchboard = None;
    }
}

pub fn is_six(model: &str) -> bool {
    matches!(model, "H632B" | "H620B")
}

fn supported(product: &str, model: &str) -> bool {
    product.starts_with("BrailleSense7") || (product.starts_with("BrailleSense") && is_six(model))
}

#[test]
fn supported_models() {
    assert!(supported("BrailleSense7", "H732B"));
    assert!(supported("BrailleSense", "H632B"));
    assert!(supported("BrailleSense", "H620B"));
    assert!(supported("BrailleSenseMini", "H620B"));
    assert!(!supported("other", "H620B"));
    assert!(!supported("BrailleSense", "unknown"));
    assert!(!supported("other", "H632B"));
}

/// adb's current name for the device with this serial number, however it is connected now.
pub fn find(adb: &Adb, serialno: &str) -> Option<String> {
    let out = adb.run(&["devices"]);
    for line in out.text.lines().skip(1) {
        let mut words = line.split_whitespace();
        let (Some(serial), Some("device")) = (words.next(), words.next()) else {
            continue;
        };
        if adb.shell(serial, "getprop ro.serialno").text.trim() == serialno {
            return Some(serial.to_string());
        }
    }
    None
}
