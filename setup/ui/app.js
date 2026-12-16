// Switchboard Setup's window. The work is done in Rust (src-tauri/src); this shows it and says it.
'use strict';

const { invoke } = window.__TAURI__.core;
const { listen } = window.__TAURI__.event;
const dialog = window.__TAURI__.dialog;

const $ = (id) => document.getElementById(id);
const files = {}; // option name -> chosen path
let devices = [];
let shownDevices = '';
let busy = false;

const unsaid = [];
let saying = false;

/**
 * Says `text` with the screen reader, without moving the focus. Messages are said one at a time, each put in the live
 * region alone, as a new element, which screen readers notice more reliably than changed text: with several messages
 * there at once, NVDA and VoiceOver sometimes read them all again. On Linux with Orca, which doesn't hear WebKitGTK's
 * live regions, they go to Orca itself, or speech-dispatcher, instead (speech.rs).
 */
function announce(text) {
  unsaid.push(text);
  if (!saying) sayNext();
}

async function sayNext() {
  const text = unsaid.shift();
  if (text === undefined) {
    saying = false;
    return;
  }
  saying = true;
  if (!await invoke('speak', { text }).catch(() => false)) {
    const region = $('announcer');
    region.replaceChildren();
    await new Promise((resolve) => setTimeout(resolve, 100));
    const message = document.createElement('div');
    message.textContent = text;
    region.appendChild(message);
  }
  setTimeout(sayNext, 400);
}

function setStatus(text) {
  $('device-status').textContent = text;
}

/** What a device is, and whether setup can use it. */
function describe(device) {
  const models = { H632B: 'BrailleSense 6', H620B: 'BrailleSense 6 Mini (untested)' };
  const kind = device.braillesense ? models[device.model] || 'BrailleSense 7' : device.model || 'An Android device';
  const how = device.connection === 'usb' ? 'connected by USB' : 'connected wirelessly';
  switch (device.state) {
    case 'unauthorized':
      return `${kind}, ${how}: waiting for you to allow this computer on it, in the "Allow USB debugging?" question`;
    case 'no permissions':
      return `An Android device ${how}, which this computer isn't allowed to use yet`;
    case 'offline':
      return `${kind}, ${how}: not answering`;
    case 'device': {
      if (!device.braillesense) return `${kind}, ${how}: unsupported device`;
      const has = [];
      if (device.switchboard) has.push(`Switchboard ${device.switchboard}`);
      if (device.backtalk) has.push('Backtalk');
      if (device.sandfly) has.push('SandFly');
      return `${kind}, ${how}${has.length ? `, with ${has.join(', ').replace(/, ([^,]*)$/, ' and $1')}` : ''}`;
    }
    default:
      return `${kind}, ${how}: ${device.state}`;
  }
}

function usable(device) {
  return device && device.state === 'device' && device.braillesense;
}

function selected() {
  return devices.find((d) => d.serial === $('device').value);
}

function updateButtons() {
  const device = selected();
  $('set-up').disabled = busy || !usable(device);
  $('remove').disabled = busy || !usable(device) || !device.switchboard;
}

async function refreshDevices() {
  if (busy) return;
  try {
    devices = await invoke('devices');
  } catch (e) {
    setStatus(String(e));
    return;
  }
  // On Windows, a BrailleSense plugged in without a driver doesn't show up at all, so it is looked for separately.
  const needsDriver = devices.length === 0 && await invoke('usb_driver_needed').catch(() => false);
  const summary = JSON.stringify(devices) + needsDriver;
  if (summary === shownDevices) return;
  shownDevices = summary;
  const select = $('device');
  const previous = select.value;
  select.replaceChildren(...devices.map((device) => {
    const option = document.createElement('option');
    option.value = device.serial;
    option.textContent = describe(device);
    return option;
  }));
  // Keep the same device chosen; else the first that setup can use.
  const keep = devices.find((d) => d.serial === previous) || devices.find(usable) || devices[0];
  if (keep) select.value = keep.serial;
  select.disabled = devices.length === 0;
  $('allow-usb').hidden = !devices.some((d) => d.state === 'no permissions');
  $('usb-driver').hidden = !needsDriver;
  const text = needsDriver
    ? 'A BrailleSense is plugged in, but Windows needs a driver to use it. Choose Install the USB driver for the ' +
      'BrailleSense; ' +
      'Windows asks for permission first.'
    : devices.length === 0
      ? 'No BrailleSense is connected yet. Connect it with a USB cable.'
      : devices.length === 1 ? `Found: ${describe(devices[0])}.` : `Found ${devices.length} devices.`;
  setStatus(text);
  announce(text);
  updateButtons();
}

