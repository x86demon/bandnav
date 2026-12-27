-- What you choose on the band. It is kept in a small file, and only for the watchface that wrote it.
local M = {}
local PATH = "/data/bandnav.txt"

-- setup: the choices made in the app. map: which maps the watchface holds.
function M.load(setup, map)
  local s = { stamp = tostring(setup.stamp or ""), map = setup.map == "north" and "north" or "route", gps = (setup.gps == "screen" or setup.gps == "phone") and setup.gps or "always", vibration = setup.vibration ~= false }
  pcall(function()
    local f = io.open(PATH, "r")
    if not f then return end
    local t = f:read("*a") or ""
    f:close()
    local stamp, m, g, v = t:match("^(%d*) (%a+) (%a+) (%a+)")
    if stamp ~= s.stamp then return end
    if m == "north" or m == "route" then s.map = m end
    if g == "screen" or g == "phone" or g == "always" then s.gps = g end
    s.vibration = v ~= "off"
  end)
  local turned = type(map.plan) == "table" and #map.plan > 0 and type(map.turned) == "table"
  s.both = turned and map.north ~= false
  if not turned then s.map = "north" elseif map.north == false then s.map = "route" end
  return s
end

function M.save(s)
  pcall(function()
    local f = io.open(PATH, "w")
    if not f then return end
    f:write(s.stamp, " ", s.map, " ", s.gps, " ", s.vibration and "on" or "off")
    f:close()
  end)
end

return M
