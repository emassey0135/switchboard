// BrailleSense step aside, a Backtalk script for the HIMS BrailleSense 7 with Switchboard.
//
// The BrailleSense's own apps, and apps made for it (com.extra.han.*, such as Switchboard itself), speak and show
// braille themselves, so Backtalk stays quiet in them instead of talking over them. Switchboard installs this.

export const manifest = {
  id: 'braillesense-step-aside',
  name: 'BrailleSense step aside',
  version: '1.0',
  author: 'Elijah Massey',
  description:
    "Keeps Backtalk quiet in the BrailleSense's own apps and in apps made for it, which speak for themselves, so " +
    "the two don't speak over each other.",
  minApiVersion: 1,
  testedApiVersion: 3,
  // Runs in every app: 'screen' lets it see which app is in front, and 'speech' lets it drop speech.
  permissions: ['screen', 'speech'],
};

// The packages HIMS's own Mobile Screen Reader leaves alone, as Switchboard does.
const NATIVE = [
  'com.jawon', 'com.selvas', 'com.infraware', 'com.selvashc', 'com.extra.han', 'com.personal.han', 'com.nattiq',
  'com.siloam.mobile.', 'org.actlab.han', 'kr.nise.iryo', 'kr.ac.kaist.aailab',
];
const ANDROID = ['com.selvashc.han.exchange', 'com.selvashc.defaultinstaller'];

function nativeInFront() {
  const app = backtalk.app;
  const pkg = app && app.package;
  if (typeof pkg !== 'string') return false;
  if (pkg.startsWith('com.infrawaretech.') || ANDROID.includes(pkg)) return false;
  return NATIVE.some((prefix) => pkg.startsWith(prefix));
}

// Before Backtalk says anything, say nothing while one of the BrailleSense's own apps is in front.
backtalk.onSpeech(() => (nativeInFront() ? false : undefined));
