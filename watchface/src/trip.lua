-- Arrival, average speed and daylight. No drawing here.
local M = {}

-- metres walked since started (seconds), left: metres to the finish. Average includes rests.
function M.summary(now, started, metres, left)
  local time = now - started
  if time < 60 or metres < 50 then return {} end
  local v = metres / time
  return { speed = v * 3.6, arrive = math.floor(now + left / v + 0.5) }
end

-- Sunset of the current day in seconds since 1970 (UTC), nil when the sun does not set. Good to a few minutes.
function M.sunset(now, lat, lon)
  local rad, day = math.rad, math.floor((now + lon * 240) / 86400) -- day by local solar time
  local n = day - 10957 + 0.5 - lon / 360                          -- days since 2000-01-01 12:00, near solar noon
  local g = rad((357.529 + 0.98560028 * (n - 0.5)) % 360)
  local l = rad((280.459 + 0.98564736 * (n - 0.5)) % 360) + rad(1.915) * math.sin(g) + rad(0.020) * math.sin(2 * g)
  local e = rad(23.439)
  local decl = math.asin(math.sin(e) * math.sin(l))
  local ra = math.atan(math.cos(e) * math.sin(l), math.cos(l))
  local eot = (math.rad((280.459 + 0.98564736 * (n - 0.5)) % 360) - ra + math.pi) % (2 * math.pi) - math.pi
  local c = (math.sin(rad(-0.833)) - math.sin(rad(lat)) * math.sin(decl)) / (math.cos(rad(lat)) * math.cos(decl))
  if c < -1 or c > 1 then return nil end
  local noon = day * 86400 + 43200 - lon * 240 - eot * 43200 / math.pi
  return math.floor(noon + math.acos(c) * 43200 / math.pi)
end

-- One letter with all its bytes. The band has no utf8 library.
local LETTER = "[^\128-\191][\128-\191]*"

-- About how wide a text is on the band, in pixels. Its font has digits of one width.
function M.width(text, size)
  local w = 0
  for c in text:gmatch(LETTER) do
    w = w + (c:find("^%d") and 0.6 or c:find("^[ .,:il]") and 0.3 or c == "°" and 0.42 or c == "-" and 0.45 or c:find("^[mwMW]") and 0.9 or 0.58)
  end
  return math.ceil(w * size)
end

-- The text, cut to a width. measure: where letters have another width than here.
function M.cut(text, size, width, measure)
  measure = measure or M.width
  if measure(text, size) <= width then return text end
  local out = ""
  for c in text:gmatch(LETTER) do
    if out ~= "" and measure(out .. c .. ".", size) > width then break end
    out = out .. c
  end
  return (out:gsub("%s+$", "")) .. "."
end

function M.span(s)
  local m = math.max(1, math.floor(s / 60 + 0.5))
  if m < 60 then return m .. " min" end
  return string.format("%d h %02d", math.floor(m / 60), m % 60)
end

return M
