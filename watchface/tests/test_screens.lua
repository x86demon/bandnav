-- Run from watchface/: lua tests/test_screens.lua [dark|light]. Panel without heights, weather, overview arrow, walking speed, mixed up finish.
local look = arg[1] or "dark"
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
package.preload.demo = function() error("no demo") end
local M, real = require("mock"), require("trailmap")
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; print("FAIL " .. what) end end
local function copy(changes)
  local c = {}
  for k, v in pairs(real) do c[k] = v end
  for k, v in pairs(changes or {}) do if v == false then c[k] = nil else c[k] = v end end
  return c
end
-- A new watchface on the given route.
local function open(map)
  M.files = {}
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz" } do package.loaded[k] = nil end
  package.preload.trailmap = function() return map end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs = {}, {}
  dofile("src/main.lua")
end
local function second() M.now = M.now + 1; M.timer.cb(); local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); return s end
local function shot(name) M.dump(name .. "_" .. look) end
local function xy(map, s)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = (s - a[3]) / (b[3] - a[3])
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360
end
local function at(map, s) local x, y, a = xy(map, s); M.place(map, x, y, a); return second() end
local function find_text(pattern) for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and tostring(w.p.text):find(pattern) then return w end end end

-- The panel at the bottom of the map.
for _, c in ipairs {
  { "flat", copy { heights = false, flat = 5 }, "Flat route, 5 m" },
  { "level", copy { heights = false, flat = 0 }, "Flat route" },
  { "noheights", copy { heights = false }, "No heights in this route" },
} do
  open(c[2]); at(c[2], 2700)
  ok(not find_text(c[3]), c[1] .. ": closed at first")
  ok(M.tap(50), "bar can be tapped")
  local w = find_text(c[3])
  ok(w and w.p.text == c[3], c[1] .. ": message shown: " .. M.texts())
  if c[1] ~= "level" then shot(c[1]) end
  ok(M.tap(56), "panel can be tapped"); ok(not find_text(c[3]), c[1] .. ": the panel closes")
  ok(M.tap(50) and find_text(c[3]) and M.tap(50) and not find_text(c[3]), c[1] .. ": the bar opens and closes")
  for _ = 1, 5 do M.tap(480); ok(not second():find("Error"), c[1] .. ": other screens") end
  -- Trip shows no tiles that can never have a number.
  for _, gps in ipairs { "always", "screen" } do
    package.preload.setup = function() return { stamp = "1", gps = gps } end; package.loaded.setup = nil
    open(c[2]); for s = 1200, 1320, 10 do M.now = M.now + 9; at(c[2], s) end; for _ = 1, 3 do M.tap(480) end; second()
    local s = M.texts(); ok(s:find("Arrive") and s:find("battery"), c[1] .. ": Trip " .. s)
    ok(not s:find("%-%-") and not s:find("climb left") and not s:find("descent left") and not s:find("| height"), c[1] .. ": no empty tiles: " .. s)
    ok((s:find("average") ~= nil) == (gps == "always"), c[1] .. ": average speed: " .. s)
    ok(s:find(c[1] == "flat" and "within 5 m" or c[1] == "level" and "all the way" or "No heights in this route"), c[1] .. ": says why: " .. s)
    local first = find_text(gps == "always" and "^average$" or "^battery$").p.y; ok(first == 278, c[1] .. ": the first row at the usual place: " .. first)
    shot("trip_" .. c[1] .. "_" .. gps)
  end
  package.preload.setup, package.loaded.setup = nil, nil
end
open(real); at(real, 2700); M.tap(50); ok(M.tap(116), "the climb closes with a tap as before"); ok(not M.texts():find("Flat") and not M.texts():find("No heights"), "no message with heights")

