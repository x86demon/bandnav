-- Friends of a hike together who are out of reach. The app sends them, see phone.lua; who walks with you is never shown.
-- Each is a dot on the map with the number and the colour that the app gave them, at the edge of the map when the place is farther away.
local buzz = require("buzz")
local M = {}
M.__index = M
local PATH = "/data/bandnav_friends.txt" -- the app wakes the band by opening the watchface again: what was told already must not be forgotten
local COLOURS = { "#D63A9B", "#8B4FD0", "#0C8F86", "#C96A12", "#9A5B3C", "#5D7F1E", "#B0243A", "#55606E" } -- the same as in TogetherScreens.kt
local STEP_S, STEPS = 180, 20
local KEEP_S = 3 * 3600 -- a dot that nobody takes back ends by itself
local QUIET_S = 600     -- somebody at the edge of the reach comes and goes: felt only once in this time
local ONCE_S = 30       -- several at once are felt as one
local NEWS_S = 12       -- how long the words stay
local SIZE = 36

local function whole(v) return math.floor(v + 0.5) end

local function load(stamp)
  local list, felt = {}, 0
  pcall(function()
    local f = io.open(PATH, "r")
    if not f then return end
    local t = f:read("*a") or ""
    f:close()
    local s, b, rest = t:match("^(%d*) (%d+)\n(.*)$")
    if s ~= stamp then return end
    felt = math.tointeger(tonumber(b)) or 0
    for i, x, y, step, first, told, gone in rest:gmatch("(%d) (%-?%d+) (%-?%d+) (%d+) (%d+) (%d+) (%d)\n") do
      i = math.tointeger(tonumber(i))
      if COLOURS[i] then list[i] = { x = tonumber(x), y = tonumber(y), step = tonumber(step), first = tonumber(first), told = tonumber(told), gone = gone == "1" } end
    end
  end)
  return list, felt
end

-- parent, box, text: of the watchface, to draw with. area: left, top and right end of the map that is free for the dots. vibrates: whether the watchface may.
function M.new(stamp, parent, box, text, area, vibrates)
  stamp = tostring(stamp or "")
  local list, felt = load(stamp)
  return setmetatable({ stamp = stamp, list = list, felt = felt, dots = {}, parent = parent, box = box, text = text, area = area, vibrates = vibrates }, M)
end

function M:save()
  pcall(function()
    local f = io.open(PATH, "w")
    if not f then return end
    f:write(self.stamp, " ", tostring(self.felt), "\n")
    for i = 1, #COLOURS do
      local p = self.list[i]
      if p then f:write(string.format("%d %d %d %d %d %d %d\n", i, whole(p.x), whole(p.y), whole(p.step), whole(p.first), whole(p.told), p.gone and 1 or 0)) end
    end
    f:close()
  end)
end

-- What the app told of one friend: the last place and its time, or no place when they are back.
function M:take(now, i, x, y, step)
  local old = self.list[i]
  if not x then
    if old and not old.gone then old.gone = true; self:save() end
    return
  end
  x, y = whole(x), whole(y)
  if old and not old.gone and old.x == x and old.y == y and old.step == step then return end
  local told = old and old.told or 0
  if (not old or old.gone) and math.abs(now - told) > QUIET_S then
    told = now
    if math.abs(now - self.felt) > ONCE_S then
      self.felt = now
      if self.vibrates() then buzz.play(buzz.FRIEND) end
    end
  end
  self.list[i] = { x = x, y = y, step = step, first = now, told = told, gone = false }
  self:save()
end

function M:clear()
  local some = false
  for _, p in pairs(self.list) do if not p.gone then p.gone = true; some = true end end
  if some then self:save() end
end

local function missing(p, now) return p and not p.gone and now - p.first <= KEEP_S end

-- The words for a short while after the vibration: who, and how far away in metres when pos is known.
function M:news(now, pos)
  local new, at
  for i = 1, #COLOURS do
    local p = self.list[i]
    if missing(p, now) and now >= p.told and now - p.told <= NEWS_S and (not at or p.told > at) then new, at = i, p.told end
  end
  if not new then return nil end
  local p = self.list[new]
  return "Friend " .. new .. " lost", pos and math.sqrt((p.x - pos[1]) ^ 2 + (p.y - pos[2]) ^ 2)
end

-- When a friend was heard last, on the clock.
function M.heard(step, now) return (now // STEP_S - (now // STEP_S - step) % STEPS) * STEP_S end

local function dot(self, i)
  local d = self.dots[i]
  if d then return d end
  d = { box = self.box(self.parent, 0, 0, SIZE, SIZE, "#FFFFFF", SIZE // 2) }
  self.box(d.box, 3, 3, SIZE - 6, SIZE - 6, COLOURS[i], SIZE // 2 - 3)
  self.text(d.box, 0, 2, SIZE, 24, "#FFFFFF", require("lvgl").ALIGN.TOP_MID):set { text = tostring(i) }
  self.dots[i] = d
  return d
end

-- pixel: from metres to the screen. mx, my: where you are on the screen. bottom: where the map ends.
function M:draw(now, pixel, mx, my, bottom)
  local flag = require("lvgl").FLAG.HIDDEN
  for i = 1, #COLOURS do
    local p, d = self.list[i], self.dots[i]
    if missing(p, now) then
      d = dot(self, i)
      local x, y = pixel(p.x, p.y)
      local dx, dy, k = x - mx, y - my, 1
      if x < self.area[1] then k = math.min(k, (self.area[1] - mx) / dx) elseif x > self.area[3] then k = math.min(k, (self.area[3] - mx) / dx) end
      if y < self.area[2] then k = math.min(k, (self.area[2] - my) / dy) elseif y > bottom then k = math.min(k, (bottom - my) / dy) end
      x, y = math.floor(mx + dx * k + 0.5) - SIZE // 2, math.floor(my + dy * k + 0.5) - SIZE // 2
      if d.x ~= x or d.y ~= y then d.box:set { x = x, y = y }; d.x, d.y = x, y end
      if d.hidden then d.box:clear_flag(flag); d.hidden = false end
    elseif d and not d.hidden then
      d.box:add_flag(flag); d.hidden = true
    end
  end
end

return M
