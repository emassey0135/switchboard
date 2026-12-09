-- BrailleSense step aside, a SandFly script for the HIMS BrailleSense 7 with Switchboard.
--
-- The BrailleSense's own apps, and apps made for it (com.extra.han.*, such as Switchboard itself), speak and show
-- braille themselves, so SandFly stays quiet in them instead of talking over them. Switchboard installs this. It is
-- the Lua version of the Backtalk script of the same name.

local manifest = {
  id = 'braillesense-step-aside',
  name = 'BrailleSense step aside',
  author = 'Elijah Massey',
  version = '1.0',
  description = "Keeps SandFly quiet in the BrailleSense's own apps and in apps made for it, which speak for themselves, so the two don't speak over each other.",
  minApiVersion = 1,
  testedApiVersion = 8,
  -- Runs in every app: 'screen' lets it see which app is in front, and 'speech' lets it drop speech.
  permissions = { 'screen', 'speech' },
}

-- The packages HIMS's own Mobile Screen Reader leaves alone, as Switchboard does.
local NATIVE = {
  'com.jawon', 'com.selvas', 'com.infraware', 'com.selvashc', 'com.extra.han', 'com.personal.han', 'com.nattiq',
  'com.siloam.mobile.', 'org.actlab.han', 'kr.nise.iryo', 'kr.ac.kaist.aailab',
}
local ANDROID = { ['com.selvashc.han.exchange'] = true, ['com.selvashc.defaultinstaller'] = true }

local function isNative(pkg)
  if type(pkg) ~= 'string' then return false end
  if pkg:sub(1, 18) == 'com.infrawaretech.' or ANDROID[pkg] then return false end
  for _, prefix in ipairs(NATIVE) do
    if pkg:sub(1, #prefix) == prefix then return true end
  end
  return false
end

-- Speech hooks share 30 milliseconds, so this is worked out when the app in front changes, not for each thing said.
local quiet = false

-- Also called when the script loads, with the app in front then.
sf.onAppEnter(function(app) quiet = isNative(app and app.package) end)

-- Before SandFly says anything, say nothing while one of the BrailleSense's own apps is in front.
sf.onSpeech(function()
  if quiet then return false end
end)
