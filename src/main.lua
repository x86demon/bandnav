-- BandNav GPS test for the Smart Band 10 Pro. Nothing is tried before a tap, one thing at a time. It never subscribes to a topic.
-- A note in a file is written first. If the band stops in a step, the test does not go on at the next start.
-- If it stops while opening, the next start shows only a red box: no text, no timer.
local lvgl = require("lvgl")
local NOTE, LIST, SAID = "/data/bandnav_b10p_1.txt", "/data/bandnav_b10p_ls.txt", "/data/bandnav_b10p_said.txt"
local W, H = 336, 480
local ORDER = { "files", "gps", "list", "start" }
local NAME = { files = "Files", gps = "GPS", list = "List", start = "Start" }
local LIMIT = 300 -- seconds, then the GPS is let go

local result, detail, running, opening, starts = {}, {}, nil, true, 0
local function save()
  local f = assert(io.open(NOTE, "w"))
  f:write("starts=", tostring(starts), "\n")
  if opening then f:write("opening=1\n") end
  if running then f:write("running=", running, "\n") end
  for _, k in ipairs(ORDER) do if result[k] then f:write(k, "=", result[k], "\n", k, "2=", detail[k] or "", "\n") end end
  f:close()
end
local function load()
  local t, f = {}, io.open(NOTE, "r")
  if not f then return t end
  for k, v in (f:read("*a") or ""):gmatch("(%w+)=([^\n]*)") do t[k] = v end
  f:close()
  return t
end

local function box(parent, x, y, w, h, colour, radius)
  local o = lvgl.Object(parent, { x = x, y = y, w = w, h = h, bg_color = colour, bg_opa = lvgl.OPA(100), border_width = 0, pad_all = 0, radius = radius or 0 })
  o:clear_flag(lvgl.FLAG.SCROLLABLE)
  o:add_flag(lvgl.FLAG.EVENT_BUBBLE)
  return o
end
local root = box(nil, 0, 0, W, H, "#000000")

local good, old = pcall(load)
if not good then old = {} end
starts = (tonumber(old.starts) or 0) + 1
if old.opening then
  local red = box(root, 58, 205, 220, 70, "#B03020", 28)
  red:add_flag(lvgl.FLAG.CLICKABLE)
  red:onevent(lvgl.EVENT.SHORT_CLICKED, function() -- the next start is a normal one
    opening = false
    pcall(save)
    red:add_flag(lvgl.FLAG.HIDDEN)
  end)
  return
end
for _, k in ipairs(ORDER) do result[k], detail[k] = old[k], old[k .. "2"] end
if old.running then result[old.running], detail[old.running] = "STOPPED IT", "" end
local blocked = false -- for good, not only at the next start
for _, k in ipairs(ORDER) do if result[k] == "STOPPED IT" then blocked = true end end
pcall(save) -- "opening" stays in the note until the screen has worked for two seconds

local function label(parent, x, y, w, value, size, colour, align)
  return lvgl.Label(parent, { x = x, y = y, w = w, text = value, text_color = colour or "#FFFFFF", text_font = lvgl.Font("MiSans-Regular", size), text_align = align or lvgl.ALIGN.TOP_LEFT })
end
local GREY = "#9AA0A6"
label(root, 30, 22, W - 60, "GPS test, start " .. starts, 24, "#FFB000", lvgl.ALIGN.TOP_MID)
local rows, more, shown = {}, {}, {}
for i, k in ipairs(ORDER) do
  local y = i * 72 - 8
  label(root, 24, y, 70, NAME[k], 24, GREY)
  rows[k] = label(root, 94, y, W - 118, "", 24, "#FFFFFF", lvgl.ALIGN.TOP_RIGHT)
  more[k] = label(root, 24, y + 32, W - 48, "", 20, GREY, lvgl.ALIGN.TOP_RIGHT)
end
local function show(k, value, second)
  second = second or ""
  if shown[k] == value .. "|" .. second then return end
  shown[k] = value .. "|" .. second
  rows[k]:set { text = value }
  more[k]:set { text = second }
end
local function show_all() for _, k in ipairs(ORDER) do show(k, result[k] or "-", detail[k]) end end
show_all()

local button = box(root, 48, 372, W - 96, 70, "#1F5FBF", 28)
button:add_flag(lvgl.FLAG.CLICKABLE)
local caption = label(button, 0, 18, W - 96, "Wait...", 26, "#FFFFFF", lvgl.ALIGN.TOP_MID)
local function why(e) return "no: " .. tostring(e):gsub("^.*:%s*", ""):sub(1, 12) end
local function finish(k, value, second) result[k], detail[k] = value, second; show(k, value, second) end
local function next_step() for _, k in ipairs(ORDER) do if not result[k] then return k end end end

-- The GPS as a file, as on the 9 Pro. The name here may be another one. It stays open while the screen is off, or no search would ever end.
local TRY = { "sensor_gnss", "sensor_gps" }
local held, held_name, live, from, news, size, last, place_at
local function release()
  if held then pcall(held.close, held) end
  held = nil
