-- Weather for a time: the forecast that the app stored first, then what the band knows. No drawing here.
local M = {}
-- Sky codes of Xiaomi bands, as Gadgetbridge lists them (XiaomiWeatherConditions). c sun, p partly cloudy, o cloudy, r rain, s snow, l sleet, t storm, f fog, w wind.
local SKY = {}
for kind, codes in pairs {
  c = { 0 }, p = { 1 }, o = { 2 }, t = { 4 }, l = { 5, 6, 19 }, f = { 18, 32 }, w = { 20, 29, 30, 31 },
  r = { 3, 7, 8, 9, 10, 11, 12, 21, 22, 23, 24, 25 }, s = { 13, 14, 15, 16, 17, 26, 27, 28, 33 },
} do for _, c in ipairs(codes) do SKY[c] = kind end end

-- forecast: { from = time of the first entry, { 4, "r" }, { 3, "o" }, ... }, one entry for each hour; false where nothing is known.
function M.at(forecast, t)
  if type(forecast) ~= "table" or type(forecast.from) ~= "number" then return nil end
  local e = forecast[math.floor((t - forecast.from) / 3600 + 0.5) + 1]
  if type(e) ~= "table" or type(e[1]) ~= "number" then return nil end
  return math.floor(e[1] + 0.5), e[2]
end

-- raw: { temp, sky } of the band. A sky code alone is not worth a place; 0 also means none.
function M.band(raw)
  local t = raw.temp and math.floor(raw.temp + 0.5)
  if not t or t < -50 or t > 55 then return nil end
  return t, SKY[raw.sky and math.floor(raw.sky + 0.5) or -1]
end

-- raw.at: when new weather came from a phone, if it did. For an hour it is better than the forecast from home.
local FRESH_S = 3600
function M.now(forecast, raw, t)
  if raw.at and t >= raw.at and t - raw.at < FRESH_S then
    local temp, kind = M.band(raw)
    if temp then return temp, kind end
  end
  local temp, kind = M.at(forecast, t)
  if temp then return temp, kind end
  return M.band(raw)
end

-- The hours with rain, snow or a storm on the way, joined where they touch: { { from, to, kind }, ... }. Not cut at the ends.
local WET = { r = "Rain", s = "Snow", l = "Sleet", t = "Storm" }
function M.wet(forecast, from, to)
  local out = {}
  if type(forecast) ~= "table" or type(forecast.from) ~= "number" then return out end
  for i, e in ipairs(forecast) do
    local kind = type(e) == "table" and WET[e[2]] and e[2]
    local a = forecast.from + (i - 1) * 3600
    if kind then
      local last = out[#out]
      if last and last.to == a then last.to = a + 3600; if kind == "t" then last.kind = "t" end
      else out[#out + 1] = { from = a, to = a + 3600, kind = kind } end
    end
  end
  for i = #out, 1, -1 do if out[i].to <= from or out[i].from >= to then table.remove(out, i) end end
  return out
end

-- What to say about the next of them. An old forecast is not good enough for exact times.
function M.words(forecast, wet, now, arrive)
  local s = wet[1]
  if not s then return nil end
  local days = (now - forecast.from) // 86400
  if days >= 1 then return days == 1 and "Old forecast: 1 day" or "Old forecast: " .. days .. " days" end
  local name = WET[s.kind]
  if s.from <= now then return name .. (s.to >= arrive and " all the way" or " until " .. os.date("%H:%M", s.to)) end
  if s.to > arrive then return name .. " from " .. os.date("%H:%M", s.from) end
  return name .. " " .. os.date("%H:%M", s.from) .. " - " .. os.date("%H:%M", s.to)
end

-- The letter of the picture: a clear sky has a moon at night.
function M.picture(kind, night) return kind == "c" and night and "m" or kind end

-- times: when you reach the next points, nearest first. An entry only where the sky changes, or the temperature by 2 degrees or more.
function M.changes(forecast, times)
  local out, last_t, last_k = {}, nil, nil
  for i, t in ipairs(times) do
    local temp, kind = M.at(forecast, t)
    if temp and (not last_t or kind ~= last_k or math.abs(temp - last_t) >= 2) then
      out[i] = { temp = temp, kind = kind }
      last_t, last_k = temp, kind
    end
  end
  return out
end

return M
