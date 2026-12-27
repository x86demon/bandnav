-- The place that the phone sends with "Broadcast GPS". It comes as four weather values; PhonePlace.kt in the app writes them by the same rules. No drawing here.
local M = {}
M.__index = M
M.SILENT_S = 90 -- the phone sends at least every minute; after this time it counts as lost
local MARGIN, CELLS = 5000, 9999 -- metres around the route, steps along each side
local UV = 40 -- a real UV index is never this high, so real weather cannot look like a place
local LAST = 187 -- the time in steps of 10 s, which begins again after 31 minutes; from here on: the phone has stopped sending
local STEP_S, AHEAD_S, KNOWN_S = 10, 30, 900 -- the clocks of phone and band may differ a little
local SETTLE_S = 2 -- what the band kept while the screen was off arrives right after it goes on

function M.grid(pts)
  local x1, x2, y1, y2 = math.huge, -math.huge, math.huge, -math.huge
  for _, p in ipairs(pts) do x1, x2, y1, y2 = math.min(x1, p[1]), math.max(x2, p[1]), math.min(y1, p[2]), math.max(y2, p[2]) end
  local left, bottom = math.floor(x1) - MARGIN, math.floor(y1) - MARGIN
  local side = math.max(math.ceil(x2) + MARGIN - left, math.ceil(y2) + MARGIN - bottom)
  return { left = left, bottom = bottom, unit = math.max(2, math.ceil(side / CELLS)) }
end

local function whole(v, from, to) return type(v) == "number" and v == math.floor(v) and v >= from and v <= to end

-- air, uv, temp, humidity as the band tells them. Returns nil for real weather, else x, y in metres and the step of time, or "ended".
function M.decode(grid, air, uv, temp, humidity)
  if not (whole(air, 0, 9999) and whole(uv, UV, UV + 959) and whole(temp, 0, 199) and whole(humidity, 0, 996)) then return nil end
  local high = humidity // 100
  if humidity % 100 ~= (3 * air + 7 * uv + 11 * temp + 13 * high + 41) % 97 then return nil end
  local rest = math.floor(uv - UV + 960 * (temp + 200 * high))
  local more = rest // 10000
  if more >= LAST then return "ended" end
  return grid.left + math.floor(air) * grid.unit, grid.bottom + rest % 10000 * grid.unit, more
end

-- Seconds since a place was sent, or nil when that is long ago.
function M.age(step, now)
  local s = (now // STEP_S - step) % LAST * STEP_S
  if s >= LAST * STEP_S - AHEAD_S then return 0 end
  return s <= KNOWN_S and s or nil
end

function M.new(pts) return setmetatable({ grid = M.grid(pts), raw = {}, woke = nil }, M) end

-- value: as the band gives it, times 256.
function M:set(key, value) self.raw[key] = type(value) == "number" and value / 256 or nil end

-- The weather on the band is a place now, not weather.
function M:sends() return (self.raw.uv or 0) >= UV end

-- When the watchface starts and when the screen goes on.
function M:wake(now) self.woke = now end

-- Once a second. The values come one by one, so they count when they are the same twice. Returns x, y and the age in seconds.
-- A place that the band kept while the screen was off tells its age itself; nil when it is too old for that.
function M:next(now)
  if self.woke and (now < self.woke or now - self.woke > SETTLE_S) then self.woke = nil end
  local r = self.raw
  local key = table.concat({ tostring(r.air), tostring(r.uv), tostring(r.temp), tostring(r.humidity) }, "/")
  if key ~= self.key then
    self.key, self.done = key, false
    self.kept = self.woke ~= nil
    return nil
  end
  if self.done then return nil end
  self.done = true
  local x, y, step = M.decode(self.grid, r.air, r.uv, r.temp, r.humidity)
  if not x then return nil end
  self.ended = x == "ended"
  if self.ended then return nil end
  return x, y, not self.kept and 0 or M.age(step, now)
end

return M
