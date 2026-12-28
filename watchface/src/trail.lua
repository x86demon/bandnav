-- Finds the position on the route. No drawing here.
local OFF_ROUTE_M = 40 -- GPS on a wrist is often 5 to 15 m wrong
local SAME_M = 15      -- parts of the route this close to each other are told apart by the distance walked

-- Start and finish are often the same place, and the way back is often the way out. Then the position alone does not tell
-- which part of the route it is. Until a real part of it has been walked, the choice is open: the walking direction can change it.
local REAL_M = 300     -- a real part of the route, on short routes a quarter
local LOOK_M = 23      -- the walking direction is measured over this distance
local LOOK_END_M = 12  -- shorter when the finish is assumed: showing it by mistake is the worse error
local HOLD_M = 60      -- an assumed start is kept up to this distance
local STRIDE_M = 0.7

local M = {}
M.__index = M

function M.new(map) return setmetatable({ map = map, along = 0, base = 0, sure = false, trace = {}, real = math.min(REAL_M, map.total / 4) }, M) end

function M.to_xy(map, lat, lon) return (lon - map.lon0) * map.kx, (lat - map.lat0) * map.ky end

-- The nearest place on the part of the route between two distances: metres to it, and its distance on the route.
local function near(p, x, y, from, to)
  local d, along = math.huge, nil
  for i = 2, #p do
    local a, b = p[i - 1], p[i]
    if b[3] >= from and a[3] <= to and b[3] > a[3] then
      local dx, dy, len = b[1] - a[1], b[2] - a[2], b[3] - a[3]
      local k = ((x - a[1]) * dx + (y - a[2]) * dy) / math.max(1e-9, dx * dx + dy * dy)
      k = math.max(0, (from - a[3]) / len, math.min(1, (to - a[3]) / len, k))
      local ex, ey = a[1] + k * dx - x, a[2] + k * dy - y
      local e = math.sqrt(ex * ex + ey * ey)
      if e < d then d, along = e, a[3] + k * len end
    end
  end
  return d, along
end

-- Did the last metres lead forward on the part of the route around this place? 1 yes, -1 no, 0 not clear.
function M:fits(x, y, along, look)
  local o, t = nil, self.trace
  for i = #t, 1, -1 do
    if (x - t[i][1]) ^ 2 + (y - t[i][2]) ^ 2 >= look * look then o = t[i]; break end
  end
  if not o then return 0 end
  local w = math.sqrt((x - o[1]) ^ 2 + (y - o[2]) ^ 2)
  local _, before = near(self.map.pts, o[1], o[2], along - 2 * w, along + 2 * w)
  local gain = before and (along - before) / w or 0
  return gain >= 0.6 and 1 or gain <= 0.3 and -1 or 0
end

