-- Starts the watchface. When that fails, the time and a message stay on the screen, and the band can be used as before.
-- A mark in a file tells an opening that never came to its end: the band stood still and was restarted. Then only a clock opens,
-- and the map waits for a tap. Without this the band would stand still again after every restart.
local MARK, SETTLED_S = "/data/bandnav_start.txt", 3
local function mark(text)
  pcall(function()
    local f = io.open(MARK, "w")
    if f then f:write(text); f:close() end
  end)
end
local function unfinished()
  local yes = false
  pcall(function()
    local f = io.open(MARK, "r")
    if f then yes = f:read("*a") == "opening"; f:close() end
  end)
  return yes
end

local face
local function settle()
  if face and face.after then face.after = nil; mark("fine") end
end

-- A screen that needs nothing of the map. Everything on it lets a long press through, which opens the list of watchfaces.
local function plain(title, words, small, button, action)
  local lvgl = require("lvgl")
  local function box(parent, x, y, w, h, colour, radius)
    local o = lvgl.Object(parent, { x = x, y = y, w = w, h = h, bg_color = colour, bg_opa = lvgl.OPA(100), border_width = 0, pad_all = 0, radius = radius })
    o:clear_flag(lvgl.FLAG.SCROLLABLE)
    o:add_flag(lvgl.FLAG.EVENT_BUBBLE)
    return o
  end
  local root = box(nil, 0, 0, 336, 480, "#000000", 0)
  local function text(parent, x, y, w, h, size, colour, value)
    return lvgl.Label(parent, { x = x, y = y, w = w, h = h, text = value, text_color = colour, text_font = lvgl.Font("MiSans-Regular", size), text_align = lvgl.ALIGN.TOP_MID })
  end
  local clock = text(root, 30, 70, 276, 64, 52, "#FFFFFF", os.date("%H:%M", os.time()))
  text(root, 30, 160, 276, 36, 24, "#FFB000", title)
  text(root, 30, 202, 276, 80, 20, "#FFFFFF", words)
  if button then
    local b = box(root, 38, 296, 260, 84, "#1B1F27", 26)
    b:add_flag(lvgl.FLAG.CLICKABLE)
    text(b, 0, 26, 260, 36, 24, "#FFFFFF", button)
    b:onevent(lvgl.EVENT.SHORT_CLICKED, function() action(root) end)
  end
  text(root, 30, button and 400 or 320, 276, button and 56 or 110, 18, "#9AA0A6", small)
  local function tick() pcall(function() clock:set { text = os.date("%H:%M", os.time()) } end) end
  local timer = lvgl.Timer { period = 10000, cb = tick }
  return { pause = function() timer:pause() end, resume = function() tick(); timer:resume() end }
end

local function open()
  mark("opening")
  local ok, result = pcall(function()
    -- Another route may have been open before: never use its map.
    if package and package.loaded then
      for _, name in ipairs { "hike", "trailmap", "theme", "trail", "ahead", "walk", "trip", "weather", "settings", "buzz", "setup", "forecast", "marks", "streets", "demo" } do package.loaded[name] = nil end
    end
    require("theme").path = SCRIPT_PATH or ""
    return require("hike")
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

if unfinished() then
  local shown, screen = pcall(plain, "Stopped last time", "The map did not open", "Or hold the screen to choose another one", "Open the map", function(root)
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
