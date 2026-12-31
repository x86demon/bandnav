-- Arrival, average speed and daylight. No drawing here.
local M = {}

-- metres walked since started (seconds), left: metres to the finish. Average includes rests.
function M.summary(now, started, metres, left)
  local time = now - started
  if time < 60 or metres < 50 then return {} end
  local v = metres / time
  return { speed = v * 3.6, arrive = math.floor(now + left / v + 0.5) }
end

-- Sunrise and sunset of the day of t, by the sun, in seconds since 1970 (UTC). Good to a few minutes.
-- Without them the third value tells whether the sun is up all day.
function M.sun(t, lat, lon)
  local rad, day = math.rad, math.floor((t + lon * 240) / 86400) -- day by local solar time
  local n = day - 10957 + 0.5 - lon / 360                        -- days since 2000-01-01 12:00, near solar noon
  local g = rad((357.529 + 0.98560028 * (n - 0.5)) % 360)
  local l = rad((280.459 + 0.98564736 * (n - 0.5)) % 360) + rad(1.915) * math.sin(g) + rad(0.020) * math.sin(2 * g)
  local e = rad(23.439)
  local decl = math.asin(math.sin(e) * math.sin(l))
  local ra = math.atan(math.cos(e) * math.sin(l), math.cos(l))
  local eot = (math.rad((280.459 + 0.98564736 * (n - 0.5)) % 360) - ra + math.pi) % (2 * math.pi) - math.pi
  local c = (math.sin(rad(-0.833)) - math.sin(rad(lat)) * math.sin(decl)) / (math.cos(rad(lat)) * math.cos(decl))
  if c < -1 or c > 1 then return nil, nil, c < -1 end
  local noon, half = day * 86400 + 43200 - lon * 240 - eot * 43200 / math.pi, math.acos(c) * 43200 / math.pi
  return math.floor(noon - half), math.floor(noon + half)
end
function M.sunset(now, lat, lon) return (select(2, M.sun(now, lat, lon))) end

-- The times with daylight between two times: { { from, to }, ... }.
function M.light(from, to, lat, lon)
  local out = {}
  for d = -1, math.ceil((to - from) / 86400) + 1 do
    local t = from + d * 86400
    local rise, set, up = M.sun(t, lat, lon)
    if up then rise, set = t - 43200, t + 43200 end
    if rise then
      rise, set = math.max(rise, from), math.min(set, to)
      if rise < set then
        if out[#out] and rise <= out[#out][2] then out[#out][2] = math.max(set, out[#out][2]) else out[#out + 1] = { rise, set } end
      end
    end
  end
  return out
end

-- Whether it is day at a time, and the sunset before, the next sunset and the next sunrise.
function M.day(t, lat, lon)
  local before, after, morning, day
  for d = -1, 1 do
    local rise, set, up = M.sun(t + d * 86400, lat, lon)
    if up then day = true end
    if rise then
      if rise <= t and t < set then day = true end
      if set <= t then before = set elseif not after then after = set end
      if rise > t and not morning then morning = rise end
    end
  end
  return day or false, before, after, morning
end

-- The arrival against daylight: words, a short form, whether it is a warning, and what follows the arrival (sunset or sunrise) for the end of the line.
function M.arrival(now, arrive, lat, lon)
  local rise, _, up = M.sun(arrive, lat, lon)
  if not rise then return up and "no sunset today" or "no sunrise today", up and "No sunset" or "No sunrise", not up, arrive end
  local day, before, after, morning = M.day(arrive, lat, lon)
  if day and after then return M.span(after - arrive) .. " before sunset", "Sunset " .. os.date("%H:%M", after), after - arrive < 3600, after end
  if before and before >= now or not morning then return M.span(arrive - (before or arrive)) .. " after sunset", "Sunset " .. os.date("%H:%M", before or arrive), true, arrive end
  return M.span(morning - arrive) .. " before sunrise", "Sunrise " .. os.date("%H:%M", morning), true, morning
end

-- Times as places on a line: { { x, w }, ... }, at most n, each at least 6 wide.
function M.places(spells, from, to, width, n)
  local out = {}
  local function at(t) return math.floor(math.max(0, math.min(1, (t - from) / math.max(1, to - from))) * width) end
  for _, s in ipairs(spells) do
    local a, b = s.from or s[1], s.to or s[2]
    if #out < n and b > from and a < to then
      local x = math.min(at(a), width - 6)
      out[#out + 1] = { x, math.max(6, at(b) - x) }
    end
  end
  return out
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
