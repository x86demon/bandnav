-- Writes what the band shows, second by second, on a walk with noise, detours, lost GPS, taps and weather: lua tests/state.lua <main.lua> <dark|light> <out>.
-- Two versions of the watchface that show the same give the same file.
local main, look, out = arg[1], arg[2], arg[3]
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
package.preload.demo = function() error("no demo") end
local M, map = require("mock"), require("trailmap")
dofile(main)
math.randomseed(11)
local f = assert(io.open(out, "w"))
local function xy(s) local p, i = map.pts, 2; while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]; local k = math.max(0, math.min(1, (s - a[3]) / math.max(1, b[3] - a[3])))
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360 end
local names = { "x", "y", "w", "h", "text", "src", "bg_color", "text_color" }
local function write()
  local t = {}
  for i, w in ipairs(M.widgets) do if M.visible(w) then
    local v = { i }
    for _, k in ipairs(names) do v[#v + 1] = tostring(w.p[k]) end
    if tostring(w.p.src):find("^[tuvw]%d") then v[1] = "tile" end -- which widget holds a map tile is chance
    t[#t + 1] = table.concat(v, ",")
  end end
  table.sort(t)
  f:write(M.now, " ", table.concat(t, ";"), "\n")
end
local s, n = 0, 0
while s < map.total do
  n = n + 1; s = s + 1.3 + (n % 400 == 0 and 90 or 0)
  M.now = M.now + 1 + (n % 400 == 0 and 70 or 0)
  local x, y, a = xy(s)
  local side = n % 900 > 820 and 75 or n % 2500 > 2470 and 3000 or 0
  if n % 700 < 675 then M.place(map, x + side + math.random(-6, 6), y + math.random(-6, 6), (a + math.random(-15, 15)) % 360) end -- else the same bytes: GPS is lost
  if n % 97 == 0 then M.tap(480) end
  if n % 61 == 0 then M.tap(50) end
  if M.steps then M.steps(nil, n * 2 * 256) end
  if n % 500 == 0 then
    local k = n // 500 % 3
    for name, v in pairs { weatherCurrentTemperature = 4 + k, weatherCurrentTemperatureFeel = 1, weatherCurrentWeather = k * 3, weatherCurrentChanceOfRain = k * 20 } do
      if M.subs[name] then M.subs[name](nil, k == 0 and "none" or v * 256) end
    end
  end
  M.timer.cb(); write()
end
f:close(); print(n .. " seconds, " .. #M.widgets .. " widgets")