-- Keeps the places of the last metres, 2 m apart. Returns the metres walked since the last one.
function M:remember(x, y, walked)
  local t = self.trace
  local last = t[#t]
  local moved = last and math.sqrt((x - last[1]) ^ 2 + (y - last[2]) ^ 2) or math.huge
  -- After a long way the last place says nothing about the direction.
  if moved > 400 or walked > 2 * moved + 100 then self.trace, self.ax = { { x, y } }, nil; return moved end
  if moved >= 2 then t[#t + 1] = { x, y } end
  if #t > 30 then table.remove(t, 1) end
  return moved
end

-- Metres after a turn at which it is over in any case. Before that it is over as soon as you walk or look the new way.
local PAST_M, BEFORE_M, AGREE_S = 8, 5, 3

-- Direction of the route between two distances.
local function bearing(p, from, to)
  local function at(s)
    for i = 2, #p do
      local a, b = p[i - 1], p[i]
      if s <= b[3] or i == #p then
        local k = b[3] > a[3] and math.max(0, math.min(1, (s - a[3]) / (b[3] - a[3]))) or 0
        return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k
      end
    end
  end
  local x1, y1 = at(from)
  local x2, y2 = at(to)
  return math.deg(math.atan(x2 - x1, y2 - y1))
end
local function apart(a, b) return math.abs((a - b + 180) % 360 - 180) end

-- Has this turn been made? heading: where the band points, nil when unknown.
function M:made(t, x, y, along, heading)
  if self.taken == t.at then
    if along >= t.at - 30 then return true end
    self.taken = nil -- went back
  end
  if along < t.at - BEFORE_M then return false end
  local b = self.bend
  if not b or b.at ~= t.at then
    local before, after = bearing(self.map.pts, t.at - 25, t.at - 3), bearing(self.map.pts, t.at + 3, t.at + 25)
    b = { at = t.at, after = after, near = math.min(40, apart(before, after) / 2), agree = 0 }
    self.bend = b
  end
  b.agree = heading and apart(heading, b.after) <= b.near and b.agree + 1 or 0
  local walked = false
  for i = #self.trace, 1, -1 do
    local dx, dy = x - self.trace[i][1], y - self.trace[i][2]
    local d2 = dx * dx + dy * dy
    -- Under 10 m GPS trembles too much; from far back (the screen was off) the straight line says nothing about the turn.
    if d2 >= 100 then walked = d2 <= 625 and along >= t.at - 2 and apart(math.deg(math.atan(dx, dy)), b.after) <= b.near; break end
  end
  if walked or b.agree >= AGREE_S then self.taken = t.at; return true end
  return false
end

-- The parts of the route that can matter near this place. All of them are measured only once in AGAIN_M: a part that was far away then
-- cannot be among the nearest ones, or within CLOSE_M, before you have moved so far. The answer is the same as with all parts.
local AGAIN_M = 100
local CLOSE_M = HOLD_M + SAME_M
function M:parts(x, y)
  local c = self.scan
  if c and (x - c.x) ^ 2 + (y - c.y) ^ 2 <= AGAIN_M * AGAIN_M then return c.parts end
  local p, d, best = self.map.pts, {}, math.huge
  for i = 2, #p do
    local a, b = p[i - 1], p[i]
    local dx, dy = b[1] - a[1], b[2] - a[2]
    local len2 = dx * dx + dy * dy
    local t = len2 > 0 and math.max(0, math.min(1, ((x - a[1]) * dx + (y - a[2]) * dy) / len2)) or 0
    d[i] = math.sqrt((x - a[1] - t * dx) ^ 2 + (y - a[2] - t * dy) ^ 2)
    if d[i] < best then best = d[i] end
  end
  local reach, parts = math.max(best + SAME_M + 2 * AGAIN_M, CLOSE_M + AGAIN_M) + 1, {}
  for i = 2, #p do if d[i] <= reach then parts[#parts + 1] = { i = i } end end
  self.scan = { x = x, y = y, parts = parts }
  return parts
end

-- steps: today's step count, nil when unknown. It tells a whole route walked with the screen off from waiting at the start.
function M:locate(x, y, steps, heading)
  local walked = steps and self.steps and (steps - self.steps) * STRIDE_M or 0
  self.steps = steps or self.steps
  local moved = self:remember(x, y, walked)
  local p, found, best = self.map.pts, self:parts(x, y), math.huge
  -- Walking direction over the last metres: tells the way out from the way back on the same path.
  if self.ax then
    local mx, my = x - self.ax, y - self.ay
    local m = math.sqrt(mx * mx + my * my)
    if m > 100 then self.ux, self.ax, self.ay = nil, x, y
    elseif m >= 12 then self.ux, self.uy, self.ax, self.ay = mx / m, my / m, x, y end
  else self.ux, self.ax, self.ay = nil, x, y end
  for _, f in ipairs(found) do
    local a, b = p[f.i - 1], p[f.i]
    local dx, dy = b[1] - a[1], b[2] - a[2]
    local len2 = dx * dx + dy * dy
    local t = len2 > 0 and ((x - a[1]) * dx + (y - a[2]) * dy) / len2 or 0
    t = math.max(0, math.min(1, t))
    local ex, ey = x - a[1] - t * dx, y - a[2] - t * dy
    local d = math.sqrt(ex * ex + ey * ey)
    f.d, f.ex, f.ey, f.along = d, ex, ey, a[3] + t * (b[3] - a[3])
    f.dir = self.ux and len2 > 0 and (dx * self.ux + dy * self.uy) / math.sqrt(len2) or 1
    if d < best then best = d end
  end
  -- Close to both the first and the last part of the route: both count, even when one of them is much closer.
  local total, real = self.map.total, self.real
  local first, last = math.huge, math.huge
  for _, f in ipairs(found) do
    f.start, f.finish = f.along <= real, f.along >= total - real
    if f.start then first = math.min(first, f.d) elseif f.finish then last = math.min(last, f.d) end
  end
  local at_start = self.along < total / 2 and walked < (total - self.along) / 2
  local reach = self.seen and at_start and HOLD_M or OFF_ROUTE_M + 1
  local ends = first <= reach and last <= HOLD_M and (x - p[1][1]) ^ 2 + (y - p[1][2]) ^ 2 <= HOLD_M * HOLD_M
  for _, f in ipairs(found) do
    f.close = f.d <= best + SAME_M or ends and (f.start and f.d <= first + SAME_M or f.finish and f.d <= last + SAME_M)
    local step = f.along - self.along
    f.cost = 3 * f.d + (step >= 0 and 0.2 * step or -2 * step) + 30 * (1 - f.dir) -- the screen may have been off for a long way
  end
  -- Among close parts prefer the nearest one that continues forward from the last position.
  local pick
  for _, f in ipairs(found) do
    local use = f.d <= best + SAME_M
    if ends and not self.sure then
      -- The distance does not decide here: stay at the start, or at the finish, until the direction speaks against it.
      if at_start then use = f.close and not f.finish else use = f.close and not f.start end
    elseif ends and at_start and f.start and moved <= 100 then use = f.close end -- went back to the start
    if use and (not pick or f.cost < pick.cost) then pick = f end
  end
  -- Other parts of the route that are as close.
  local others, cheapest = {}, math.huge
  for _, f in ipairs(found) do
    if f.close and f.d <= HOLD_M and math.abs(f.along - pick.along) > 2 * LOOK_M then
      others[#others + 1] = f
      cheapest = math.min(cheapest, f.cost)
    end
  end
  local switched, look = false, pick.along < total / 2 and LOOK_M or LOOK_END_M
  if not self.seen or #others > 0 and moved > 100 and not self.sure then self.base = pick.along end
  if self.sure and pick.cost > 100 and cheapest < 2 * pick.cost then self.sure, self.base = false, pick.along end -- a long way with the screen off
  -- The screen was off for a while where two parts of the route are close: you may have turned back, so the direction decides again.
  -- Many more steps than metres away from the last place: you did turn, and the places before that say nothing about the direction now.
  if #others > 0 and walked > 100 then
    self.sure, self.base = false, pick.along
    if walked > 1.5 * moved + 30 then self.trace = { { x, y } } end
  end
  if not self.sure and #others > 0 and self:fits(x, y, pick.along, look) < 0 then
    local to
    for _, f in ipairs(others) do
      if (not to or f.d < to.d) and self:fits(x, y, f.along, look) > 0 then to = f end
    end
    if to then pick, self.base, switched = to, to.along, true end
  end
  if pick.d <= OFF_ROUTE_M then
    self.seen = true
    if pick.along - self.base >= real or #others == 0 and pick.along >= real then self.sure = true end
  end
  local r = { off = pick.d, switched = switched, along = pick.along, left = self.map.total - pick.along, off_route = pick.d > OFF_ROUTE_M,
    back = math.deg(math.atan(-pick.ex, -pick.ey)) % 360 } -- direction to the nearest point of the route
  if not r.off_route then self.along = pick.along end
  local s = self.map.sections
  for i = 1, #s do
    if pick.along < s[i].to or i == #s then
      r.colour = s[i].colour
      if s[i + 1] then r.next_colour, r.next_in = s[i + 1].colour, s[i].to - pick.along end
      break
    end
  end
  r.turn, r.turn_in = 14, r.left -- the finish
  for _, t in ipairs(self.map.turns or {}) do
    if t.at >= pick.along - PAST_M and not self:made(t, x, y, pick.along, heading) then
      r.turn, r.turn_in = t.action, math.max(0, t.at - pick.along)
      break
    end
  end
  return r
end

-- The next thing to do: action, metres to it, and the new trail colour when the trail changes there.
-- A change of trail without a turn counts as going straight on, from 300 m before it.
local TOGETHER_M, STRAIGHT_FROM_M = 40, 300
-- With two turns close together, the change belongs to the nearer one.
function M.manoeuvre(r, turns)
  local gap = r.next_colour and math.abs(r.next_in - r.turn_in)
  local nearest = true
  if gap and turns then
    local change = r.along + r.next_in
    for _, t in ipairs(turns) do if t.at > r.along + r.turn_in + 1 and math.abs(t.at - change) < gap then nearest = false end end
  end
  if gap and gap <= TOGETHER_M and not nearest then return r.turn, r.turn_in, nil end
  if gap and gap <= TOGETHER_M then return r.turn, r.turn_in, r.next_colour end
  if r.next_colour and r.next_in < r.turn_in and r.next_in <= STRAIGHT_FROM_M then return 1, r.next_in, r.next_colour end
  return r.turn, r.turn_in, nil
end

-- Height at a distance on the route, and climb and descent left. nil when the route has no heights.
function M.height(map, along)
  local h = map.heights
  if not h or #h < 2 then return nil end
  local i, last = 2, #h
  while i < last do
    local mid = (i + last) // 2
    if h[mid][1] < along then i = mid + 1 else last = mid end
  end
  local a, b = h[i - 1], h[i]
  local k = b[1] > a[1] and math.max(0, math.min(1, (along - a[1]) / (b[1] - a[1]))) or 1
  local function mix(n) return a[n] + (b[n] - a[n]) * k end
  local function round(v) return math.floor(v + 0.5) end
  return { now = round(mix(2)), up = round(h[#h][3] - mix(3)), down = round(h[#h][4] - mix(4)) }
end

function M.metres(m)
  if m >= 9950 then return string.format("%d km", math.floor(m / 1000 + 0.5)) end -- a digit more does not fit
  if m >= 1000 then return string.format("%.1f km", m / 1000) end
  if m >= 100 then return string.format("%d m", math.floor(m / 10 + 0.5) * 10) end
  return string.format("%d m", math.floor(m + 0.5))
end

return M