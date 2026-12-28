-- When to vibrate. It works only while the screen is on. No drawing here.
local M = {}
M.__index = M
local WARN_M = 40    -- before a turn or a change of trail
local FINISH_M = 20
local BACK_M = 25    -- so close to the route again: only then the next time away counts as new
M.TURN, M.TRAIL, M.OFF, M.FINISH, M.FRIEND = "NOTIFICATION", "SUCCESS", "FAILED", "TARGET_DONE", "HEALTH_ALERT"

local AGAIN_M = 150  -- so far before a place again: only then it is announced once more

function M.new() return setmetatable({ been = false, told = {} }, M) end

-- r: the answer of the route. action, distance, change: what the map shows as the next thing to do. Returns the kind of vibration or nil.
function M:next(r, action, distance, change)
  if r.off_route then
    if self.been and not self.lost and not self.finished then self.lost = true; return M.OFF end
    return nil -- the way to the start is not a mistake
  end
  self.been = true
  if (r.off or 0) <= BACK_M then self.lost = false end
  if r.left <= FINISH_M then
    if self.finished then return nil end
    self.finished = true
    return M.FINISH
  elseif r.left > 200 then self.finished = false end
  if action == 14 or distance > WARN_M then return nil end
  local at = r.along + distance
  -- Every place once, also when GPS jumps between two of them.
  for i = #self.told, 1, -1 do
    local t = self.told[i]
    if r.along < t - AGAIN_M then table.remove(self.told, i) elseif math.abs(t - at) <= 15 then return nil end -- GPS moves it a little
  end
  self.told[#self.told + 1] = at
  return change and M.TRAIL or M.TURN
end

-- The first positions after a search can be far off and jump. They are steady after some small steps in a row; in bad reception
-- the wait ends all the same, because a warning too many is better than none.
local STEADY_N, STEP_M, WAIT_S, LOST_N = 8, 6, 45, 10
local S = {}
S.__index = S
function M.settling() return setmetatable({ n = 0, missed = 0 }, S) end
function S:reset() self.n, self.missed, self.steady, self.x, self.since = 0, 0, false, nil, nil end
-- Once a second: the new position, or nil without one. True when it can be trusted.
function S:next(now, x, y)
  if not x then
    self.missed = self.missed + 1
    if self.missed == LOST_N then self:reset() end
    return self.steady
  end
  self.missed, self.since = 0, self.since or now
  if self.x then self.n = (x - self.x) ^ 2 + (y - self.y) ^ 2 <= STEP_M * STEP_M and self.n + 1 or 0 end
  self.x, self.y = x, y
  if self.n >= STEADY_N or now - self.since >= WAIT_S then self.steady = true end
  return self.steady
end

function M.play(kind)
  pcall(function()
    local v = require("vibrator")
    v.start({ type = v.type[kind] })
  end)
end

return M
