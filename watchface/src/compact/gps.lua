-- The GPS of a watch that starts it only when one of its own commands asks. The command ends after some messages, and the open file keeps the GPS on. No drawing here.
local M = {}
M.__index = M
local PATH, RECORD = "/dev/uorb/sensor_gps0", 136
local NOTES = "/data/bandnav_gps.txt" -- stays empty; with /dev/null in its place the watch does not start the command at all
-- Without -n the command never ends, and the GPS goes on after the watchface is left. -t is only the longest wait for one message.
local SHORT_N, LONG_N = 15, 600
local AGAIN_S, SILENT_S, FIRST_S = 30, 12, 5 -- a searching GPS also sends a record every second

function M.new() return setmetatable({}, M) end

function M:ask(now)
  if self.asked and now >= self.asked and now - self.asked < AGAIN_S then return end
  self.asked = now
  pcall(os.execute, "uorb_listener sensor_gps -n " .. (self.long and LONG_N or SHORT_N) .. " -t 60 > " .. NOTES .. " &")
end

function M:close()
  if self.file then pcall(self.file.close, self.file) end
  -- The notes stay where they are: the command may still have them open.
  self.file, self.kept = nil, nil -- raw stays: opened again, the file may begin with the same old record
end

-- After a pause the silence begins anew.
function M:wake(now) self.heard = now end

-- Once a second: latitude and longitude of a new position, or nil.
function M:next(now)
  if not self.file then
    self.file, self.heard = io.open(PATH, "rb"), now
    if not self.file then self:ask(now); return nil end
  end
  local data = self.file:read("*a")
  if not data or #data < 28 or data == self.raw then
    if now < self.heard then self.heard = now end -- the clock can be set back
    if now - self.heard >= (self.kept and SILENT_S or FIRST_S) then
      -- Silent although the file was open: here the file alone does not keep the GPS on.
      if self.kept then self.long = true end
      self:close()
      self:ask(now)
    end
    return nil
  end
  self.raw, self.heard, self.kept = data, now, true
  local lat, lon = string.unpack("<ff", data:sub(-RECORD), 17) -- the newest is the last
  if lat ~= lat or lon ~= lon or (lat == 0 and lon == 0) or math.abs(lat) > 90 or math.abs(lon) > 180 then return nil end
  return lat, lon
end

return M
