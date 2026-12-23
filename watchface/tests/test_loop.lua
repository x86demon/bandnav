-- Run from watchface/: lua tests/test_loop.lua [folder of trail.lua]. Start and finish at the same place. All routes are made up.
package.path = (arg[1] or "src") .. "/?.lua;src/?.lua;" .. package.path
local trail = require("trail")
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; print("FAIL " .. what) end end

local function route(corners)
  local pts, s = { { corners[1][1], corners[1][2], 0 } }, 0
  for i = 2, #corners do
    local a, b = corners[i - 1], corners[i]
    s = s + math.sqrt((b[1] - a[1]) ^ 2 + (b[2] - a[2]) ^ 2)
    pts[i] = { b[1], b[2], s }
  end
  return { pts = pts, total = s, sections = { { colour = "red", from = 0, to = s } }, turns = {} }
end
local function xy(map, s)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = math.max(0, math.min(1, (s - a[3]) / (b[3] - a[3])))
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k
end
local R = {
  { "loop", route { { 0, 0 }, { 0, 800 }, { 700, 800 }, { 700, 0 }, { 0, 0 } } },
  { "loop, narrow", route { { 0, 0 }, { 0, 800 }, { 700, 800 }, { 250, 0 }, { 60, 60 }, { 0, 0 } } },
  { "loop, start on a straight path", route { { 0, 0 }, { 500, 0 }, { 500, 900 }, { -500, 900 }, { -500, 0 }, { 0, 0 } } },
  { "loop, 300 m shared", route { { 0, 0 }, { 0, 300 }, { -500, 700 }, { 0, 1100 }, { 500, 700 }, { 0, 300 }, { 0, 0 } } },
  { "loop, legs 25 m apart", route { { 0, 0 }, { 0, 500 }, { 500, 900 }, { 600, 500 }, { 25, 450 }, { 25, 20 }, { 0, 0 } } },
  { "short loop", route { { 0, 0 }, { 0, 120 }, { 100, 120 }, { 100, 0 }, { 0, 0 } } },
  { "there and back", route { { 0, 0 }, { 0, 1000 }, { 300, 1500 }, { 0, 1000 }, { 0, 0 } } },
}
-- Walks a list of places one metre apart. truth(i): the real place on the route. Returns the longest stretch with a wrong place, and the last result.
local function walk_it(map, t, path, awake, noise)
  local run, worst, r = 0, 0, nil
  local jx, jy = 0, 0
  for i, q in ipairs(path) do
    jx, jy = jx * 0.97 + (math.random() - 0.5) * (noise or 0), jy * 0.97 + (math.random() - 0.5) * (noise or 0)
    if not awake or awake(i) then
      r = t:locate(q[1] + jx, q[2] + jy)
      if math.abs(r.along - q[3]) > 60 then run = run + 1; worst = math.max(worst, run) else run = 0 end
    end
  end
  return worst, r
