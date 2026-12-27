-- What comes next on the route: climbs, points and times. No drawing here.
local trail = require("trail")
local M = {}

-- By the metre. Things at the same place keep their order, so that lines do not change places while you walk.
local function in_order(list)
  for i, p in ipairs(list) do p.n, p.m = i, math.floor(p.at + 0.5) end
  table.sort(list, function(a, b) if a.m ~= b.m then return a.m < b.m end return a.n < b.n end)
end
local SWING_M = 40 -- smaller ups and downs are part of the same climb

-- Splits the route into climbs and descents: { from, to, h1, h2 }.
function M.legs(map)
  local h, ends = map.heights, {}
  if not h or #h < 2 then return {} end
  local hi, lo, dir = h[1], h[1], 0
  ends[1] = h[1]
  for i = 2, #h do
    local p = h[i]
    if p[2] > hi[2] then hi = p end
    if p[2] < lo[2] then lo = p end
    if dir >= 0 and hi[2] - p[2] >= SWING_M then
      if hi ~= ends[#ends] then ends[#ends + 1] = hi end
      dir, lo = -1, p
      hi = p
    elseif dir <= 0 and p[2] - lo[2] >= SWING_M then
      if lo ~= ends[#ends] then ends[#ends + 1] = lo end
      dir, hi = 1, p
      lo = p
    end
  end
  if ends[#ends] ~= h[#h] then ends[#ends + 1] = h[#h] end
  -- A tiny first or last part belongs to its neighbour.
  if #ends > 2 and math.abs(ends[2][2] - ends[1][2]) < SWING_M / 2 then table.remove(ends, 2) end
  if #ends > 2 and math.abs(ends[#ends][2] - ends[#ends - 1][2]) < SWING_M / 2 then table.remove(ends, #ends - 1) end
  local legs = {}
  for i = 2, #ends do legs[i - 1] = { from = ends[i - 1][1], to = ends[i][1], h1 = ends[i - 1][2], h2 = ends[i][2] } end
  return legs
end

function M.leg(legs, along)
  for _, l in ipairs(legs) do if along < l.to then return l end end
  return legs[#legs]
end

-- Walking time in seconds: 4 km/h on the flat, or the speed chosen in the app, plus an hour for each 600 m of climb.
function M.seconds(map, a, b)
  if b <= a then return 0 end
  local p, q = trail.height(map, a), trail.height(map, b)
  local up = p and q and math.max(0, p.up - q.up) or 0
  return math.floor((b - a) / (map.kmh or 4) * 3.6 + up * 6 + 0.5)
end

-- The next turn, then the next points of other kinds, nearest first.
function M.list(map, points, r, count)
  local out = { { kind = "turn", at = r.along + r.turn_in, action = r.turn } }
  if r.turn == 14 then out = {} end
  for _, p in ipairs(points) do
    if #out >= count then break end
    if p.at > r.along + 5 or p.kind == "finish" then out[#out + 1] = p end
  end
  in_order(out)
  return out
end

-- The next place to look for: a hut, a top, water, but not a turn or a new colour, which the top of the map shows.
function M.place(points, along)
  for _, p in ipairs(points) do if p.at > along + 5 and p.kind ~= "colour" and p.kind ~= "finish" then return p end end
end

-- The favourite or chosen place the route passes next: from 150 m before it until just behind it.
-- Such a mark is x, y, letter, name, the place itself, the distances from the start where the route passes, and whether it is in the list.
local NEAR_M, PAST_M = 150, 15
function M.near(marks, along)
  local best, left
  for _, m in ipairs(marks) do
    for _, a in ipairs(m[7] or {}) do
      local d = a - along
      if d >= -PAST_M and d <= NEAR_M and (not best or math.abs(d) < left) then best, left = m, math.abs(d) end
    end
  end
  return best
end

local NEXT_M, SAME_M = 80, 30 -- a street begins near its turn, not exactly there

-- What follows the manoeuvre at this distance: colour and street of the new way, metres on it, and what to do at its end.
-- change: the colour the manoeuvre leads to, when it is another. nil after the finish.
local TOGETHER_M = 40
function M.after(map, streets, at, change)
  if at >= map.total - 1 then return nil end
  local function street(s)
    local name
    for _, v in ipairs(streets) do if v[1] <= s + SAME_M then name = v[2] end end
    return name ~= "" and name or nil
  end
  local out, to, action = { colour = change, street = street(at) }, map.total, 14
  for _, t in ipairs(map.turns or {}) do if t.at > at + 1 then to, action = t.at, t.action; break end end
  for i, s in ipairs(map.sections) do
    if s.to > at + (change and TOGETHER_M or 6) then
      out.colour = out.colour or s.colour
      local new = map.sections[i + 1]
      -- A new colour without a turn is also something to look for.
      if new and s.to < to - TOGETHER_M then to, action = s.to, 1 end
      if new and math.abs(s.to - to) <= TOGETHER_M then out.next_colour = new.colour end
      break
    end
  end
  out.metres, out.action, out.next_street = to - at, action, action ~= 14 and street(to) or nil
  return out
end

-- The street under your feet, or from 80 m before it the next one with the arrow of the turn that leads there. nil between streets.
function M.street(streets, turns, along)
  local now, next
  for _, s in ipairs(streets) do if s[1] <= along then now = s else next = s; break end end
  if next and next[2] ~= "" and next[1] - along <= NEXT_M then
    local action, best = 1, SAME_M + 1
    for _, t in ipairs(turns or {}) do
      local d = math.abs(t.at - next[1])
      if d < best and t.at >= along - 8 then action, best = t.action, d end
    end
    return next[2], action
  end
  if now and now[2] ~= "" then return now[2] end
end

function M.points(map, legs, extra, marks)
  local out = {}
  for i = 1, #map.sections - 1 do out[#out + 1] = { kind = "colour", at = map.sections[i].to, colour = map.sections[i + 1].colour } end
  for i = 1, #legs - 1 do if legs[i].h2 > legs[i].h1 then out[#out + 1] = { kind = "top", at = legs[i].to, h = legs[i].h2 } end end
  for _, p in ipairs(extra or {}) do out[#out + 1] = p end
  for _, m in ipairs(marks or {}) do
    if m[8] then for _, a in ipairs(m[7]) do out[#out + 1] = { kind = "pick", at = a, name = m[4], icon = m[3] } end end
  end
  out[#out + 1] = { kind = "finish", at = map.total }
  in_order(out)
  return out
end
-- How the walker compares with the plan: 1 as planned, 1.5 half as slow again. Needs 10 planned minutes first.
function M.pace(map, from, along, elapsed)
  local plan = M.seconds(map, from, along)
  if plan < 600 then return 1 end
  return math.max(0.6, math.min(2, elapsed / plan))
end
return M
