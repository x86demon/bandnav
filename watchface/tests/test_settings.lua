-- Run from watchface/: lua tests/test_settings.lua [dark|light]. The settings on the band, the map that follows the route, vibration, turns, and an opening that did not finish.
local look = arg[1] or "dark"
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
for _, name in ipairs { "demo", "forecast" } do package.preload[name] = function() error("no " .. name) end end
local M, real = require("mock"), require("trailmap")
local n, bad, told = 0, 0, {}
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if not told[what] then told[what] = true; print("FAIL " .. what) end end end
local function copy(changes) local c = {}; for k, v in pairs(real) do c[k] = v end; for k, v in pairs(changes) do c[k] = v end; return c end
local function open(map, setup, files)
  M.files, M.buzzes, M.held = files or {}, {}, 0
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz", "setup" } do package.loaded[k] = nil end
  package.preload.trailmap = function() return map end
  package.preload.setup = function() return setup or { stamp = "1" } end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs = {}, {}
  dofile("src/main.lua")
end
local function second() M.now = M.now + 1; M.timer.cb(); local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); return s end
local function xy(map, s)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = math.max(0, math.min(1, (s - a[3]) / math.max(1, b[3] - a[3])))
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360
end
local function at(map, s) local x, y, a = xy(map, s); M.place(map, x, y, a); return second() end
local function button(title) -- the button with this title or value
  for _, w in ipairs(M.widgets) do if w.kind == "label" and w.p.text == title and M.visible(w) and w.parent.tap then return w.parent end end
end
local function press(title) local b = button(title); ok(b, "button " .. title .. ": " .. M.texts()); if b then b.tap() end end
local function screens(k) for _ = 1, k do M.tap(480) end end
local FILE = "/data/bandnav.txt"