function setUpFileChoosers() {
  for (const row of document.querySelectorAll('.file')) {
    const { option, name, ext } = row.dataset;
    const choose = document.createElement('button');
    choose.type = 'button';
    choose.textContent = `Choose ${name}`;
    const chosen = document.createElement('span');
    chosen.className = 'chosen';
    chosen.id = `${option}-chosen`;
    chosen.textContent = 'Downloaded';
    choose.setAttribute('aria-describedby', chosen.id);
    const clear = document.createElement('button');
    clear.type = 'button';
    clear.textContent = `Don't use a file for the ${name}`;
    clear.hidden = true;
    choose.addEventListener('click', async () => {
      const path = await dialog.open({ title: `Choose the ${name}`, filters: [{ name, extensions: [ext] }] });
      if (!path) return;
      files[option] = path;
      chosen.textContent = path.split(/[\\/]/).pop();
      clear.hidden = false;
      announce(`${name}: ${chosen.textContent}`);
    });
    clear.addEventListener('click', () => {
      delete files[option];
      chosen.textContent = 'Downloaded';
      clear.hidden = true;
      choose.focus();
      announce(`The ${name} is downloaded.`);
    });
    row.append(choose, ' ', chosen, ' ', clear);
  }
}

function addProgress(progress) {
  const item = document.createElement('li');
  item.textContent = progress.text;
  if (progress.kind === 'stopped') item.className = 'stopped';
  $('progress').appendChild(item);
  announce(progress.text);
}

function setBusy(value) {
  busy = value;
  for (const id of ['device', 'pair', 'connect', 'install-backtalk', 'install-sandfly', 'reader-backtalk',
    'reader-sandfly', 'reader-hims']) {
    $(id).disabled = value || (id === 'device' && devices.length === 0);
  }
  updateButtons();
}

const names = { backtalk: 'Backtalk', sandfly: 'SandFly' };

async function setUp() {
  const device = selected();
  if (!usable(device)) return;
  const reader = document.querySelector('input[name="reader"]:checked').value;
  if (reader !== 'hims' && !device[reader] && !$(`install-${reader}`).checked) {
    announce(`${names[reader]} isn't installed on the BrailleSense. Choose to install it, or choose another screen ` +
      'reader for Android apps.');
    $(`install-${reader}`).focus();
    return;
  }
  $('progress').replaceChildren();
  setBusy(true);
  await invoke('set_up', {
    serialno: device.serialno,
    options: {
      backtalk: $('install-backtalk').checked,
      sandfly: $('install-sandfly').checked,
      reader,
      switchboardApk: files.switchboardApk || null,
      backtalkApk: files.backtalkApk || null,
      sandflyApk: files.sandflyApk || null,
    },
  }).catch((e) => { addProgress({ kind: 'stopped', text: String(e) }); setBusy(false); });
}

async function remove() {
  const device = selected();
  if (!usable(device)) return;
  const sure = await dialog.ask(
    'This turns the Mobile Screen Reader back on, and removes Switchboard. Backtalk and SandFly stay installed.',
    { title: 'Remove Switchboard?', kind: 'warning', okLabel: 'Remove Switchboard', cancelLabel: 'Cancel' });
  if (!sure) return;
  $('progress').replaceChildren();
  setBusy(true);
  await invoke('remove', { serialno: device.serialno })
    .catch((e) => { addProgress({ kind: 'stopped', text: String(e) }); setBusy(false); });
}

async function run(command, args, button) {
  button.disabled = true;
  try {
    announce(await invoke(command, args));
    shownDevices = '';
    await refreshDevices();
  } catch (e) {
    announce(String(e));
  } finally {
    button.disabled = busy;
  }
}

window.addEventListener('DOMContentLoaded', async () => {
  setUpFileChoosers();
  $('device').addEventListener('change', updateButtons);
  $('set-up').addEventListener('click', setUp);
  $('remove').addEventListener('click', remove);
  $('pair').addEventListener('click', () =>
    run('pair', { address: $('pair-address').value, code: $('pair-code').value }, $('pair')));
  $('connect').addEventListener('click', () => run('connect', { address: $('connect-address').value }, $('connect')));
  $('allow-usb').addEventListener('click', () => run('allow_usb', {}, $('allow-usb')));
  $('usb-driver').addEventListener('click', () => run('install_usb_driver', {}, $('usb-driver')));
  await listen('progress', (event) => {
    addProgress(event.payload);
    if (event.payload.kind === 'done' || event.payload.kind === 'stopped') {
      setBusy(false);
      shownDevices = '';
      refreshDevices();
    }
  });
  try {
    await invoke('prepare');
  } catch (e) {
    setStatus(String(e));
    announce(String(e));
    return;
  }
  setStatus('Looking for the BrailleSense.');
  await refreshDevices();
  setInterval(refreshDevices, 3000);
});
