-- Run from watchface/: lua tests/test_turn.lua [dark|light]. The screen Next turn, on a hike and in a city.
local look = arg[1] or "dark"
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
for _, name in ipairs { "demo", "forecast" } do package.preload[name] = function() error("no " .. name) end end
local M, real = require("mock"), require("trailmap")
M.turns = true
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; print("FAIL " .. what) end end
local function open(map, streets, setup)
  M.files = {}
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz", "setup", "streets" } do package.loaded[k] = nil end
  package.preload.trailmap = function() return map end
  package.preload.streets = function() return streets or {} end
  package.preload.setup = function() return setup or { stamp = "1" } end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs = {}, {}
  dofile("src/main.lua")
end
local function second() M.now = M.now + 1; M.timer.cb(); local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); return s end
local function at(map, s, aside)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = math.max(0, math.min(1, (s - a[3]) / math.max(1, b[3] - a[3])))
  M.place(map, a[1] + (b[1] - a[1]) * k + (aside or 0), a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360)
  return second()
end
local function has(s, what) local t = M.texts(); ok(t:find(s, 1, true), what .. ": " .. s .. " in " .. t) end
local function no(s, what) local t = M.texts(); ok(not t:find(s, 1, true), what .. ": no " .. s .. " in " .. t) end

-- The order of the screens.
open(real); at(real, 1500); M.tap(480); has(" of 19.1 km", "Overview is second"); M.tap(480); ok(M.find("^h%d"), "Next turn is third")
M.tap(480); has("Turn | ", "then Ahead"); M.tap(480); has("Arrive in", "then Trip"); M.tap(480); has("Tap here", "then Settings"); M.tap(480); ok(M.find("^m%d"), "then the map")
open(real, nil, { stamp = "1", screens = { turn = false } }); at(real, 1500); M.tap(480); M.tap(480); has("Turn | ", "left out in the app")

-- A small town: straight streets with corners at 200, 290 and 900 m; the marks end at 600 m and there is no street from 900 m on.
local town = {}
for k, v in pairs(real) do town[k] = v end
town.pts = { { 0, 0, 0 }, { 0, 200, 200 }, { 90, 200, 290 }, { 90, 810, 900 }, { 390, 810, 1200 } }
town.total, town.points, town.heights = 1200, {}, nil
town.turns = { { at = 200, action = 3 }, { at = 290, action = 2 }, { at = 900, action = 3 } }
town.sections = { { colour = "red", from = 0, to = 200 }, { colour = "blue", from = 200, to = 600 }, { colour = "none", from = 600, to = 1200 } }
local streets = { { 0, "Długa" }, { 205, "Mostecká" }, { 288, "Josefská" }, { 900, "" } }
local function turn(s, list) open(town, list); at(town, s); M.tap(480); M.tap(480) end
turn(160, streets); ok(M.find("^h3.png"), "right"); has("40 m", "distance"); has("Turn right", "words"); has("Mostecká", "new street"); has("90 m", "its length")
has("then", "the turn after it"); ok(M.find("^pn2.png"), "left after it"); has("Josefská", "street after it"); M.dump("turn_city_" .. look)
turn(160); has("Blue trail", "without streets the trail"); has("Turn left", "then in words"); M.dump("turn_hike_" .. look)
turn(250, streets); ok(M.find("^h2.png"), "left"); has("Josefská", "street"); has("310 m", "until the marks end"); no("then", "too far to tell")
turn(400, streets); ok(M.find("^h1.png"), "straight on where the marks end"); has("200 m", "to the end of the marks"); has("Josefská", "same street")
turn(400); has("No marks", "the marks end")
turn(850, streets); has("50 m", "distance"); no("No marks", "nothing known of the new way"); has("then", "the finish follows"); has("Finish", "finish"); M.dump("turn_plain_" .. look)
turn(1000, streets); ok(M.find("^h14.png"), "flag"); has("200 m", "to the finish"); has("Arrive ", "time"); no("then", "nothing after the finish"); M.dump("turn_finish_" .. look)
turn(100, { { 0, "A" }, { 200, "Świętego Bartłomieja Apostoła" } }); has("Świętego", "long name"); no("Apostoła", "is cut"); M.dump("turn_long_" .. look)
turn(100, streets); at(town, 100, 80); has("Off the route", "the way back"); has("back to the trail", "the way back")
open(town, streets); M.tap(480); M.tap(480); ok(M.find("^h%d"), "before the first position"); has("GPS search", "and says so")

-- Along the whole hike: always a picture, a distance and no error.
open(real); M.tap(480); M.tap(480)
for s = 0, real.total, 25 do at(real, s); ok(M.find("^h%d"), "picture at " .. s); local w = M.find("^h%d"); if w then local f = io.open("icons/" .. look .. "/" .. w.p.src); ok(f, "file " .. w.p.src); if f then f:close() end end end
open(real); at(real, 7000); M.tap(480); M.tap(480); M.dump("turn_real_" .. look)
print(look .. ": " .. n .. " checks, " .. bad .. " failed")
os.exit(bad == 0)
