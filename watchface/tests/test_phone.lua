-- Run from watchface/: lua tests/test_phone.lua [dark|light]. GPS from the phone: the message, a walk, silence, a sleeping screen, real weather, and the way back to the own GPS.
local look = arg[1] or "dark"
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
for _, name in ipairs { "demo", "forecast" } do package.preload[name] = function() error("no " .. name) end end
local M, map = require("mock"), require("trailmap")
local phone = require("phone")
local n, bad, told = 0, 0, {}
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if not told[what] then told[what] = true; print("FAIL " .. what) end end end
local grid = phone.grid(map.pts)
-- The same as PhonePlace.kt; test PhonePlaceTest compares both with one table.
local function pack(air, rest)
  local uv, temp, high = rest % 960 + 40, rest // 960 % 200, rest // 192000
  return air, uv, temp, high * 100 + (3 * air + 7 * uv + 11 * temp + 13 * high + 41) % 97
end
local function message(x, y, step)
  local a, b = math.floor((x - grid.left) / grid.unit + 0.5), math.floor((y - grid.bottom) / grid.unit + 0.5)
  return pack(math.max(0, math.min(9999, a)), math.max(0, math.min(9999, b)) + 10000 * (step % 187))
end
local function ended(count) return pack(0, 1870000 + count % 11) end

-- 1. Every place comes back within one step of the grid, and real weather never looks like a place.
for i = 0, 4000 do
  local x, y = grid.left + (i * 7919) % (9999 * grid.unit), grid.bottom + (i * 104729) % (9999 * grid.unit)
  local px, py, step = phone.decode(grid, message(x, y, i))
  ok(px and math.abs(px - x) <= grid.unit and math.abs(py - y) <= grid.unit and step == i % 187, "message " .. i)
