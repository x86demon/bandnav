-- Run from watchface/: lua tests/test_start.lua. The error screen, and no drawing when nothing changes.
package.path = "src/dark/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
package.preload.demo = function() error("no demo") end
local M, real = require("mock"), require("trailmap")
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; print("FAIL " .. what) end end
local function open(map)
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz" } do package.loaded[k] = nil end
  M.files = {}
  package.preload.trailmap = function() return map end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs, M.timer, pageOnPause, pageOnResume = {}, {}, nil, nil, nil
  return pcall(dofile, "src/main.lua")
end
local function without(key) local c = {}; for k, v in pairs(real) do if k ~= key then c[k] = v end end; return c end

-- Whatever is missing in the map: no error leaves the script, and the clock goes on.
for _, broken in ipairs { {}, without("pts"), without("sections"), without("total"), without("tiles"), "text" } do
  local name = type(broken) == "table" and next(broken) and "a part of the map is missing" or "no map"
  local fine = open(broken)
  local s = M.texts()
  ok(fine, name .. ": the script ends normally")
  ok(s:find("Error"), name .. ": message, got " .. s)
  ok(s:find(os.date("%H:%M", M.now)), name .. ": the time")
  ok(type(pageOnPause) == "function" and type(pageOnResume) == "function", name .. ": pause and resume")
  if fine then
    M.now = M.now + 60; M.timer.cb()
    ok(M.texts():find(os.date("%H:%M", M.now)) and pcall(pageOnPause) and pcall(pageOnResume), name .. ": the clock goes on")
  end
end

-- A script that is missing.
M.files = {}
package.loaded.hike, package.preload.hike = nil, function() error("not enough memory") end
for _, k in ipairs { "ahead", "trail", "trip", "walk", "theme" } do package.loaded[k] = nil end
for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
ok(pcall(dofile, "src/main.lua") and M.texts():find("Map error") and M.texts():find("not enough memory"), "a script that fails")
package.preload.hike = nil

-- Standing still: a second without news changes nothing on the screen.
ok(open(real) and not M.texts():find("Map error"), "a good map starts")
M.now = M.now - M.now % 60
local p = real.pts[#real.pts // 2]
for page = 1, 5 do
  for _ = 1, 3 do M.now = M.now + 1; M.place(real, p[1], p[2], 90); M.timer.cb() end
  local calls = 0
  for _, w in ipairs(M.widgets) do for _, f in ipairs { "set", "add_flag", "clear_flag" } do
    local old = w[f]; w[f] = function(...) calls = calls + 1; return old(...) end
  end end
  M.now = M.now + 1; M.place(real, p[1], p[2], 90); M.timer.cb()
  ok(calls <= 1, "page " .. page .. " draws " .. calls .. " times")
  M.tap(480)
end
-- The error screen lets a long press through.
ok(open {}, "error screen again")
for _, w in ipairs(M.widgets) do if not w.parent and w.p.h == 480 then ok(w.bubbles, "a long press reaches the band") end end

-- The map of the route opened before is not used.
M.files = {}
package.loaded.trailmap = {}
package.preload.trailmap = function() return real end
for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
ok(pcall(dofile, "src/main.lua") and not M.texts():find("Map error"), "an old map in memory")

-- Far from the route the message stays, also in the seconds without a new position.
ok(open(real), "far")
M.place(real, real.pts[1][1] + 6000, real.pts[1][2], 0); M.now = M.now + 1; M.timer.cb()
for i = 1, 8 do ok(M.texts():find("Route is"), "far from the route, second " .. i); M.now = M.now + 1; M.timer.cb() end
M.tap(480); ok(M.texts():find("Route is"), "far from the route, after a tap")

-- The way to the start does not make the arrival later.
local ahead = require("ahead")
local function arrive(approach)
  open(real)
  local x, y = real.pts[1][1], real.pts[1][2]
  for s = approach, 1, -1.1 do M.now = M.now + 1; M.place(real, x - s, y, 90); M.timer.cb() end
  local i, from = 2, M.now
  while ahead.seconds(real, 0, real.pts[i][3]) < 1500 do i = i + 1 end
  for k = 1, i do
    local p = real.pts[k]
    M.now = from + math.floor(ahead.seconds(real, 0, p[3])); M.place(real, p[1], p[2], 0); M.timer.cb()
  end
  for _ = 1, 3 do M.tap(480) end
  local h, m = M.texts():match("in (%d+) h (%d+)")
  return h * 60 + m
end
local near, far = arrive(0), arrive(1500)
ok(math.abs(near - far) <= 15, "arrival: " .. near .. " min without and " .. far .. " min with a way to the start")

-- Raw battery values between two percent.
ok(open(real), "battery"); M.battery = 62.5
open(real); for _ = 1, 3 do M.tap(480) end
ok(M.texts():find("%d+ | %%") and not M.texts():find("Error"), "battery: " .. M.texts())

-- The clock is set back while GPS is lost: not shown as live.
open(real); M.place(real, p[1], p[2], 0); M.now = M.now + 1; M.timer.cb()
M.now = M.now - 3600; M.timer.cb()
ok(M.find("^iy"), "clock set back: the old position is not live")
print(n .. " checks, " .. bad .. " failed"); os.exit(bad == 0)
