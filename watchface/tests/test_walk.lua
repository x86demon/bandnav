-- Run from watchface/: lua tests/test_walk.lua. Walks the whole route with a noisy GPS, screen-off gaps and a detour.
package.path = "src/dark/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
package.preload.demo = function() error("no demo") end
local M, map, ahead, trail = require("mock"), require("trailmap"), require("ahead"), require("trail")
local n, bad, told = 0, 0, {}
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if not told[what] then told[what] = true; print("FAIL " .. what) end end end
local legs = ahead.legs(map)
for _, l in ipairs(legs) do ok(math.abs(l.h2 - l.h1) >= 20, "no tiny climbs") ; print(string.format("leg %d-%d: %.0f to %.0f m", l.from, l.to, l.h1, l.h2)) end
ok(legs[1].from == 0 and legs[#legs].to == map.total, "legs cover the route")
ok(ahead.pace(map, 0, map.total, 2 * ahead.seconds(map, 0, map.total)) == 2 and ahead.pace(map, 0, 100, 9999) == 1, "pace")
for _, t in ipairs(map.turns) do ok(t.at > 0 and t.at < map.total and t.action >= 2 and t.action <= 9, "turn values") end
dofile("src/main.lua")
for _, p in ipairs(map.pts) do local x, y = (p[1] - map.over.left) / map.over.mpp, (map.over.top - p[2]) / map.over.mpp; ok(x >= 20 and x <= 316 and y >= 20 and y <= 352, "whole route fits the overview") end
local first = M.texts(); ok(first:find("GPS search"), "searching: " .. first); ok(not M.find("^m%d"), "no own arrow before the first position"); M.dump("start")
for _ = 1, 3 do M.tap(480); ok(not M.texts():find("Error"), "plan screens before GPS: " .. M.texts()) end
M.dump("plan"); M.tap(480); M.tap(480)
math.randomseed(3)
local function xy(s) local p, i = map.pts, 2; while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]; local k = math.max(0, math.min(1, (s - a[3]) / math.max(1, b[3] - a[3])))
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360 end
local jx, jy = 0, 0 -- GPS drifts, it does not jump
local along, t0, wrong, off_seen, tiles_missing, dumped = 0, M.now, 0, 0, 0, {}
local shots = { [860] = "hut", [2700] = "climb", [4400] = "far" }
while along < map.total do
  M.now = M.now + 1; along = along + 1.1
  local x, y, a = xy(along)
  local detour = along > 5000 and along < 5200
  if detour then x, y = x + 90, y + 60 end
  local asleep = math.floor(along) % 300 > 60 and not detour -- screen off most of the time
  if not asleep then
    jx = jx * 0.95 + (math.random() - 0.5) * 3; jy = jy * 0.95 + (math.random() - 0.5) * 3
    M.place(map, x + jx, y + jy, a); M.timer.cb()
    local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); ok(s:find("%d:%d"), "clock")
    ok(M.find("^m%d") , "own position shown"); ok(M.find("^n%d") or M.find("^r%d"), "arrow always visible")
    if detour then if M.find("^r%d") then off_seen = off_seen + 1 end else
      local left = s:match("([%d%.]+ k?m)$") or ""; local v = tonumber(left:match("[%d%.]+")) or -9999; if left:find("km") then v = v * 1000 end
      if math.abs(v - (map.total - along)) > (v >= 10000 and 560 or 110) then wrong = wrong + 1; if wrong < 4 then print("position differs at " .. math.floor(along) .. ": " .. left) end end
    end
    local c = 0; for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find("^[tuvw]%d") then c = c + 1; ok(io.open("work/dark/" .. w.p.src), "tile exists") end end
    ok(c >= 4 and c <= 12, "map covers the screen: " .. c)
  end
  for at, name in pairs(shots) do if along >= at and not asleep and not dumped[name] then dumped[name] = true
    if name == "climb" then M.tap(50) end; M.dump(name .. "1"); print(name .. ": " .. M.texts())
    if name == "climb" then M.tap(50) end
    M.tap(480); M.dump(name .. "2"); print("   " .. M.texts()); M.tap(480); M.dump(name .. "3"); print("   " .. M.texts()); M.tap(480); M.dump(name .. "4"); print("   " .. M.texts()); M.tap(480); M.tap(480) end end
end
ok(wrong <= 20, -- a few seconds on the way back from a dead end
  "distance left is right, wrong " .. wrong .. " times"); ok(off_seen > 100, "detour noticed: " .. off_seen)
M.tap(480); M.tap(480); M.tap(480); local s = M.texts(); print("end: " .. s)
local km = tonumber(s:match("walked") and "" or s:match("([%d%.]+) | km |")); ok(km and math.abs(km - (map.total + 216) / 1000) < 0.4, "distance walked: " .. tostring(km))
M.tap(480); M.tap(480); M.place(map, 90000, 40000, 10); M.now = M.now + 5; M.timer.cb(); s = M.texts(); ok(s:find("Route is") and not s:find("Error"), "far away: " .. s); ok(M.find("^[tuvw]%d"), "start of the route shown when far away"); print(s)
print(string.format("%d checks, %d failed", n, bad)); os.exit(bad == 0 and 0 or 1)