end
local function along(map, a, b, path)
  path = path or {}
  local step = b >= a and 1 or -1
  for s = a, b, step do local x, y = xy(map, s); path[#path + 1] = { x, y, s } end
  return path
end

for _, e in ipairs(R) do
  local name, map = e[1], e[2]
  local total, line = map.total, string.format("%-32s %4.0f m |", name, map.total)
  -- 1. The first position beside the start.
  local wrong = {}
  for _, d in ipairs { 0, 10, 20, 30, 40 } do
    local w = 0
    for g = 0, 350, 10 do
      local a = math.rad(g)
      if trail.new(map):locate(d * math.cos(a), d * math.sin(a)).along > total / 2 then w = w + 1 end
    end
    wrong[#wrong + 1] = w
    ok(w == 0, name .. ": " .. d .. " m beside the start taken as the finish in " .. w .. " of 36 directions")
  end
  line = line .. " first position wrong " .. table.concat(wrong, "/") .. " of 36 |"
  -- 2. From there to the start, then along the route.
  local worst, count = 0, 0
  for _, d in ipairs { 0, 10, 20, 30, 40 } do for g = 0, 350, 10 do
    local a, path = math.rad(g), {}
    for m = d, 1, -1 do path[#path + 1] = { m * math.cos(a), m * math.sin(a), 0 } end
    local w = walk_it(map, trail.new(map), along(map, 0, math.min(400, math.floor(total * 0.45)), path))
    worst = math.max(worst, w); if w > 0 then count = count + 1 end
  end end
  line = line .. string.format(" walk away: %d of 180 wrong, up to %d m |", count, worst)
  ok(worst <= 30, name .. ": wrong for " .. worst .. " m after the start")
  -- 3. Opened again before the finish, then walked to the end.
  line = line .. " opened again:"
  for _, before in ipairs { 200, 100, 30 } do if before < total / 2 then
    local w, r = walk_it(map, trail.new(map), along(map, total - before, total))
    line = line .. string.format(" %d m: %d m wrong, %.0f left;", before, w, r.left)
    ok(w <= 30, name .. ": opened again " .. before .. " m before the finish, wrong for " .. w .. " m")
    ok(r.left <= 10, name .. ": opened again " .. before .. " m before the finish, " .. r.left .. " m left at the end")
  end end
  -- 4. The whole route, awake all the time, for a fifth of it, and with a noisy GPS.
  line = line .. " whole route:"
  for k, awake in ipairs { false, function(i) return i % 300 < 60 or i > total - 40 end, false } do
    math.randomseed(7)
    local w, r = walk_it(map, trail.new(map), along(map, 0, total), awake or nil, k == 3 and 3 or 0)
    line = line .. string.format(" %d m wrong, %.0f left;", w, r.left)
    ok(w <= 30, name .. ": whole route " .. k .. ", wrong for " .. w .. " m"); ok(r.left <= 15, name .. ": whole route " .. k .. ", finish not reached: " .. r.left)
  end
  -- 5. Back to the start after a short way (something was forgotten), then out again.
  local out = math.min(350, math.floor(total * 0.4))
  local w, r = walk_it(map, trail.new(map), along(map, 0, 120, along(map, out, 0, along(map, 0, out))))
  line = line .. string.format(" turned back: %d m wrong", w)
  ok(w <= 30, name .. ": turned back, wrong for " .. w .. " m"); ok(math.abs(r.along - 120) < 5, name .. ": turned back, then " .. r.along)
  print(line)
end

-- A look at 60 m, then the next one 40 m before the finish: the screen was off all the way.
for _, e in ipairs(R) do
  local map, t = e[2], trail.new(e[2])
  walk_it(map, t, along(map, 0, math.min(60, map.total // 5)))
  local w, r = walk_it(map, t, along(map, map.total - 40, map.total))
  ok(w <= 30 and r.left <= 10, e[1] .. ": asleep all the way, wrong for " .. w .. " m, " .. r.left .. " left")
  -- With the step counter the first look is right; waiting at the start for hours stays the start.
  t = trail.new(map); t:locate(0, 0, 1000)
  local x, y = xy(map, map.total - 40)
  local steps = 1000 + math.floor(map.total / 0.7)
  local woken = t:locate(x, y, steps).left
  t = trail.new(map); t:locate(0, 0, 1000)
  local waited = t:locate(x, y, 1060).along
  ok(math.abs(woken - 40) < 2, e[1] .. ": asleep all the way, with steps: " .. woken .. " left"); ok(waited <= map.total / 2, e[1] .. ": waited at the start: " .. waited)
  print(string.format("%-32s asleep all the way: %d m wrong, %.0f left; with steps, first look 40 m before the finish: %.0f left", e[1], w, r.left, woken))
end
-- The same with a noisy GPS, 40 times each: walking away, opened again, and standing at the start for ten minutes. In short stretches the
-- noise can look like walking back, so this counts the walks with a wrong stretch of more than 30 m, and the seconds that show the finish.
math.randomseed(11)
for _, e in ipairs(R) do
  local map, away, again, missed, shown, most = e[2], 0, 0, 0, 0, 0
  for _ = 1, 40 do
    if walk_it(map, trail.new(map), along(map, 0, math.min(400, map.total * 0.45 // 1)), nil, 4) > 30 then away = away + 1 end
    local w, r = walk_it(map, trail.new(map), along(map, map.total - 150, map.total), nil, 4)
    if w > 30 then again = again + 1 end
    most = math.max(most, w)
    if r.left > 30 then missed = missed + 1 end
    local t, jx, jy = trail.new(map), 0, 0
    for _ = 1, 600 do
      jx, jy = jx * 0.97 + (math.random() - 0.5) * 4, jy * 0.97 + (math.random() - 0.5) * 4
      if t:locate(jx, jy).along > map.total / 2 then shown = shown + 1 end
    end
  end
  print(string.format("%-32s noisy GPS: walking away wrong %d of 40, opened again wrong %d of 40 (longest %d m), finish missed %d of 40, finish shown while standing %.1f %% of the time", e[1], away, again, most, missed, shown / 240))
  ok(away <= 2 and again <= 2 and missed == 0, e[1] .. ": noisy GPS")
  ok(shown / 240 < 5, e[1] .. ": finish shown while standing at the start")
end
-- A route that crosses itself: the crossing keeps the right part, in both directions.
local eight = route { { 0, 0 }, { 400, 400 }, { 800, 400 }, { 800, 0 }, { 400, 0 }, { 0, 400 }, { -300, 400 } }
local w, r = walk_it(eight, trail.new(eight), along(eight, 0, eight.total))
ok(w == 0 and r.left < 1, "crossing: wrong for " .. w)
w = walk_it(eight, trail.new(eight), along(eight, eight.total - 700, eight.total))
ok(w <= 30, "crossing, opened again before it: wrong for " .. w)
-- 1 km on the same path at both ends, opened again on the way back.
local long = route { { 0, 0 }, { 0, 1000 }, { -500, 1500 }, { 500, 1500 }, { 0, 1000 }, { 0, 0 } }
w, r = walk_it(long, trail.new(long), along(long, long.total - 900, long.total))
ok(w <= 30 and r.left < 1, "long way back, opened again: wrong for " .. w .. ", left " .. r.left); print("opened again 900 m before the finish on a shared path: " .. w .. " m wrong, " .. math.floor(r.left) .. " left")
-- The same with short looks: 5 m awake, 145 m asleep. The second look is right.
local t, looks = trail.new(long), {}
for s = long.total - 900 // 1, long.total do
  local i = math.floor(s - long.total + 900)
  if i % 150 < 5 then local x, y = xy(long, s); looks[i // 150 + 1] = math.abs(t:locate(x, y, math.floor(i / 0.7)).along - s) < 60 end
end
print("short looks: " .. tostring(looks[1]) .. " " .. tostring(looks[2]) .. " " .. tostring(looks[3]))
for i = 2, #looks do ok(looks[i], "short looks, opened again: look " .. i) end
for _, e in ipairs(R) do
  local map, t, wrong = e[2], trail.new(e[2]), 0
  for s = 0, map.total do if s % 150 < 5 then
    local x, y = xy(map, s); if math.abs(t:locate(x, y, math.floor(s / 0.7)).along - s) > 60 then wrong = wrong + 1 end
  end end
  ok(wrong <= 5, e[1] .. ": whole route in short looks, wrong in " .. wrong) -- one look is 5 m: the first one after turning round while asleep cannot be right
end
-- There and back, and the screen was off around the turning point: the way back is the way back.
for _, half in ipairs { 1000, 2000, 4000 } do for _, off in ipairs { 100, 300, 500 } do
  local map = route { { 0, 0 }, { 0, half / 2 }, { 60, half }, { 0, half / 2 }, { 0, 0 } }
  local t, top, wrong, r = trail.new(map), map.total / 2, 0, nil
  for s = 0, top - off do local x, y = xy(map, s); t:locate(x, y, math.floor(s / 0.7)) end
  for s = math.ceil(top + off), map.total do
    local x, y = xy(map, s); r = t:locate(x, y, math.floor(s / 0.7))
    if math.abs(r.along - s) > 60 then wrong = wrong + 1 end
  end
  ok(wrong <= 40 and r.left < 5, "turning point, half " .. half .. ", asleep " .. off .. " m on both sides: wrong for " .. wrong .. " m, left " .. r.left)
end end
print(string.format("%d checks, %d failed", n, bad)); os.exit(bad == 0 and 0 or 1)