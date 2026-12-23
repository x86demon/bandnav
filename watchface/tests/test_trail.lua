-- Run from watchface/: lua tests/test_trail.lua
package.path = "src/?.lua;work/?.lua;" .. package.path
local trail, map = require("trail"), require("trailmap")
local bad, n = 0, 0
local function eq(a, b, what) n = n + 1; if a ~= b then bad = bad + 1; print("FAIL " .. what .. ": " .. tostring(a) .. ", want " .. tostring(b)) end end
local function m(r) local a, b, c = trail.manoeuvre(r); return a .. " " .. b .. " " .. tostring(c) end
eq(m { turn = 2, turn_in = 120, next_colour = "yellow", next_in = 100 }, "2 120 yellow", "turn onto another trail")
eq(m { turn = 2, turn_in = 120, next_colour = "yellow", next_in = 900 }, "2 120 nil", "turn, same trail")
eq(m { turn = 2, turn_in = 900, next_colour = "blue", next_in = 200 }, "1 200 blue", "straight on, trail changes")
eq(m { turn = 2, turn_in = 900, next_colour = "blue", next_in = 500 }, "2 900 nil", "change still far")
eq(m { turn = 3, turn_in = 50, next_colour = "none", next_in = 50 }, "3 50 none", "marks end at the turn")
eq(m { turn = 14, turn_in = 50 }, "14 50 nil", "finish")
local two = { { at = 1380, action = 2 }, { at = 1435, action = 3 } }
local function m2(r) local a, b, c = trail.manoeuvre(r, two); return a .. " " .. b .. " " .. tostring(c) end
eq(m2 { along = 1360, turn = 2, turn_in = 20, next_colour = "yellow", next_in = 55 }, "2 20 nil", "first of two turns: no sign yet")
eq(m2 { along = 1390, turn = 3, turn_in = 45, next_colour = "yellow", next_in = 25 }, "3 45 yellow", "second of two turns: sign")
print("changes on this route:")
for i = 1, #map.sections - 1 do
  local at, best = map.sections[i].to, nil
  for _, t in ipairs(map.turns) do if math.abs(t.at - at) <= 40 then best = t end end
  print(string.format("  %d m: %s to %s, %s", at, map.sections[i].colour, map.sections[i + 1].colour, best and "turn " .. best.action or "straight on")) end
print(n .. " checks, " .. bad .. " failed"); os.exit(bad == 0 and 0 or 1)
