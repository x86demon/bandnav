-- Starts the watchface. When that fails, the time and a message stay on the screen, and the band can be used as before.
-- A mark in a file tells an opening that never came to its end: the band stood still and was restarted. Then only a clock opens,
-- and the map waits for a tap. Without this the band would stand still again after every restart.
local MARK, SETTLED_S = "/data/bandnav_start.txt", 3
-- What the app knows of the device; a Smart Band 9 Pro needs none of this.
local function optional(name) local ok, t = pcall(require, name); return ok and type(t) == "table" and t or nil end
if package and package.loaded then package.loaded.screen, package.loaded.letters, package.loaded.glyphs = nil, nil, nil end
local screen, letters = optional("screen") or {}, optional("letters")
local W, H, NARROW = screen.w or 336, screen.h or 480, screen.narrow
local function mark(text)
  pcall(function()
    local f = io.open(MARK, "w")
    if f then f:write(text); f:close() end
  end)
end
local function last_start()
  local words
  pcall(function()
    local f = io.open(MARK, "r")
    if f then words = f:read("*a"); f:close() end
  end)
  return words
end

local face
local function settle()
  if face and face.after then face.after = nil; mark("fine") end
end

-- A screen that needs nothing of the map. Everything on it lets a long press through, which opens the list of watchfaces.
local function plain(title, words, small, button, action)
  local lvgl = require("lvgl")
  -- Letters that are pictures have the colours of the map.
  local C = letters and letters.colours or { bg = "#000000", text = "#FFFFFF", alert = "#FFB000", card = "#1B1F27", muted = "#9AA0A6" }
  local function box(parent, x, y, w, h, colour, radius)
    local o = lvgl.Object(parent, { x = x, y = y, w = w, h = h, bg_color = colour, bg_opa = lvgl.OPA(100), border_width = 0, pad_all = 0, radius = radius })
    o:clear_flag(lvgl.FLAG.SCROLLABLE)
    o:add_flag(lvgl.FLAG.EVENT_BUBBLE)
    return o
  end
  local root = box(nil, 0, 0, W, H, C.bg, 0)
  local function text(parent, x, y, w, h, size, colour, value)
    if letters then
      local t = letters.text(parent, x, y, w, size, colour, lvgl.ALIGN.TOP_MID, SCRIPT_PATH or "")
      t:set { text = value }
      return t
    end
    return lvgl.Label(parent, { x = x, y = y, w = w, h = h, text = value, text_color = colour, text_font = lvgl.Font("MiSans-Regular", size), text_align = lvgl.ALIGN.TOP_MID })
  end
  local x = NARROW and 10 or 30
  local w = W - 2 * x
  local clock = text(root, x, 70, w, 64, 52, C.text, os.date("%H:%M", os.time()))
  text(root, x, 160, w, 36, NARROW and 20 or 24, C.alert, title)
  text(root, x, 202, w, 80, 20, letters and C.muted or C.text, words)
  if button then
    local bw = w - 16
    local b = box(root, x + 8, 296, bw, 84, C.card, 26)
    b:add_flag(lvgl.FLAG.CLICKABLE)
    text(b, 0, 26, bw, 36, NARROW and 20 or 24, C.text, button)
    b:onevent(lvgl.EVENT.SHORT_CLICKED, function() action(root) end)
  end
  text(root, x, button and 400 or 320, w, button and 56 or 110, 18, C.muted, small)
  local function tick() pcall(function() clock:set { text = os.date("%H:%M", os.time()) } end) end
  local timer = lvgl.Timer { period = 10000, cb = tick }
  return { pause = function() timer:pause() end, resume = function() tick(); timer:resume() end }
end

local function open()
  mark("opening")
  local ok, result = pcall(function()
    -- Another route may have been open before: never use its map.
    if package and package.loaded then
      for _, name in ipairs { "hike", "trailmap", "theme", "trail", "ahead", "walk", "trip", "weather", "settings", "buzz", "setup", "forecast", "marks", "streets", "demo", "phone", "friends", "compact" } do package.loaded[name] = nil end
    end
    require("theme").path = SCRIPT_PATH or ""
    return require(screen.script or "hike")
  end)
  if ok and type(result) == "table" then
    face = result
    face.after = { seconds = SETTLED_S, run = settle }
    return
  end
  mark("fine") -- an error that Lua reports does not stop the band
  local shown, screen = pcall(plain, "Map error", "Choose another watchface and build this one again", "Error " .. tostring(result):sub(-90))
  face = shown and screen or { pause = function() end, resume = function() end }
end

-- On a device that nobody has tried yet the first opening also waits for a tap.
local last = last_start()
local again = last == "opening"
if again or screen.careful and last ~= "fine" then
  local shown, screen = pcall(plain, again and "Stopped last time" or "Test version", again and "The map did not open" or "Not tried on this device yet", NARROW and "Or choose another watchface" or "Or hold the screen to choose another one", "Open the map", function(root)
    if face.opened then return end
    face.opened = true
    face.pause()
    root:add_flag(require("lvgl").FLAG.HIDDEN)
    open()
  end)
  if shown then face = screen else open() end
else
  open()
end

pageOnPause = function() settle(); face.pause() end
pageOnResume = function() face.resume() end