-- The row at the bottom of the map: the next place, else the arrival. Large letters, inside the screen, and nothing of the line it replaced.
local trip = require("trip")
local function row() local t = {}; for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and w.p.text ~= "" and w.parent.p.y == 430 and w.parent.p.h == 50 then t[#t + 1] = w end end; return t end
local places = 0
open(real)
for s = 0, real.total - 20, 20 do
  at(real, s); local t = row()
  ok(#t == 2, s .. ": a name and a value, " .. #t)
  local a, b = t[1], t[2]
  ok(a.p.text_font == 24 and b.p.text_font == 24, s .. ": letters as those of the clock")
  ok(a.p.x + trip.width(a.p.text, a.p.text_font) + 10 <= 312 - trip.width(b.p.text, b.p.text_font), s .. ": no overlap: " .. a.p.text .. " | " .. b.p.text)
  if M.find("^p%a%.") then places = places + 1; ok(b.p.text:find("m$"), s .. ": a distance: " .. b.p.text) else ok(a.p.text == "Arrive" and b.p.text:find("^%d%d:%d%d$"), s .. ": the arrival: " .. a.p.text .. " " .. b.p.text) end
end
ok(places > 20 and row()[1].p.text == "Arrive", "places on the way " .. places .. ", then the arrival")
open(real); at(real, 840); shot("row_hut"); at(real, 2700); shot("row_top"); M.tap(50); second(); shot("row_climb")
at(real, 5200); shot("row_arrive")
local far = copy { points = { { at = 7000, kind = "hut", name = "Schronisko na Szrenicy" } }, heights = false }
open(far); at(far, 100); local t = row()
ok(t[1].p.text:find("^Schronisko.*%.$") and t[1].p.x + trip.width(t[1].p.text, 24) + 10 <= 312 - trip.width(t[2].p.text, 24), "a long name is cut: " .. t[1].p.text .. " " .. t[2].p.text)
open(real); at(real, 840); ok(row()[1].p.text == "Betyna", "a usual name is whole")

-- Off the route only Ahead shows the way back; Trip keeps its numbers and says so below them.
local rows_at
for _, c in ipairs { { "hills", real }, { "flat", copy { heights = false, flat = 5 } }, { "noheights", copy { heights = false } } } do
  open(c[2]); for s = 1200, 1320, 10 do M.now = M.now + 9; at(c[2], s) end
  local x, y, a = xy(c[2], 1320)
  for d = 10, 150, 10 do M.place(c[2], x + math.cos(math.rad(a)) * d, y - math.sin(math.rad(a)) * d, a); second() end
  ok(row()[1].p.text == "Arrive", c[1] .. ": no next place off the route")
  M.tap(480); ok(find_text("^Off the route %d+ m$"), c[1] .. ": Overview says it")
  M.tap(480); ok(find_text("back to the trail"), c[1] .. ": Ahead shows the way back")
  M.tap(480); local s = second()
  ok(not find_text("back to the trail") and s:find("Arrive") and s:find("battery") and s:find("average"), c[1] .. ": Trip stays: " .. s)
  ok(find_text("^Off the route %d+ m$"), c[1] .. ": Trip says it: " .. s)
  local y1 = find_text("^average$").p.y; rows_at = rows_at or y1; ok(y1 == rows_at, c[1] .. ": the rows begin at " .. y1 .. " as with heights")
  shot("trip_off_" .. c[1])
  local x1, y1 = xy(c[2], 1330); M.place(c[2], x1, y1, a); for _ = 1, 3 do second() end
  ok(not find_text("Off the route"), c[1] .. ": and stops on the route: " .. M.texts())
end

-- Overview: an arrow with the walking direction.
open(real); at(real, 7500); M.tap(480)
local _, _, angle = xy(real, 7500)
local arrow = M.find("^o%d")
ok(arrow and arrow.p.src == "o" .. math.floor(angle / 22.5 + 0.5) % 16 .. ".png", "arrow shows the direction")
shot("over_blue")
M.now = M.now + 20; M.timer.cb(); ok(M.find("^q%d") and not M.find("^o%d+%."), "grey without GPS"); shot("over_grey")
M.place(real, 90000, 40000, 10); second(); ok(not M.find("^[oq]%d"), "no arrow far away")
open(real); M.tap(480); ok(not M.find("^[oq]%d"), "no arrow before the first position")

-- Weather of the band, on Trip only: the band knows nothing of later hours. Raw values are times 256.
local function band_weather(t, sky)
  M.subs.weatherCurrentTemperature(nil, t and t * 256 or nil); M.subs.weatherCurrentWeather(nil, sky and sky * 256 or nil)
end
local function icons() local t = {}; for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find("^[xy][a-z]%.png") and not w.p.src:find("^iy") then t[#t + 1] = w.p.src:sub(1, 2) end end; table.sort(t); return table.concat(t, " ") end
package.preload.forecast = function() error("no forecast") end
open(real); at(real, 1200); M.tap(480); M.tap(480); second(); shot("ahead_plain"); ok(icons() == "", "Ahead without a forecast")
M.tap(480); second(); shot("trip_plain"); ok(icons() == "" and not find_text("°"), "no weather without weather")
for _, c in ipairs {
  { 4, 7, "4°", "xr" }, { -12, 15, "-12°", "xs" }, { 0, 0, "0°", "xm" }, { 21, 77, "21°", "" }, { 200, 7, nil, "" }, { nil, 7, nil, "" },
} do
  band_weather(c[1], c[2]); second()
  local w = find_text("°")
  ok((w and w.p.text) == c[3] and icons() == c[4], "band weather " .. tostring(c[1]) .. ": " .. tostring(w and w.p.text) .. " " .. icons())
  if c[1] == 4 or c[1] == -12 then shot(c[1] == 4 and "trip_everything" or "trip_cold") end
end
-- All text of the block with the arrival has the colour of the temperature, also when GPS has no fresh position.
band_weather(4, 7); second()
for _, old in ipairs { false, true } do
  if old then M.now = M.now + 60; M.timer.cb(); ok(M.find("^iy%."), "the position is old") end
  local temp = find_text("°").p.text_color
  for _, p in ipairs { "^Arrive in", "^%d%d:%d%d$", "sunset$" } do
    for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and w.parent.p.h == 480 and w.p.y >= 44 and w.p.y < 228 and tostring(w.p.text):find(p) then ok(w.p.text_color == temp, p .. " as the temperature: " .. w.p.text .. " " .. w.p.text_color) end end
  end
end
shot("trip_old_position")
for sky = 0, 33 do band_weather(5, sky); second(); ok(#icons() == 2 and io.open("work/" .. look .. "/" .. icons() .. ".png"), "picture for sky code " .. sky) end
open(real); for _ = 1, 3 do M.tap(480) end; shot("trip_search")

-- The forecast in the watchface: Trip shows the hour of now, not what the band has; Ahead shows changes only.
local function forecast(hours)
  package.loaded.forecast = nil
  hours.from = M.now - M.now % 3600
  package.preload.forecast = function() return hours end
end
local weather = require("weather")
forecast { { 4, "r" }, { 4, "r" }, { 1, "o" }, { -1, "s" }, { -1, "s" } }
open(real); at(real, 1200); M.tap(480); M.tap(480); second(); shot("ahead_everything")
ok(icons():find("yr") and find_text("^4°$"), "Ahead: weather at the nearest point: " .. icons())
local rows_with = 0
for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and tostring(w.p.text):find("°") then rows_with = rows_with + 1 end end
ok(rows_with >= 1 and rows_with <= 3, "Ahead: only where it changes, " .. rows_with)
M.tap(480); band_weather(19, 0); second(); ok(find_text("^4°$") and icons() == "xr", "Trip: the stored hour comes first")
M.now = M.now + 9 * 3600; second(); ok(find_text("^19°$") and icons() == "xc", "Trip: the band helps when the forecast ends")
-- New weather from a phone during the hike is better than the forecast from home, for an hour.
M.now = M.now - 9 * 3600 + 60; second(); ok(find_text("^4°$"), "Trip: the forecast again")
band_weather(18, 0); second(); ok(find_text("^18°$") and icons() == "xm", "Trip: weather that just came")
M.now = M.now + 30 * 60; second(); ok(find_text("^18°$"), "Trip: still after half an hour")
M.now = M.now + 31 * 60; second(); ok(not find_text("^18°$"), "Trip: old after an hour")
local t0 = 1000 * 3600
local f = { from = t0, { 4, "r" }, { 5, "r" }, { 5, "o" }, false, { 9, "o" } }
local ch = weather.changes(f, { t0, t0 + 3600, t0 + 7200, t0 + 3 * 3600, t0 + 4 * 3600, t0 + 99 * 3600 })
ok(ch[1] and not ch[2] and ch[3].kind == "o" and not ch[4] and ch[5].temp == 9 and not ch[6], "changes: sky, or 2 degrees")
ok(weather.at(f, t0 - 1900) == nil and weather.at(f, t0 - 1700) == 4 and weather.at(nil, t0) == nil and weather.at("x", t0) == nil, "outside the forecast")
package.preload.forecast = function() error("no forecast") end; package.loaded.forecast = nil

-- Walking speed from the app.
local a, flat = require("ahead"), copy { heights = false }
ok(a.seconds(flat, 0, 4000) == 3600, "4 km/h when nothing is said"); flat.kmh = 5; ok(a.seconds(flat, 0, 4000) == 2880, "5 km/h")

-- A round route: opened beside the start, and again close to the finish.
local loop = copy { pts = { { 0, 0, 0 }, { 0, 800, 800 }, { 700, 800, 1500 }, { 700, 0, 2300 }, { 0, 0, 3000 } }, total = 3000, sections = { { colour = "red", from = 0, to = 3000 } }, turns = {}, heights = false, flat = 3 }
open(loop); M.place(loop, 25, 0, 270)
ok(second():find("3.0 km"), "beside the start, on the last part: " .. M.texts())
open(loop)
local s
for d = 2970, 3000 do s = at(loop, d) end
ok(s:find("%f[%d]0 m"), "opened again before the finish, then reached: " .. s)
for _ = 1, 3 do M.tap(480) end
s = second(); ok(tonumber(s:match("| (%d+) | m | walked") or 999) < 60, "the mix-up adds nothing to the distance walked: " .. s)
-- Rain, night and daylight on Trip, at every hour of a day; the map corner and the top line keep their edges.
do
  local start = M.now
  local noon = start - start % 86400 + 8 * 3600
  local function trip_at(t, kinds, from)
    M.now = t; local f = { from = from or t - t % 3600 }; for i = 1, #kinds do f[i] = { 4, kinds:sub(i, i) } end
    package.loaded.forecast = nil; package.preload.forecast = function() return f end
    open(real); at(real, 3000); second(); for _ = 1, 3 do M.tap(480) end; second(); return M.texts()
  end
  ok(trip_at(noon, "crrccccc"):find("Rain %d%d:00 %- %d%d:00"), "rain on the way: " .. M.texts()); shot("trip_rain")
  ok(trip_at(noon, "sscccccc"):find("Snow until"), "snow now: " .. M.texts())
  ok(trip_at(noon, ("r"):rep(72), noon - 50 * 3600):find("Old forecast: 2 days"), "old: " .. M.texts())
  for hour = 0, 23 do
    local s = trip_at(noon + hour * 3600, "crcccrrccc"); ok(not s:find("Error") and (s:find("sun") or s:find("Rain")), "words at " .. hour .. ": " .. s)
    for _, w in ipairs(M.widgets) do if w.kind == "object" and M.visible(w) and w.parent and w.parent.p.h == 480 and w.p.y >= 170 and w.p.y <= 180 and w.p.h <= 20 then ok(w.p.x >= 40 and w.p.x + w.p.w <= 296, "inside the line at " .. hour .. ": " .. w.p.x .. " " .. w.p.w) end end
    if hour == 7 or hour == 14 then shot("trip_h" .. hour) end
  end
  M.now = noon; package.preload.forecast = function() error("no forecast") end; package.loaded.forecast = nil; open(real)
  local on, off = 0, 0
  for s = 0, real.total, 40 do
    at(real, s); second()
    local compass = M.find("^z%d"); local sign
    for _, w in ipairs(M.widgets) do if w.kind == "object" and M.visible(w) and w.p.w == 58 and w.p.h == 43 then sign = w end end
    ok(compass and compass.p.x + 20 == 279, "the compass is over the middle of the sign")
    if sign then on = on + 1; ok(sign.p.x + 58 == 308 and math.abs(sign.p.y + 21 - 70) <= 1 and compass.p.y == sign.p.y + 43 + 8, "the sign and the compass under it") else off = off + 1; ok(compass.p.y == 50, "the compass in the row") end
  end
  ok(on > 20, "signs: " .. on .. ", none: " .. off); M.now = start
end
print(string.format("%s: %d checks, %d failed", look, n, bad)); os.exit(bad == 0 and 0 or 1)