end
ok(phone.decode(grid, ended(3)) == "ended", "end")
for s = 0, 1860, 7 do
  local sent = 1700000000 + s * 13
  local age = phone.age(sent // 10 % 187, sent + s)
  if s <= 890 then ok(age and age >= s - 10 and age <= s + 10, "age " .. s .. ": " .. tostring(age)) elseif s >= 910 and s < 1830 then ok(not age, "too old: " .. s) end
end
for s = 1, 25 do ok(phone.age((1700000000 + s) // 10 % 187, 1700000000) == 0, "the clock of the phone is ahead") end
for uv = 0, 39 do for temp = -40, 60 do ok(not phone.decode(grid, 50, uv, temp, 60), "weather") end end
for _, v in ipairs { { nil, 50, 5, 5 }, { 1.5, 50, 5, 5 }, { -1, 50, 5, 5 }, { 10000, 50, 5, 5 }, { 1, 1000, 5, 5 }, { 1, 50, 200, 5 }, { 1, 50, 5, 997 } } do ok(not phone.decode(grid, v[1], v[2], v[3], v[4]), "out of range") end

local KEYS = { "weatherCurrentAirQualityIndex", "weatherCurrentUVIndex", "weatherCurrentTemperature", "weatherCurrentHumidity" }
local all -- several parts of the watchface may listen to one value
local function open(setup, files)
  M.files, M.buzzes, M.held = files or {}, {}, 0
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz", "setup", "phone", "dataman" } do package.loaded[k] = nil end
  all = {}
  package.preload.dataman = function() return { subscribe = function(name, _, cb) all[name] = all[name] or {}; table.insert(all[name], cb) end } end
  package.preload.setup = function() return setup end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs = {}, {}
  dofile("src/main.lua")
end
local function value(name, v) for _, cb in ipairs(all[name] or {}) do cb(nil, v * 256) end end
local function send(...) for i, v in ipairs { ... } do value(KEYS[i], v) end end
local function second() M.now = M.now + 1; M.timer.cb(); local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); return s end
local function xy(s)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = math.max(0, math.min(1, (s - a[3]) / math.max(1, b[3] - a[3])))
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k
end
local function step(ago) return (M.now - (ago or 0)) // 10 end
local function at(s, aside) local x, y = xy(s); send(message(x, y + (aside or 0), step())); for _ = 1, 4 do second() end; return second() end
local function icon(p) return M.find("^" .. p .. "%.png") end
local function button(title) for _, w in ipairs(M.widgets) do if w.kind == "label" and w.p.text == title and M.visible(w) and w.parent.tap then return w.parent end end end

-- 2. A walk: the own GPS stays closed, the map follows, turns are felt.
open({ stamp = "1", gps = "phone" })
ok(icon("cs") and M.texts():find("Waiting for the phone"), "waits: " .. M.texts())
for _ = 1, 4 do second() end
at(1000); ok(icon("cg") and M.find("^m%d") and not M.texts():find("phone"), "found: " .. M.texts()); ok(M.held <= 1, "GPS of the band stays closed: " .. M.held)
M.dump("phone_live_" .. look)
local before = #M.buzzes
for s = 1006, 6000, 6 do at(s); ok(icon("cg"), "live on the walk") end
local felt = #M.buzzes - before
do -- the same walk with the own GPS feels the same
  open({ stamp = "3" })
  for s = 1000, 6000, 6 do local x, y = xy(s); for k = 1, 5 do M.place(map, x + k / 100, y, 0); second() end end
  ok(felt == #M.buzzes and felt > 0, "felt " .. felt .. ", with the own GPS " .. #M.buzzes)
  open({ stamp = "1", gps = "phone" }); for _ = 1, 4 do second() end
end
-- Nobody moves: the same place comes every minute.
for _ = 1, 10 do at(6000); for _ = 1, 60 do second() end; ok(icon("cg"), "standing still is not silence") end
-- One value of the next message is missing: not believed.
local x, y = xy(6300); local a = { message(x, y, step() + 1) }; local text = M.texts():gsub("%d%d:%d%d", ""); value(KEYS[1], a[1]); second(); second(); ok(M.texts():gsub("%d%d:%d%d", "") == text, "half a message: " .. M.texts())

-- 3. Silence, then the phone is there again.
second(); at(6000); for _ = 1, 92 do second() end
ok(icon("cy") and M.find("^g%d") and M.texts():find("Phone lost, last %d%d:%d%d"), "lost: " .. M.texts()); M.dump("phone_lost_" .. look)
at(6010); ok(icon("cg") and not M.texts():find("lost"), "back")

-- 4. The screen sleeps: the place that the band kept says itself how old it is.
local function sleep(s, ago, where) pageOnPause(); ok(M.held == 0, "nothing open while asleep"); M.now = M.now + s; pageOnResume(); local x, y = xy(where); send(message(x, y, step(ago))); second(); second() end
sleep(300, 12, 6400); ok(icon("cg") and not M.find("^g%d"), "a fresh one is live at once: " .. M.texts())
local buzzed = #M.buzzes
sleep(300, 200, 6410); second(); ok(icon("cy") and M.find("^g%d") and M.texts():find("Phone lost, last"), "an old one is grey: " .. M.texts()); ok(#M.buzzes == buzzed, "nothing is felt for an old place"); M.dump("phone_old_" .. look)
at(6410); ok(icon("cg"), "then live")
sleep(1200, 1000, 6420); ok(icon("cy") and M.find("^g%d"), "very old")
at(6420); ok(icon("cg"), "live again")
-- Nothing new after waking.
pageOnPause(); M.now = M.now + 300; pageOnResume(); for _ = 1, 4 do second() end; ok(M.texts():find("Phone lost"), "still silent after waking: " .. M.texts())

-- 5. Off the route, far away, and the end of the broadcast with real weather after it.
for _ = 1, 3 do at(6420, 120) end; ok(M.texts():find("1[0-9][0-9] m"), "off the route: " .. M.texts())
at(6420, 90000); ok(M.texts():find("Route is"), "far away")
at(6420); M.tap(480); M.tap(480); M.tap(480); ok(M.texts():find("Arrive in"), "Trip"); ok(not M.texts():find("%d%d+°"), "a place is no temperature: " .. M.texts()); ok(not M.texts():find("walked"), "no walked distance")
send(ended(4)); second(); ok(second():find("broadcast is off"), "ended: " .. M.texts())
send(40, 2, 7, 60); second(); second(); ok(M.texts():find("7°"), "weather again: " .. M.texts()); ok(M.texts():find("broadcast is off"), "still off")

-- 6. The button: always, screen on only, from the phone; the own GPS works after that.
M.tap(480); ok(M.texts():find("From phone") and icon("sp"), "settings"); M.dump("phone_settings_" .. look)
button("GPS").tap(); ok(M.texts():find("Always on"), "to the own GPS"); M.place(map, xy(6430), select(2, xy(6430)), 0); second(); second(); ok(icon("ig"), "own GPS found"); ok(M.held == 2, "open: " .. M.held)
button("GPS").tap(); ok(M.texts():find("Screen on only"), "second"); button("GPS").tap(); second(); ok(M.texts():find("From phone") and M.held <= 1, "third closes the own GPS: " .. M.held)
ok(M.files["/data/bandnav.txt"] == "1 " .. (M.files["/data/bandnav.txt"]:match("^1 (%a+)")) .. " phone on", "kept")
open({ stamp = "1" }, M.files); for _ = 1, 4 do M.tap(480) end; ok(M.texts():find("From phone"), "after opening again")
-- 7. With the own GPS nothing of this matters.
open({ stamp = "2" }); at(3000); ok(M.texts():find("GPS search") and icon("is"), "a place from the phone is not used: " .. M.texts())
print(n .. " checks, " .. bad .. " failed"); os.exit(bad == 0)
