-- Distance walked, from GPS, the route and the step counter.
local MIN_MOVE_M = 15  -- smaller moves are GPS wobble
local MAX_SPEED = 20   -- metres per second; faster is a GPS jump
local GAP_S = 10       -- longer without a position means the screen was off
local STRIDE_M = 0.7

local M = {}
M.__index = M

function M.new() return setmetatable({ metres = 0 }, M) end

-- along: distance on the route, nil when off the route. steps: today's count, nil when unknown.
function M:add(now, x, y, along, steps)
  local a = self.last
  local here = { t = now, x = x, y = y, along = along, steps = steps }
  if not a then self.last, self.seen = here, now; return end
  local gap = now - self.seen
  self.seen = now
  local dx, dy = x - a.x, y - a.y
  local moved = math.sqrt(dx * dx + dy * dy)
  if moved > MAX_SPEED * math.max(1, now - a.t) then self.last = here; return end
  if gap > GAP_S then
    local by_route = along and a.along and math.max(0, along - a.along) or 0
    local by_steps = steps and a.steps and math.max(0, steps - a.steps) * STRIDE_M or 0
    if by_route > MAX_SPEED * (now - a.t) then by_route = 0 end
    local way = math.max(moved >= MIN_MOVE_M and moved or 0, by_route)
    -- On the route its length is right, and steps are only a guess: they count off the route, and when they tell of a clear way more (a side trip).
    if by_route == 0 or by_steps > 1.5 * way + 100 then way = math.max(way, by_steps) end
    self.metres = self.metres + way
    self.last = here
  elseif moved >= MIN_MOVE_M then
    self.metres = self.metres + moved
    self.last = here
  end
end

return M