end
local function open_gps()
  for _, name in ipairs(TRY) do
    local f = io.open("/dev/uorb/" .. name .. "0", "rb")
    if f then held, held_name = f, name; return end
  end
end
local function begin(k) live, from, news, size, last, place_at, held_name = k, os.time(), 0, 0, nil, nil, nil end
-- Where in a record two numbers look like a place. Only the position in the record is shown, never the place.
local function looks_like_place(data)
  for at = 17, math.min(#data - 7, 65), 4 do
    local lat, lon = string.unpack("<ff", data, at)
    if math.abs(lat) > 1 and math.abs(lat) <= 90 and math.abs(lon) > 0.01 and math.abs(lon) <= 180 and lat % 1 ~= 0 and lon % 1 ~= 0 then return at - 1 end
  end
end
local function look()
  local passed = os.time() - from
  if not held then open_gps() end
  if held then
    local data = held:read("*a")
    if data and #data > 0 and data ~= last then
      last, news, size = data, news + 1, #data
      place_at = looks_like_place(data)
    end
  end
  local second = held_name and held_name:sub(8) .. ", " .. news .. " new, " .. size .. " b" .. (place_at and ", at " .. place_at or "") or "no file"
  local k = live
  if place_at then
    release()
    live = nil
    finish(k, "place " .. passed .. " s", second)
  elseif passed >= LIMIT then
    release()
    live = nil
    finish(k, "no place, " .. passed .. " s", second)
  else show(k, passed .. " of " .. LIMIT .. " s", second) end
end

local BEGIN = {
  files = function() -- "ok", or the number of the error; closed at once
    local out, ok = {}, 0
    for _, name in ipairs { "sensor_gnss", "sensor_gps", "gnss_info", "sensor_compass" } do
      local f, _, code = io.open("/dev/uorb/" .. name .. "0", "rb")
      if f then f:close(); ok = ok + 1 end
      out[#out + 1] = name:gsub("sensor_", ""):gsub("gnss_info", "info"):gsub("compass", "comp") .. " " .. (f and "ok" or tostring(code))
    end
    finish("files", ok .. " of 4", table.concat(out, ", "))
  end,
  gps = function() begin("gps") end,
  list = function()
    os.execute("ls /dev/uorb > " .. LIST)
    local f = io.open(LIST, "r")
    local all = f and f:read("*a") or ""
    if f then f:close() end
    local n, names = 0, {}
    for name in all:gmatch("[%w_]+%d") do
      n = n + 1
      if name:find("gnss") or name:find("gps") then names[#names + 1] = name:gsub("sensor_", "") end
    end
    finish("list", n .. " names", #names > 0 and table.concat(names, " "):sub(1, 30) or "no gnss, no gps")
  end,
  -- Only when the open file alone gives no place. The command ends by itself after 15 messages.
  start = function()
    if (result.gps or ""):find("^place") then finish("start", "not needed"); return end
    local name = TRY[1]
    local f = io.open("/dev/uorb/" .. name .. "0", "rb")
    if f then f:close() else
      f = io.open("/dev/uorb/" .. TRY[2] .. "0", "rb")
      if f then f:close(); name = TRY[2] end
    end
    begin("start")
    os.execute("uorb_listener " .. name .. " -n 15 -t 60 > " .. SAID .. " &")
  end,
}

local step_at
local function name_button()
  if blocked then button:add_flag(lvgl.FLAG.HIDDEN); return end
  local k = next_step()
  for i, n in ipairs(ORDER) do if n == k then k = i .. "/" .. #ORDER .. "  " .. NAME[n] end end
  caption:set { text = (running or live) and "Wait..." or k or "Start again" }
end
local ticks = 0
local function tick()
  ticks = ticks + 1
  if opening and ticks >= 10 then opening = false; pcall(save); name_button() end
  if running and step_at == "tapped" then
    step_at = os.time()
    local fine, e = pcall(BEGIN[running])
    if not fine then
      release()
      live = nil
      finish(running, why(e))
    end
  end
  if live and ticks % 5 == 0 then
    local fine, e = pcall(look)
    if not fine then
      local k = live
      release()
      live = nil
      finish(k, why(e))
    end
  end
  -- A step is over when the band still works some seconds later.
  if running and step_at ~= "tapped" and os.time() - step_at >= 3 and result[running] then
    running = nil
    pcall(save)
    name_button()
  end
end
button:onevent(lvgl.EVENT.SHORT_CLICKED, function()
  if running or live or opening or blocked then return end
  local k = next_step()
  if not k then
    result, detail = {}, {}
    show_all()
    pcall(save)
    name_button()
    return
  end
  running, step_at = k, "tapped"
  if not pcall(save) then -- no note, no protection: the step is not tried
    finish(k, "no storage")
    running = nil
  end
  name_button()
end)
name_button()
local timer = lvgl.Timer { period = 200, cb = function() pcall(tick) end }
pageOnPause = function()
  timer:pause()
  running, opening = nil, false
  pcall(save)
end
pageOnResume = function()
  if live then -- the step goes on; first the note again
    running, step_at = live, os.time()
    if not pcall(save) then release(); finish(live, "no storage"); live, running = nil, nil end
  end
  name_button()
  timer:resume()
end
