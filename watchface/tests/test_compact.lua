-- Run from watchface/: lua tests/test_compact.lua [folder with a built watchface: screen.lua, trailmap.lua, pictures] [name for the dumps]
-- compact.lua on one screen: every page along the whole route, texts inside their screen, the place of the phone, tests of the start.
local face, name = arg[1], arg[2]
package.path = face .. "/?.lua;src/compact/?.lua;src/?.lua;tests/?.lua;" .. package.path
local M = require("mock")
M.turns = true
local screen, real = require("screen"), require("trailmap")
package.preload.screen = function() return screen end -- main.lua loads it again; the tests change it
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if bad < 30 then print("FAIL " .. name .. ": " .. what) end end end
local exists; exists = function(p) local f = io.open(p, "rb"); if f then f:close() end; return f ~= nil end
local lvgl = require("lvgl")
local trip = require("trip")
local W, H, R = screen.w, screen.h, screen.narrow and screen.w / 2 or screen.w > 400 and 103 or 90
local LEFT, RIGHT, ROW, BAR = W > 400 and 48 or 40, W > 400 and 382 or 350, W > 400 and 92 or 88, W > 400 and 64 or 58
-- Text made of pictures is also kept as a label, so that the checks can read it.
if exists(face .. "/letters.lua") then
  M.sheets = require("sheets")
  local plain = exists
  exists = function(p) return M.sheets[p:sub(#face + 2, -5)] ~= nil and plain(face .. "/s" .. M.sheets[p:sub(#face + 2, -5)][1] .. ".rle") or plain(p) end
  package.preload.letters = function()
    local L = assert(loadfile(face .. "/letters.lua"))()
    local make = L.text
    L.text = function(parent, x, y, w, size, ...)
      local o = make(parent, x, y, w, size, ...)
      o.kind, o.p.text_font = "label", size
      M.widgets[#M.widgets + 1] = o
      return o
    end
    return L
  end
end

local function open()
  M.held = 0
  for _, k in ipairs { "letters", "compact", "settings", "ahead", "trail", "trip", "walk", "weather", "forecast", "theme", "buzz", "phone", "gps", "dark", "setup", "marks", "streets" } do package.loaded[k] = nil end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs, M.timer, M.topics, M.mag = {}, {}, nil, 0, nil
  dofile("src/main.lua")
end
local function button() for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == 84 then return w end end end
local function second() M.now = M.now + 1; if not M.timer.paused then M.timer.cb() end end

-- The first opening waits for a tap, and so does the one after a stop.
open()
ok(button() and M.texts():find("Test version"), "the first opening waits: " .. M.texts())
ok(not M.files["/data/bandnav_start.txt"], "nothing is tried before the tap")
button().tap()
ok(M.files["/data/bandnav_start.txt"] == "opening", "marked")
ok(not M.texts():find("Error"), "opens: " .. M.texts())
open(); ok(button() and M.texts():find("Stopped last time"), "a stop is told: " .. M.texts()); button().tap()
for _ = 1, 4 do second() end
ok(M.files["/data/bandnav_start.txt"] == "fine", "settled")
open(); ok(not button(), "opens at once when it went well"); ok(M.texts():find("Waiting for phone"), "waits for the phone: " .. M.texts())

-- The phone sends its place, by the rules of phone.lua.
local P = require("phone")
local grid = P.grid(real.pts)
local function send(x, y)
  local a, b = math.floor((x - grid.left) / grid.unit + 0.5), math.floor((y - grid.bottom) / grid.unit + 0.5)
  local rest = b + 10000 * (M.now // 10 % 187)
  local uv = 40 + rest % 960; rest = rest // 960
  local temp = rest % 200
  local high = rest // 200
  local h = 100 * high + (3 * a + 7 * uv + 11 * temp + 13 * high + 41) % 97
  M.subs.weatherCurrentAirQualityIndex(nil, a * 256); M.subs.weatherCurrentUVIndex(nil, uv * 256)
  M.subs.weatherCurrentTemperature(nil, temp * 256); M.subs.weatherCurrentHumidity(nil, h * 256)
end
local function ended()
  M.subs.weatherCurrentAirQualityIndex(nil, 0); local rest = 1870000
  local uv = 40 + rest % 960; rest = rest // 960; local temp, high = rest % 200, rest // 200
  M.subs.weatherCurrentUVIndex(nil, uv * 256); M.subs.weatherCurrentTemperature(nil, temp * 256)
  M.subs.weatherCurrentHumidity(nil, (100 * high + (7 * uv + 11 * temp + 13 * high + 41) % 97) * 256)
end
local function at(s)
  for i = 2, #real.pts do
    local a, b = real.pts[i - 1], real.pts[i]
    if b[3] >= s then local k = (s - a[3]) / math.max(1, b[3] - a[3]); return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k end
  end
  return real.pts[#real.pts][1], real.pts[#real.pts][2]
end

-- What a rounded screen cuts off at this height.
local function inset(y) local d = y < R and R - y or y > H - R and y - (H - R) or 0; return d >= R and R or R - math.sqrt(R * R - d * d) end
local function place(w) local x, y, q = 0, 0, w; while q do x, y = x + (q.p.x or 0), y + (q.p.y or 0); q = q.parent end; return x, y end
local letters = package.preload.letters and package.preload.letters()
local most = 0 -- pictures of letters at once
local function check(what)
  local count = 0
  for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and (w.p.src:find("^%d+_") or w.p.src:find("^word")) then count = count + 1 end end
  if count > most then most = count end
  ok(not M.texts():find("Error"), what .. ": " .. M.texts())
  for _, w in ipairs(M.widgets) do if M.visible(w) then
    if w.kind == "image" then ok(exists(face .. "/" .. w.p.src), what .. ": picture " .. w.p.src) end
    if w.kind == "label" and w.p.text ~= "" then
      local size, x, y = w.p.text_font, place(w)
      local tw = letters and letters.width(w.p.text, size) or trip.width(w.p.text, size) * 0.96
      local left = w.p.text_align == 2 and x + (w.p.w - tw) / 2 or w.p.text_align == 3 and x + w.p.w - tw or x
      ok(tw <= w.p.w + 1, what .. ": wider than its place: " .. w.p.text .. " " .. math.floor(tw) .. " > " .. w.p.w)
      local cut = math.max(inset(y + size * 0.25), inset(y + size))
      ok(left >= cut - 2 and left + tw <= W - cut + 2, what .. ": cut by the edge: " .. w.p.text .. " " .. math.floor(left) .. ".." .. math.floor(left + tw) .. " cut " .. math.floor(cut))
    end
  end end
end
local function tap()
  for i = #M.widgets, 1, -1 do local w = M.widgets[i]; if w.tap and M.visible(w) and w.p.w == W and w.p.h == H then w.tap(); return end end
end
local function page()
  local t = M.texts()
  if t:find("Vibration") then return "settings" elseif M.find("^over") then return "overview" elseif M.find("^h%d") then return "turn" elseif t:find("to climb") or t:find("to descend") then return "climb"
  elseif M.find("^iw") then return "trip" elseif M.find("^[tuvw]%d") then return "map" else return "ahead" end
end
local real_dump = M.dump
local function dump(what) real_dump(name .. "_" .. what) end

-- The weather that the app stored: some rain about two hours from now.
local function weather(from, kinds)
  package.preload.forecast = function() local f = { from = from }; for i = 1, #kinds do f[i] = { 5 - i, kinds:sub(i, i) } end; return f end
end
weather(M.now - M.now % 3600, "ccrrposstfwlcccc")
M.files["/data/bandnav_start.txt"] = "fine"; open()

local seen, pages = {}, 0
local total = real.total
local step = math.max(20, total // 90)
for s = 0, total, step do
  local x, y = at(s)
  send(x, y); second(); second()
  for _ = 1, 7 do
    local p = page()
    if not seen[p] then seen[p] = true; pages = pages + 1 end
    check(p .. " at " .. s)
    if s >= total * 0.3 and s < total * 0.3 + step then dump(p) end
    tap()
    if page() == "map" then break end
  end
  M.now = M.now + 8
end
ok(seen.map and seen.turn and seen.ahead and seen.trip, "all pages")
ok((seen.climb or not real.heights) or not screen.narrow, "climb")
ok(screen.narrow or seen.overview and seen.settings, "overview and settings")

-- One edge at the left and one at the right; the arrow, its distance and the sign of the trail, or the compass without one, on one line.
local function parts()
  local sign, compass, bar
  for _, w in ipairs(M.widgets) do if M.visible(w) then
    if w.kind == "object" and w.p.bg_color == "#000000" and w.p.radius == 4 and w.parent.p.w == W then sign = w end
    if w.kind == "image" and w.p.src:find("^z") then compass = w end
  end end
  return sign, compass
end
if not screen.narrow then
  local big = W > 400
  local size, on, off = big and 46 or 40, 0, 0
  for s = 0, total, step do
    send(at(s)); second(); second()
    local sign, compass = parts()
    ok(compass, "a compass at " .. s)
    local cx, cy = place(compass)
    ok(math.abs(cx + size / 2 - (RIGHT - (big and 67 or 58) / 2)) <= 1, "the compass is over the middle of the sign: " .. cx)
    if sign then
      on = on + 1
      local x, y = place(sign)
      ok(x + sign.p.w == RIGHT and math.abs(y + sign.p.h / 2 - ROW) <= 1, "the sign: " .. x .. " " .. y)
      ok(cy >= y + sign.p.h + 6 and cy <= y + sign.p.h + 10, "the compass is under it: " .. cy)
    else off = off + 1; ok(math.abs(cy + size / 2 - ROW) <= 1, "no sign, the compass is in the row: " .. cy) end
    M.now = M.now + 8
  end
  print(name .. ": sign " .. on .. " times, none " .. off)
  if #real.turns > 0 then
    -- The trail changes: both signs in one row, and they do not touch.
    for s = 0, total, math.max(10, step // 4) do
      send(at(s)); second(); second()
      local next_sign
      for _, w in ipairs(M.widgets) do if M.visible(w) and w.kind == "object" and w.p.bg_color == "#000000" and w.p.radius == 4 and w.parent.p.w ~= W then next_sign = w end end
      local sign = parts()
      if next_sign and sign then
        local x, y = place(next_sign); local a, b = place(sign)
        ok(x + next_sign.p.w + 10 <= a and math.abs(y + next_sign.p.h / 2 - ROW) <= 1, "two signs at " .. s .. ": " .. x .. " " .. a)
        if not seen.change then seen.change = true; dump("change") end
      end
      M.now = M.now + 8
    end
    ok(seen.change, "the trail changes somewhere")
  end
end

-- The climb over the map.
local function mid_way() local x, y = at(total * 0.3); send(x, y); second(); second() end
if not screen.narrow then
  mid_way()
  for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == BAR then w.tap(); break end end
  check("climb on the map"); dump("panel"); ok(M.find("^e[ud]") or not real.heights, "the climb is there")
  for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == BAR then w.tap(); break end end
end
-- Beside the route.
mid_way()
local x, y = at(total * 0.3)
local ax, ay = at(total * 0.3 - 40); local bx, by = at(total * 0.3 + 40)
local long = math.sqrt((bx - ax) ^ 2 + (by - ay) ^ 2)
send(x + 130 * (by - ay) / long, y - 130 * (bx - ax) / long); second(); second(); check("off the route on the map")
tap(); while page() ~= "map" and not M.find("^k") do tap() end
ok(M.find("^k") and M.texts():find("Off route"), "the way back: " .. M.texts()); check("off the route"); dump("off")
while page() ~= "map" or M.find("^k") do tap() end
-- Lost, ended and back again.
mid_way(); local heard = M.now
for _ = 1, 95 do second() end
ok(M.texts():find("Phone lost, 2 min"), "lost: " .. M.texts()); check("lost"); dump("lost"); ok(M.find("^g%d") and M.find("^cy"), "grey when lost")
mid_way(); ok(not M.texts():find("lost") and M.find("^m%d") and M.find("^cg"), "back again: " .. M.texts())
ended(); second(); second(); ok(M.texts():find("Phone GPS is off"), "ended: " .. M.texts()); check("ended")
mid_way(); ok(not M.texts():find("GPS is off"), "on again")
send(at(0)); second(); second()
M.subs.weatherCurrentTemperature(nil, 8 * 256); second(); second(); ok(not M.texts():find("Error"), "real weather is no place")
-- Far away.
send(real.pts[1][1] + 4500, real.pts[1][2]); second(); second(); ok(M.texts():find("Route is .+ away") or M.texts():find("to route"), "far: " .. M.texts()); check("far")
-- The screen goes off and on.
mid_way(); pageOnPause(); ok(M.held == 0, "nothing stays open"); M.now = M.now + 400; pageOnResume(); second(); second(); second(); second()
ok(M.texts():find("Phone lost"), "an old place is not shown as new: " .. M.texts())
mid_way(); ok(M.find("^cg"), "a new one is")
-- A second without news changes nothing on the screen.
M.now = M.now - M.now % 60 + 5; mid_way()
for _ = 1, 6 do
  second()
  local calls = 0
  for _, w in ipairs(M.widgets) do for _, f in ipairs { "set", "add_flag", "clear_flag" } do local old = w[f]; w[f] = function(...) calls = calls + 1; return old(...) end end end
  second(); ok(calls <= 2, page() .. " draws " .. calls .. " times"); tap()
end
-- A device that does not let the watchface read its compass.
local function deny(p) return p:find("^/dev") end
local real_io = io.open; io.open = function(p, m) if deny(p) then return nil, "Unknown error" end; return real_io(p, m) end
open(); mid_way(); ok(M.find("^m%d"), "no compass"); check("no compass"); io.open = real_io

-- The GPS of the watch itself. Its file is not there until the watch was asked for it.
local GPS, COMPASS = "/dev/uorb/sensor_gps0", "/dev/uorb/sensor_compass0"
local asked = {}
os.execute = function(c) asked[#asked + 1] = c end
local function own(mode) package.preload.setup = function() return { gps = mode, map = "route" } end; M.missing = { [GPS] = true, [COMPASS] = true }; asked = {}; M.files["/data/bandnav_start.txt"], M.files["/data/bandnav.txt"] = "fine", nil; screen.gps = true; open() end
local function turn_to(what) for _ = 1, 9 do if page() == what then return end; tap() end; error("no page " .. what) end
local function fix(x, y, n)
  local one = string.pack("<I8I8ff", M.now, 0, real.lat0 + y / real.ky, real.lon0 + x / real.kx) .. string.rep("\0", 112)
  M.dev[GPS] = (n and string.rep(string.pack("<I8I8ff", 1, 0, 10, 10) .. string.rep("\0", 112), n) or "") .. one
end
local function searching() M.dev[GPS] = string.pack("<I8I8ff", M.now, 0, -1000, -1000) .. string.rep("\0", 112) end
own("always")
ok(#asked == 1 and asked[1]:find("^uorb_listener sensor_gps %-n 15 %-t 60 > /data/bandnav_gps.txt &$"), "asks once: " .. tostring(asked[1])); ok(M.held == 0, "nothing open yet")
ok(M.texts():find("GPS search 0 s") and M.find("^is"), "searches: " .. M.texts()); check("own GPS starts")
for _ = 1, 5 do second() end
ok(#asked == 1, "does not ask every second"); for _ = 1, 26 do second() end; ok(#asked == 2, "asks again after a while")
M.missing[GPS] = nil
for _ = 1, 20 do searching(); second() end
ok(#asked == 2 and M.held == 1, "open while it searches"); ok(M.texts():find("GPS search 51 s"), "still searching: " .. M.texts()); ok(not M.find("^m%d"), "no arrow"); check("own GPS searches"); dump("gps")
for i = 1, 12 do fix(at(total * 0.3 + i)); second() end
ok(M.find("^m%d") and M.find("^ig") and not M.texts():find("GPS"), "found: " .. M.texts()); check("own GPS")
fix(select(1, at(total * 0.3 + 14)), select(2, at(total * 0.3 + 14)), 2); second(); ok(M.find("^m%d") and not M.texts():find("away") and not M.texts():find("to route"), "of several records the last: " .. M.texts())
-- A phone that also sends does not move the place while the own GPS works.
send(real.pts[1][1] + 4500, real.pts[1][2]); for i = 15, 18 do fix(at(total * 0.3 + i)); second() end
ok(M.find("^ig") and not M.texts():find("away") and not M.texts():find("to route"), "the own GPS comes first: " .. M.texts())
-- Every second one: the file is silent, so it is closed and the watch is asked again.
local before = #asked
for _ = 1, 9 do second() end
ok(M.texts():find("GPS search %d s") and M.find("^iy"), "lost: " .. M.texts()); ok(M.find("^g%d"), "grey arrow")
for _ = 1, 6 do second() end; ok(#asked == before + 1 and asked[#asked]:find("%-n 600 "), "asked again when silent, for longer: " .. tostring(asked[#asked]))
for _, c in ipairs(asked) do ok(c:find(" %-n %d+ "), "the command ends by itself: " .. c) end
send(at(total * 0.4)); second(); second(); ok(M.find("^cg") and M.find("^m%d") and not M.texts():find("GPS search"), "the phone helps out: " .. M.texts())
for i = 1, 3 do fix(at(total * 0.4 + i)); second() end; ok(M.find("^ig"), "the own one is back")
-- The compass appears later; the newest of three records counts.
ok(not M.find("^m%d+") or M.held == 1, "no compass yet")
M.missing[COMPASS] = nil
local function turn(...) local s = ""; for _, a in ipairs { ... } do s = s .. string.pack("<I8ffff", M.now, 0, a, 0, 0) end; M.dev[COMPASS] = s end
for i = 1, 12 do turn(10, 20, 90); fix(at(total * 0.4 + 3 + i)); second() end
local east = M.find("^m%d").p.src
for i = 1, 2 do turn(10, 20, 270); fix(at(total * 0.4 + 16 + i)); second() end
local west = M.find("^m%d").p.src
ok((tonumber(east:match("%d+")) - tonumber(west:match("%d+"))) % 16 == 8, "half a turn: " .. east .. " " .. west); ok(M.held == 2, "GPS and compass open")
pageOnPause(); ok(M.held == 1, "the GPS goes on in the dark: " .. M.held); ok(M.topics == 1, "and the route is followed"); M.now = M.now + 600; fix(at(total * 0.5)); pageOnResume(); second(); ok(M.find("^m%d") and M.find("^ig"), "at once after the dark")
-- Only with the screen.
own("screen"); M.missing = {}; for i = 1, 12 do fix(at(total * 0.3 + i)); second() end; ok(M.find("^m%d"), "found with the screen")
pageOnPause(); ok(M.held == 0, "all closed in the dark: " .. M.held); pageOnResume(); second(); ok(M.held >= 1, "open again")
-- In the dark the timer sleeps and nobody tells it. Only the sensor still sends, once a second.
local function dark(seconds, where) for i = 1, seconds do M.now = M.now + 1; if where then local x, y = where(i); if x then fix(x, y) end end; if M.mag then M.mag() end end end
local function drawing(what)
  local calls = 0
  local olds = {}
  for _, w in ipairs(M.widgets) do for _, f in ipairs { "set", "add_flag", "clear_flag" } do local old = w[f]; olds[#olds + 1] = { w, f, old }; w[f] = function(...) calls = calls + 1; return old(...) end end end
  what()
  for _, o in ipairs(olds) do o[1][o[2]] = o[3] end
  return calls
end
local function lit(mode, s) own(mode); M.missing = {}; turn(90); for i = 1, 12 do fix(at(s + i)); turn(90); second() end; M.buzzes = {} end
local short = { NOTIFICATION = true, SUCCESS = true, FAILED = true, TARGET_DONE = true }
lit("always", 60)
ok(M.held == 2 and M.topics == 1, "GPS, compass and the sensor: " .. M.held)
ok(drawing(function() dark(4, function(i) return at(72 + i) end) end) == 0 and M.held == 1, "the compass is closed in the dark: " .. M.held)
local drawn = drawing(function() dark(math.floor((total - 80) / 3), function(i) return at(76 + 3 * i) end) end)
ok(drawn == 0, "nothing is drawn in the dark: " .. drawn)
ok(#M.buzzes >= 2, "vibrates before turns in the dark: " .. #M.buzzes)
for _, b in ipairs(M.buzzes) do ok(letters and b == "NOTIFICATION" or not letters and short[b], "only short kinds: " .. b) end
dark(60, function() return at(total) end); ok(M.buzzes[#M.buzzes] == (letters and "NOTIFICATION" or "TARGET_DONE"), "the finish: " .. tostring(M.buzzes[#M.buzzes]))
ok(M.held == 1, "not yet"); dark(130, function() return at(total) end); ok(M.held == 0 and M.topics == 0, "after the finish all is off: " .. M.held)
second(); ok(M.held >= 1 and M.topics == 1, "the screen starts it again"); check("after the dark")
-- Off the route.
lit("always", total * 0.3)
dark(40, function(i) local x, y = at(total * 0.3 + 12); return x + 4 * i, y + 4 * i end)
local off = false; for _, b in ipairs(M.buzzes) do off = off or b == (letters and "NOTIFICATION" or "FAILED") end; ok(off, "leaving the route: " .. table.concat(M.buzzes, " "))
-- When the GPS is not needed any more.
local function rests(what, mode, longest, least, where, first)
  lit(mode, total * 0.3); if first then first() end
  local n = 0; while M.topics > 0 and n < longest do n = n + 1; dark(1, where and function() return where(n) end) end
  ok(M.held == 0 and M.topics == 0 and n >= least and n < longest, what .. ": " .. n .. " s, " .. M.held .. " open")
end
rests("a rest", "always", 930, 880, function(n) local x, y = at(total * 0.3 + 12); return x + n % 7, y end)
rests("no signal", "always", 630, 580)
rests("far away", "always", 150, 110, function(n) return real.pts[1][1] + 4500 + n, real.pts[1][2] end)
rests("only with the screen", "screen", 10, 3, function(n) return at(total * 0.3 + 12 + n) end)
rests("a face that was left", "always", 10900, 10700, function(n) return at(n % math.floor(total)) end)
if not screen.narrow then
  rests("no vibration", "always", 630, 580, function(n) return at(total * 0.3 + 12 + n % 1500) end, function()
    turn_to("settings"); for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and w.p.text == "Vibration" then w.parent.tap(); break end end; ok(M.texts():find("Vibration .-Off"), "off")
  end)
  M.files["/data/bandnav.txt"] = nil
end
-- Without the sensor the watchface works as before.
local topic = package.preload.topic; package.loaded.topic, package.preload.topic = nil, function() error("no topic") end
lit("always", total * 0.3); ok(M.find("^m%d") and not M.texts():find("Error"), "no sensor messages"); package.loaded.topic, package.preload.topic = nil, topic
-- Between two seconds only the arrow turns, and only when its picture changes.
lit("always", total * 0.3); turn_to("map"); second()
local before_turn = M.find("^m%d").p.src
turn(92); ok(drawing(M.timer.cb) == 0, "a small move draws nothing")
turn(180); ok(drawing(M.timer.cb) == 1 and M.find("^m%d").p.src ~= before_turn, "the arrow turns at once")
turn_to("trip"); turn(270); ok(drawing(M.timer.cb) == 0, "no arrow, no drawing")
-- The notes of the command are not deleted while it may write them.
local real_remove = os.remove; os.remove = function(p) ok(false, "deletes " .. p) end
own("always"); M.missing = {}; for _ = 1, 40 do second() end; pageOnPause(); pageOnResume(); os.remove = real_remove
-- From the phone: the own one stays off.
own("phone"); ok(#asked == 0 and M.texts():find("Waiting for phone"), "phone only: " .. M.texts())
-- What is chosen on the watch acts at once and is remembered.
if not screen.narrow then
  local function press(what)
    for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and w.p.text == what then w.parent.tap(); return end end
    ok(false, "no button " .. what)
  end
  own("always"); M.missing = {}
  for i = 1, 12 do fix(at(total * 0.3 + i)); second() end
  turn_to("settings")
  ok(M.texts():find("Always on") and M.texts():find("Vibration .-On") and M.texts():find("Map"), "settings: " .. M.texts()); check("settings with GPS"); dump("settings")
  local held = M.held
  press("GPS"); ok(M.texts():find("Screen on") and M.held == held and page() == "settings", "only with the screen: " .. M.texts())
  press("GPS"); ok(M.texts():find("From phone") and M.held < held, "from the phone the own one is closed: " .. M.texts()); check("settings while it waits")
  for _ = 1, 5 do second() end; ok(M.texts():find("Waiting for phone") and not M.texts():find("Tap here"), "waits for the phone: " .. M.texts())
  press("Vibration"); ok(M.texts():find("Vibration .-Off"), "still: " .. M.texts())
  local function again() M.files["/data/bandnav_start.txt"] = "fine"; open(); turn_to("settings") end
  again()
  ok(M.texts():find("From phone") and M.texts():find("Vibration .-Off"), "remembered: " .. M.texts())
  press("GPS"); for i = 1, 12 do fix(at(total * 0.3 + i)); second() end
  ok(M.texts():find("Always on") and M.find("^ig") and M.held >= 1, "the own GPS again: " .. M.texts())
  package.preload.setup = function() return { stamp = "7", gps = "always", map = "route" } end
  again(); ok(M.texts():find("Vibration .-On"), "a new watchface has the choices of the app")
  -- Both maps: a button turns the map.
  if real.north ~= false and real.turned and #real.plan > 0 then
    own("always"); M.missing = {}; for i = 1, 12 do fix(at(total * 0.3 + i)); second() end
    turn_to("settings"); ok(M.texts():find("Follows route"), "three buttons: " .. M.texts()); check("settings with both maps"); dump("settings3")
    press("Map"); ok(M.texts():find("North up") and page() == "settings", "north: " .. M.texts()); check("settings, north up")
    turn_to("map"); check("north up"); dump("north")
    for s = 0, total, step do fix(at(s)); second(); check("north up at " .. s) end
    again(); ok(M.texts():find("North up"), "remembered: " .. M.texts()); press("Map"); ok(M.texts():find("Follows route"), "and back"); turn_to("map"); check("follows again")
    -- The compass is a button too, and no other place on the map is.
    local corner; for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.w < 130 and w.p.x and w.p.x > W / 2 then corner = w end end
    ok(corner and M.find("^z%d") and page() == "map", "a button at the compass")
    if corner then
      corner.tap(); ok(M.find("^zn") and page() == "map" and M.find("^t%d"), "a tap on the compass: north up"); check("north by the compass"); dump("compass_north")
      again(); ok(M.texts():find("North up"), "also remembered"); turn_to("map")
      for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.w < 130 and w.p.x and w.p.x > W / 2 then w.tap() end end
      ok(M.find("^z%d"), "and back again"); tap(); ok(page() ~= "map", "beside it the next screen")
      for _, w in ipairs(M.widgets) do ok(not (w.tap and M.visible(w) and w.p.w < 130), "only on the map") end
    end
    M.files["/data/bandnav.txt"] = nil
  else
    local was = M.texts():match("Map | ([^|]+)"); ok(was == "Follows route " or was == "North up ", "one map: " .. M.texts())
    press("Map"); ok(M.texts():match("Map | ([^|]+)") == was and page() == "settings", "nothing to choose"); ok(M.find("^d[an]"), "pale")
  end
  package.preload.setup = function() return { stamp = "7", gps = "always", map = "route" } end
  screen.gps = false; again(); ok(M.texts():find("GPS | From phone") and M.texts():find("Vibration .-On") and M.find("^dp"), "no GPS of its own: " .. M.texts()); press("GPS"); ok(M.texts():find("GPS | From phone"), "stays"); check("settings without GPS"); dump("settings_pale")
end
-- Weather and daylight on Trip and Ahead, at every hour of a day, with rain at different times.
screen.gps = false; package.preload.setup = nil
local function trip_at(when, kinds, from, s)
  M.now = when; weather(from or when - when % 3600, kinds); M.files["/data/bandnav_start.txt"] = "fine"; open()
  send(at(s or total * 0.3)); second(); second(); turn_to("trip"); return M.texts()
end
local noon = M.now - M.now % 86400 + 8 * 3600
ok(trip_at(noon, "crrccccccc"):find("Rain %d%d:00 %- %d%d:00"), "rain on the way: " .. M.texts()); check("rain"); dump("trip_rain")
ok(trip_at(noon, "sscccccccc"):find("Snow until %d%d:00"), "snow now: " .. M.texts()); check("snow")
ok(trip_at(noon, ("r"):rep(30), nil, total * 0.6):find("Rain all the way"), "all day: " .. M.texts()); check("all day"); dump("trip_allday")
ok(not trip_at(noon, ("p"):rep(30), nil, total * 0.6):find("Rain"), "dry: " .. M.texts()); ok(M.texts():find("before sunset") or M.texts():find("Sunset %d%d:%d%d"), "the light: " .. M.texts()); check("dry"); dump("trip_dry")
ok(trip_at(noon, ("r"):rep(72), noon - 40 * 3600, total * 0.6):find("Old forecast: 1 day"), "old: " .. M.texts()); check("old forecast")
ok(not trip_at(noon, "rrr", noon - 90 * 3600):find("°"), "nothing left: " .. M.texts()); check("no forecast left")
for hour = 0, 23 do
  local t = trip_at(noon + hour * 3600, "crcccrrccc"); check("trip at " .. os.date("%H", M.now)); ok(t:find("un[sr][ei][ts]") or t:find("Rain"), "words: " .. t)
  if hour == 7 or hour == 13 or hour == 15 then dump("trip_h" .. hour) end
end
turn_to("ahead"); check("ahead at night"); dump("ahead_night"); ok(M.texts():find("°"), "weather on Ahead: " .. M.texts())
print(name .. ": " .. n .. " checks, " .. bad .. " failed, " .. pages .. " pages" .. (letters and ", at most " .. most .. " letters at once" or "")); os.exit(bad == 0)
