-- What goes on while the screen is dark, on a watch where the timer of the screen sleeps but the messages of a sensor still come, about one a second.
-- They let the watchface follow the route and vibrate. This tells when the GPS is not needed any more. No drawing here.
local M = {}
M.__index = M
M.AFTER_S = 3 -- the timer of the screen was silent for so long: the screen is dark. Not every watch tells it.
M.EVERY_S = 3 -- between two looks at the route
local OVER_S, LOST_S, STILL_S, QUIET_S, MOST_S = 120, 600, 900, 600, 3 * 3600
local STILL_M = 40 -- a GPS moves so much while you sit

function M.new(now) return setmetatable({ since = now, fixed = now, moved = now }, M) end

-- x, y: the place, or nil. over: finished, or far from the route. vibration: without it nobody needs the place in the dark.
function M:enough(now, x, y, over, vibration)
  if now < self.since then self.since, self.fixed, self.moved = now, now, now end -- the clock was set back
  if x then
    self.fixed = now
    if not self.x or (x - self.x) ^ 2 + (y - self.y) ^ 2 > STILL_M * STILL_M then self.x, self.y, self.moved = x, y, now end
  end
  if over then self.over = self.over or now else self.over = nil end
  local dark = now - self.since
  return self.over ~= nil and now - self.over >= OVER_S or now - self.fixed >= LOST_S or now - self.moved >= STILL_S or not vibration and dark >= QUIET_S or dark >= MOST_S
end

return M