-- The buttons, and what stays after opening again.
open(real, { stamp = "77" }); at(real, 1500); screens(4)
ok(M.texts():find("Follows route") and M.texts():find("Always on") and M.texts():find("| On"), "first start: " .. M.texts()); M.dump("settings_first_" .. look)
press("Map"); ok(M.texts():find("North up"), "north up"); press("GPS"); ok(M.texts():find("Screen on only"), "GPS sleeps with the screen")
press("Vibration"); ok(M.texts():find("| Off"), "vibration off"); ok(#M.buzzes == 0, "no vibration when switched off")
press("Off"); ok(#M.buzzes == 1, "a short vibration when switched on"); press("On"); M.dump("settings_changed_" .. look)
ok(M.files[FILE] == "77 north screen off", "file: " .. tostring(M.files[FILE]))
ok(M.texts():find("Tap here for the map"), "still on the settings"); M.tap(480); ok(M.find("^m%d+") and M.find("^t%d"), "back to the map, north up")
local kept = { [FILE] = M.files[FILE] }
open(real, { stamp = "77" }, { [FILE] = kept[FILE] }); screens(4); ok(M.texts():find("North up") and M.texts():find("Screen on only") and M.texts():find("| Off"), "kept after opening again")
open(real, { stamp = "78" }, { [FILE] = kept[FILE] }); screens(4); ok(M.texts():find("Follows route") and M.texts():find("| On"), "another watchface starts with its own choices")
open(real, { stamp = "79", map = "north", gps = "screen", vibration = false }); screens(4); ok(M.texts():find("North up") and M.texts():find("Screen on only") and M.texts():find("| Off"), "choices of the app")
for _, junk in ipairs { "", "77", "77 up down left", "\0\0\0", ("9"):rep(4000) } do open(real, { stamp = "77" }, { [FILE] = junk }); screens(4); ok(M.texts():find("Follows route"), "damaged file") end
package.preload.setup = nil

-- The compass is a button too: it turns the map, and no other place on the map does.
open(real, { stamp = "77" }); at(real, 1500)
do
  local function corner() for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.w == 102 then return w end end end
  ok(corner() and M.find("^z%d"), "a button at the compass"); corner().tap()
  ok(M.find("^zn") and M.find("^t%d") and M.files[FILE]:find(" north "), "north up, and kept"); M.dump("compass_north_" .. look)
  corner().tap(); ok(M.find("^z%d") and M.files[FILE]:find(" route "), "back again"); screens(1); ok(not corner(), "only on the map")
end
-- One map only: the Map button is pale and does nothing, and the compass is no button.
for _, c in ipairs { { "route", copy { north = false } }, { "north", copy { plan = {}, turned = {} } } } do
  open(c[2], { stamp = "1", map = c[1] == "route" and "north" or "route" }); at(c[2], 6800); ok(M.find(c[1] == "route" and "^[uvw]%d" or "^t%d"), "only " .. c[1]); screens(4)
  ok(M.texts():find("Map") and not button("Map") and M.find(c[1] == "route" and "^da" or "^dn") and button("GPS") and button("GPS").p.h == 115, "only " .. c[1] .. ": the first one is pale");
  for _, w in ipairs(M.widgets) do ok(not (w.tap and w.p.w == 102), "no button at the compass") end M.dump("settings_" .. c[1] .. "_" .. look)
end
-- Screens left out in the app.
open(real, { stamp = "1", screens = { overview = false, ahead = false, trip = true, settings = false } }); at(real, 1500)
M.tap(480); ok(M.texts():find("Arrive"), "Trip comes after the map"); M.tap(480); ok(M.find("^m%d+") and not M.texts():find("Arrive"), "then the map")
open(real, { stamp = "1", screens = { overview = false, ahead = false, trip = false, settings = false } }); M.tap(480); ok(M.texts():find("GPS search"), "only the map")

-- GPS that sleeps with the screen.
open(real, { stamp = "1", gps = "screen" }); at(real, 1000); ok(M.held == 2, "GPS and compass are open")
pageOnPause(); ok(M.held == 0, "closed with the screen: " .. M.held); pageOnPause()
M.now = M.now + 300; pageOnResume(); ok(M.held == 2, "open again"); ok(M.texts():find("GPS search 0 s"), "searching again: " .. M.texts()); pageOnResume()
at(real, 1300); ok(not M.texts():find("GPS search"), "found"); screens(3); ok(not M.texts():find("average") and not M.texts():find("walked") and M.texts():find("climb left"), "no walked distance"); M.dump("trip_few_" .. look)
screens(1); press("GPS"); ok(M.texts():find("From phone"), "GPS from the phone"); press("GPS"); screens(4); ok(M.texts():find("walked") and M.texts():find("0 | m"), "walked distance begins at zero")
open(real); at(real, 1000); pageOnPause(); ok(M.held == 1, "always on: GPS stays open, the compass closes"); pageOnResume(); ok(M.held == 2, "the compass is open at once"); ok(not M.texts():find("GPS search"), "always on: no new search")

-- The map that follows the route: every part of the screen has a map, and the pictures lie where they belong.
local function covered()
  local miss = 0
  local list = {}
  for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find("^[tuvw]%d") then list[#list + 1] = w.p end end
  for x = 0, 335, 15 do for y = 0, 479, 15 do
    local hit = false
    for _, p in ipairs(list) do if x >= p.x and x < p.x + 180 and y >= p.y and y < p.y + 180 then hit = true end end
    if not hit then miss = miss + 1 end
  end end
  return miss, #list
end
local function facing() for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find("^z%d") then return tonumber(w.p.src:match("%d+")) end end end
for _, map in ipairs { real, copy { north = false } } do
  open(map); local turns, last, most = 0, nil, 0 -- where you turn back on the same path it may turn once more and back
  for s = 0, map.total, 3 do
    at(map, s)
    local miss, count = covered(); ok(miss == 0, "map everywhere at " .. s .. " m, side " .. facing() .. ": " .. miss); most = math.max(most, count)
    local up = facing(); if last and up ~= last then turns = turns + 1 end; last = up
    if s % 900 == 0 then M.dump("follow_" .. s .. "_" .. look) end
    if s % 30 == 0 then M.tap(50); second(); ok(covered() == 0, "map everywhere with the climb open"); M.tap(M.tap(116) and 0 or 58) end
  end
  ok(turns == #map.plan - 1 or turns == #map.plan + 1, "the map turned " .. turns .. " times, planned " .. #map.plan - 1); ok(most <= 12, "pictures at once: " .. most)
end
-- Places: upright at the right spot whatever side is up, never cut, covered or more than there are pictures.
local function signs() local l = {}; for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find("^b%a%.png") then l[#l + 1] = w.p end end; return l end
open(real); at(real, 1000); ok(#signs() == 0, "no places without marks.lua")
local crowd = {}
for s = 0, real.total, 40 do local x, y, a = xy(real, s); for _, side in ipairs { -45, 45 } do local b = math.rad(a + side * 2); crowd[#crowd + 1] = { math.floor(x + 45 * math.sin(b)), math.floor(y + 45 * math.cos(b)), ("hstvw"):sub(#crowd % 5 + 1, #crowd % 5 + 1) } end end
package.preload.marks = function() return crowd end; package.loaded.marks = nil
for _, map in ipairs { real, copy { plan = {}, turned = {} } } do
  package.loaded.marks = nil; open(map); local seen, sides = 0, {}
  for s = 0, map.total, 15 do
    local x, y = xy(map, s); at(map, s)
    local up = facing() or 0; local a = math.rad(up); local my = M.find("^m%d").p.y + 24
    local list = signs(); ok(#list <= 8, "places at once: " .. #list); seen = seen + #list; if #list > 0 then sides[up] = true end
    for _, p in ipairs(list) do
      local hit = false
      for _, m in ipairs(crowd) do
        local e, n = (m[1] - x) / map.mpp, (m[2] - y) / map.mpp
        if p.src == "b" .. m[3] .. ".png" and math.abs(168 + e * math.cos(a) - n * math.sin(a) - p.x - 25) < 3 and math.abs(my - e * math.sin(a) - n * math.cos(a) - p.y - 25) < 3 then hit = true end
      end
      ok(hit, "a place stands where it belongs, side " .. up); ok(p.x >= -1 and p.x <= 287 and p.y >= 95 and p.y + 50 <= 431, "not cut")
      ok(not (p.x + 25 > 225 and p.y + 25 < 166), "not under the sign and the compass")
    end
  end
  ok(seen > 100, "places were seen: " .. seen); if map == real then local k = 0; for _ in pairs(sides) do k = k + 1 end; ok(k >= 2, "on several sides: " .. k) end
end
-- A chosen place near the route: its name, the distance and the arrow in the bottom row.
do
  local spot, turn
  for i, t in ipairs(real.turns) do local before = i > 1 and real.turns[i - 1].at or 0; if t.at - before > 500 then spot, turn = before + 250, t.at; break end end
  ok(spot, "the test needs a long way without a turn")
  local px, py, a = xy(real, spot); local r = math.rad(a)
  local e, n = math.floor(px + 60 * math.cos(r) + 0.5), math.floor(py - 60 * math.sin(r) + 0.5) -- 60 m to the right
  package.preload.marks = function() return { { e, n, "a", "Bakery", e, n, { spot }, true }, { e, n + 60, "h" } } end
  package.loaded.marks = nil; open(real)
  local function row() local name, dist, way; for _, w in ipairs(M.widgets) do if M.visible(w) then
    if w.p.text == "Bakery" then name = true end
    if w.p.src and w.p.src:find("^j%d") then way = tonumber(w.p.src:match("%d+")) end end end
    return name, way end
  at(real, spot - 200); ok(not select(2, row()), "no arrow yet, 200 m before it")
  at(real, spot - 100); local name, way = row(); ok(name and way, "told 100 m before it"); M.dump("near_ahead_" .. look)
  at(real, spot - 2); name, way = row(); ok(name and way and way >= 2 and way <= 6 or facing() ~= nil and name and way, "beside it: to the right, " .. tostring(way)); ok(M.texts():find("60 m") or M.texts():find("50 m"), "its distance: " .. M.texts())
  if real.plan then local up = facing() or 0; local want = math.floor(((a + 90 - up) % 360) / 22.5 + 0.5) % 16; local off = math.abs(want - way) % 16; ok(math.min(off, 16 - off) <= 1, "the arrow is relative to the map: " .. way .. ", wanted " .. want) end
  at(real, spot + 40); ok(not row(), "behind it: the street again")
  M.tap(480); at(real, spot - 200)
  -- Before a turn the street is more important.
  package.preload.marks = function() return { { 0, 0, "a", "Inn", 0, 0, { math.floor(turn) }, true } } end
  package.preload.streets = function() return { { 0, "Long Street" } } end; package.loaded.streets = nil
  package.loaded.marks = nil; open(real); at(real, turn - 100); ok(M.texts():find("Inn") and M.find("^j%d"), "told 100 m before the turn"); at(real, turn - 40); ok(M.texts():find("Long Street") and not M.texts():find("Inn"), "not in the last 60 m before a turn")
  package.preload.streets = nil; package.loaded.streets = nil
  local x0, y0 = xy(real, spot)
  package.preload.marks = function() return { { e, n, "z", "Bakery", math.floor(x0), math.floor(y0), { spot }, true } } end
  package.loaded.marks = nil; open(real); at(real, spot); name, way = row(); ok(name and not way and M.texts():find("here"), "at the door: " .. M.texts()); M.dump("near_here_" .. look)
end
package.preload.marks = nil; package.loaded.marks = nil

-- Streets: the present one, the next one with its arrow from 80 m before it, places between streets.
do
  local A = require("ahead"); local t = { { at = 505, action = 3 }, { at = 700, action = 2 } }
  local s = { { 0, "Długa" }, { 500, "Krótka" }, { 600, "" }, { 900, "Most Piaskowy" } }
  local function is(along, name, arrow) local a, b = A.street(s, t, along); ok(a == name and b == arrow, "street at " .. along .. ": " .. tostring(a) .. " " .. tostring(b)) end
  is(0, "Długa"); is(419, "Długa"); is(421, "Krótka", 3); is(499, "Krótka", 3); is(500, "Krótka"); is(590, "Krótka"); is(650, nil); is(830, "Most Piaskowy", 1); is(2000, "Most Piaskowy")
  ok(A.street({}, t, 10) == nil and A.street({ { 0, "" } }, nil, 10) == nil, "no streets")
  package.preload.streets = function() return { { 0, "Świętego Bartłomieja Apostoła" }, { 1000, "" }, { 1500, "Rynek" } } end; package.loaded.streets = nil
  open(real); at(real, 300); ok(M.texts():find("Świętego Bart") and not M.find("^pn"), "the street in the row: " .. M.texts()); M.dump("street_" .. look)
  at(real, 1100); ok(not M.texts():find("Rynek"), "between streets"); at(real, 1440); ok(M.texts():find("Rynek") and M.find("^pn%d"), "the next street with an arrow: " .. M.texts()); M.dump("street_next_" .. look)
  local x, y = xy(real, 300); M.place(real, x + 70, y + 70, 0); second()
  package.preload.streets = nil; package.loaded.streets = nil
end

-- GPS that trembles at the border does not turn the map back and forth.
open(real); local border, flips, last = real.plan[4][1], 0, nil
at(real, border - 30)
for i = 1, 60 do at(real, border + (i % 2 == 0 and 4 or -4)); local up = facing(); if last and last ~= up then flips = flips + 1 end; last = up end
ok(flips <= 1, "border: turned " .. flips .. " times")

-- Opened exactly where the map turns, or woken there after a long way: the map is there at once.
for _, map in ipairs { real, copy { north = false } } do for i = 2, #map.plan do for d = -4, 4, 2 do
  open(map); at(map, map.plan[i][1] + d); ok(covered() == 0, "opened " .. d .. " m from a turn of the map")
  open(map); at(map, 20); at(map, math.min(map.total, map.plan[i][1] + d)); ok(covered() == 0, "woken " .. d .. " m from a turn of the map")
end end end

-- Turns are over when you walk the new way, and not before.
local trail = require("trail")
local function corner(angle)
  local a = math.rad(angle)
  return { pts = { { 0, 0, 0 }, { 0, 200, 200 }, { 200 * math.sin(a), 200 + 200 * math.cos(a), 400 } }, total = 400, sections = { { colour = "red", from = 0, to = 400 } }, turns = { { at = 200, action = 3 } } }
end
for _, angle in ipairs { 40, 60, 90, -90, 130, 178 } do for _, turned in ipairs { true, false } do
  local map, over, early = corner(angle), nil, false
  local t = trail.new(map)
  for s = 100, 260 do
    local x, y, a = xy(map, s)
    local r = t:locate(x, y, nil, turned and a or nil)
    if r.turn == 14 and not over then over = s end
    if s < 197 and r.turn == 14 then early = true end
  end
  ok(not early, "turn of " .. angle .. ": not over before it"); ok(over and over <= (math.abs(angle) >= 130 and 216 or 209), "turn of " .. angle .. ": over at " .. tostring(over))
  if turned then ok(over and over <= 206, "turn of " .. angle .. " with compass: over at " .. tostring(over)) end
end end
-- Woken just before a turn, from any distance: the turn is still shown.
for _, t in ipairs(real.turns) do for back = 60, 300, 20 do for d = 5, 11, 2 do if t.at - back > 0 then
  local r = trail.new(real)
  for s = math.max(0, t.at - back - 40), t.at - back do local x, y = xy(real, s); r:locate(x, y) end
  local x, y = xy(real, t.at - d); local a = r:locate(x, y)
  ok(a.turn == t.action and a.turn_in <= d + 4 or a.off_route or math.abs(a.along - t.at + d) > 5, "woken before the turn at " .. t.at)
end end end end
-- GPS that drifts slowly, no compass: few turns end more than 3 m early.
math.randomseed(4)
local drift_early, drift_all = 0, 0
for _, angle in ipairs { 45, 60, 90, 120 } do for _ = 1, 100 do
  local map, jx, jy, early = corner(angle), 0, 0, false
  local t = trail.new(map)
  for s = 100, 196 do
    jx, jy = jx * 0.97 + (math.random() - 0.5) * 3, jy * 0.97 + (math.random() - 0.5) * 3
    local x, y = xy(map, s); if t:locate(x + jx, y + jy).turn == 14 then early = true end
  end
  drift_all = drift_all + 1; if early then drift_early = drift_early + 1 end
end end
print("turns over too early with a drifting GPS: " .. drift_early .. " of " .. drift_all); ok(drift_early <= drift_all * 0.06, "drifting GPS ends turns early: " .. drift_early)
do -- standing before the turn and looking around for a moment does not end it
  local map = corner(90); local t = trail.new(map); local r
  for s = 100, 192 do local x, y = xy(map, s); r = t:locate(x, y, nil, 0) end
  local x, y = xy(map, 192); r = t:locate(x, y, nil, 90); r = t:locate(x, y, nil, 90); r = t:locate(x, y, nil, 0)
  ok(r.turn == 3, "a look to the side")
end

-- Texts are cut at whole letters.
local trip = require("trip")
ok(utf8 == nil, "the test has no utf8 library, as the band")
ok(trip.cut("Śnieżka", 20, 300) == "Śnieżka" and trip.width("Śnieżka", 20) == trip.width("Sniezka", 20), "a letter of two bytes is one letter")
for width = 20, 200 do
  local s = trip.cut("Żółć źdźbło ąęśćńół Łąka", 20, width)
  ok(not s:gsub("[\194-\253][\128-\191]", ""):find("[\128-\255]") and (width < 40 or trip.width(s, 20) <= width), "whole letters: " .. s)
end

-- Vibration: once for each thing.
local B = require("buzz")
open(real); at(real, 0); for s = 1, real.total do at(real, s) end
local count = {}
for _, k in ipairs(M.buzzes) do count[k] = (count[k] or 0) + 1 end
print("vibrations on the route: turns " .. (count[B.TURN] or 0) .. ", trail changes " .. (count[B.TRAIL] or 0) .. ", off " .. (count[B.OFF] or 0) .. ", finish " .. (count[B.FINISH] or 0))
ok(count[B.FINISH] == 1 and not count[B.OFF], "finish once, never off the route"); ok((count[B.TURN] or 0) + (count[B.TRAIL] or 0) <= #real.turns + #real.sections - 1, "not more than turns and changes")
ok((count[B.TURN] or 0) + (count[B.TRAIL] or 0) >= #real.turns, "every turn: " .. (count[B.TURN] or 0) + (count[B.TRAIL] or 0) .. " of " .. #real.turns)
open(real, { stamp = "1", vibration = false }); for s = 0, 900, 2 do at(real, s) end; ok(#M.buzzes == 0, "no vibration when off")
local function off(b, yes, along) return b:next({ off_route = yes, along = along or 500, left = 5000 }, 3, 900) end
local b = B.new(); ok(not off(b, true), "the way to the start is quiet"); off(b, false); ok(off(b, true) == B.OFF and not off(b, true), "left the route, once"); off(b, false); ok(off(b, true) == B.OFF, "left again")
b = B.new(); b:next({ along = 5, left = 5000, off = 3 }, 3, 900); local buzzes = 0
for i = 1, 100 do if b:next({ off_route = i % 2 == 0, off = i % 2 == 0 and 42 or 38, along = 5, left = 5000 }, 3, 900) then buzzes = buzzes + 1 end end; ok(buzzes == 1, "beside the route: " .. buzzes .. " vibrations")
b = B.new(); ok(b:next({ along = 990, left = 10, off = 3 }, 14, 10) == B.FINISH and not b:next({ off_route = true, off = 60, along = 1000, left = 0 }, 14, 0), "quiet after the finish")
ok(trail.metres(9940) == "9.9 km" and trail.metres(9960) == "10 km" and trail.metres(123456) == "123 km", "long distances are short texts")
b = B.new(); local function near(d, change) return b:next({ along = 1000 - d, left = 5000 }, 3, d, change) end
ok(not near(60) and near(39) == B.TURN and not near(38) and not near(30), "40 m before a turn, once"); ok(B.new():next({ along = 0, left = 900 }, 1, 20, "blue") == B.TRAIL, "another trail")

-- A place is announced once, also when GPS jumps between two of them; again after a long way back.
b = B.new(); local said = 0
for i = 1, 40 do if b:next({ along = i % 2 == 0 and 500 or 590, left = 5000 }, 3, 30) then said = said + 1 end end; ok(said == 2, "two places, each once: " .. said)
b:next({ along = 200, left = 5000 }, 3, 30); ok(b:next({ along = 500, left = 5000 }, 3, 30) == B.TURN, "announced again after a long way back")
-- The first positions after a search jump: no vibration, and at most one for the turn when they are steady. The map does not turn back and forth.
do
  local t = B.settling(); ok(not t:next(0, 0, 0), "not steady at once")
  for i = 1, 7 do ok(not t:next(i, i, 0), "not yet") end; ok(t:next(8, 8, 0), "steady after small steps"); ok(t:next(9, 500, 0), "a long way with the screen off changes nothing")
  for i = 1, 9 do ok(t:next(9 + i), "a short loss") end; ok(not t:next(19) and not t:next(20, 0, 0), "lost: it begins again")
  t = B.settling(); for i = 0, 44 do ok(not t:next(i, i % 2 * 50, 0), "jumps at " .. i) end; ok(t:next(45, 50, 0), "bad reception does not silence it for ever")
end
math.randomseed(7)
local buzzed, turned_round, starts = 0, 0, 0
for start = 0, real.total - 200, 100 do
  open(real); local jx, jy, last = 0, 0, nil; starts = starts + 1
  for i = 1, 60 do
    local size = math.max(0, 100 - 3 * i)
    if i % 3 == 0 then jx, jy = (math.random() - 0.5) * 2 * size, (math.random() - 0.5) * 2 * size end
    local x, y, a = xy(real, start); M.place(real, x + jx, y + jy, a); second()
    ok(#M.buzzes <= 1, "standing at " .. start .. ": vibrations " .. #M.buzzes); ok(jx * jx + jy * jy > 1600 or covered() == 0, "map everywhere while GPS settles, " .. start)
    local up = facing(); if last and up ~= last then turned_round = turned_round + 1 end; last = up
  end
  buzzed = buzzed + #M.buzzes
end
print(string.format("GPS settles: %d starts, %d vibrations, the map turned %d times", starts, buzzed, turned_round))

-- An opening that did not finish: only a clock, and the map after a tap. Nothing stops for this test, the file only says so.
local MARK = "/data/bandnav_start.txt"
open(real); ok(M.files[MARK] == "opening", "marked while it opens"); for _ = 1, 5 do second() end; ok(M.files[MARK] == "fine", "fine after five seconds")
open(real); pageOnPause(); ok(M.files[MARK] == "fine", "screen off at once is fine too"); pageOnResume()
open(real, nil, { [MARK] = "opening" }); ok(M.texts():find("Stopped last time") and not M.find("^[tuvw]%d") and M.held == 0, "only a clock: " .. M.texts()); M.dump("stopped_" .. look)
for _, w in ipairs(M.widgets) do if w.kind == "object" then ok(w.bubbles, "a long press passes") end end
ok(not package.loaded.trailmap or package.loaded.hike == nil, "the map is not loaded"); pageOnPause(); pageOnResume(); ok(M.files[MARK] == "opening", "still careful the next time")
M.now = M.now + 60; M.timer.cb(); ok(M.texts():find(os.date("%H:%M", M.now)), "the clock goes on")
ok(M.tap(84), "button"); ok(M.texts():find("GPS search") and not M.texts():find("Stopped"), "the map opens after the tap"); for _ = 1, 6 do second() end; ok(M.files[MARK] == "fine", "and is fine")
open("text", nil, {}); ok(M.texts():find("Map error") and M.files[MARK] == "fine", "an error message is not a stop")

print(string.format("%d checks, %d failed", n, bad)); os.exit(bad == 0 and 0 or 1)
