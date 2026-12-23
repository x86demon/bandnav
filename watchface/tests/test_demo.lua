-- Run from watchface/: lua tests/test_demo.lua
package.path = "src/dark/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
local M, map, demo = require("mock"), require("trailmap"), require("demo")
for _, s in ipairs(map.sections) do if s.colour == "yellow" then s.colour = "black" end end -- the example route has no black trail
package.preload.trailmap = function() return map end
local n, bad, told = 0, 0, {}
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if not told[what] then told[what] = true; print("FAIL " .. what) end end end
dofile("src/main.lua")
for _, w in ipairs(M.widgets) do if w.kind == "object" then ok(w.bubbles, "long press passes through") end end
local t0 = M.now
for d = 1, 4 do for t = 0, demo.length - 1 do M.now = t0 + (d - 1) * demo.length + t; M.timer.cb()
  local s, c, i, into = M.texts(), demo.at(map, t); ok(not s:find("Error"), "screen " .. d .. " " .. c.name .. ": " .. s)
  local count = 0; for _, w in ipairs(M.widgets) do if w.p.h == 43 then if M.visible(w) then count = count + 1 end end end
  local second = false; for _, w in ipairs(M.widgets) do if w.p.h == 36 and w.p.w == 48 and w.kind == "object" and w.p.radius == 4 and M.visible(w) then second = true end end
  if d == 1 and into == 6 and c.name == "Turn onto black" then
    local framed = false; for _, w in ipairs(M.widgets) do if w.p.h == 14 and w.p.w == 40 and w.p.bg_color == "#000000" and M.visible(w) then framed = true end end
    ok(framed, "black sign has white sides")
  end
  if d == 1 and into == 6 then seconds = (seconds or 0) + 1; ok(second == (c.name ~= "Turn, still blue"), "second sign only when the trail changes: " .. c.name) end
  if d == 1 then most = math.max(most or 0, count); if M.find("^r%d") then ok(count == 0, "no sign off the route") end
    if into == demo.at(map, t).s - 1 then M.dump("end_" .. i); print("   at the end of " .. c.name .. ": " .. count .. " signs") end end
  if into == 6 then M.dump("d" .. d .. "_" .. i); print(d .. " " .. c.name .. ": " .. s) end end; M.tap(480) end
ok(seconds == 5, "all scenes checked"); ok(most == 1, "one sign at most: " .. most)
print(string.format("%d checks, %d failed", n, bad)); os.exit(bad == 0 and 0 or 1)
