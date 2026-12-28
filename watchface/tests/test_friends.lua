-- Run from watchface/: lua tests/test_friends.lua [dark|light]. A friend who is out of reach: the dot, one vibration, and what the watchface remembers when it is opened again.
local look = arg[1] or "dark"
package.path = "src/" .. look .. "/?.lua;src/?.lua;work/?.lua;tests/?.lua;" .. package.path
for _, name in ipairs { "demo", "forecast" } do package.preload[name] = function() error("no " .. name) end end
local M, map = require("mock"), require("trailmap")
local phone = require("phone")
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if bad < 30 then print("FAIL " .. what) end end end
local grid = phone.grid(map.pts)
-- The same as PhonePlace.kt; PhonePlaceTest compares both.
local function pack(x, y, more, check)
  local air = x and math.floor((x - grid.left) / grid.unit + 0.5) or 0
  local rest = (y and math.floor((y - grid.bottom) / grid.unit + 0.5) or 0) + 10000 * more
  local uv, temp, high = rest % 960 + 40, rest // 960 % 200, rest // 192000
  return air, uv, temp, high * 100 + (3 * air + 7 * uv + 11 * temp + 13 * high + check) % 97
end
local function lost(i, x, y, heard) return pack(x, y, (i - 1) * 24 + heard // 180 % 20, 89) end
local function back(i) return pack(nil, nil, (i - 1) * 24 + 20, 89) end
local function own(x, y) return pack(x, y, M.now // 10 % 187, 41) end

local KEYS = { "weatherCurrentAirQualityIndex", "weatherCurrentUVIndex", "weatherCurrentTemperature", "weatherCurrentHumidity" }
local all, kept -- kept: the values stay in the band
local function send(...) kept = { ... }; for i, v in ipairs(kept) do for _, cb in ipairs(all[KEYS[i]] or {}) do cb(nil, v * 256) end end end
local function open(setup, files)
  M.files, M.held = files or {}, 0
  for _, k in ipairs { "hike", "ahead", "trail", "trip", "walk", "theme", "weather", "settings", "buzz", "setup", "phone", "friends", "dataman" } do package.loaded[k] = nil end
  all = {}
  package.preload.dataman = function() return { subscribe = function(name, _, cb)
    all[name] = all[name] or {}; table.insert(all[name], cb)
    for i, k in ipairs(KEYS) do if k == name and kept then cb(nil, kept[i] * 256) end end
  end } end
  package.preload.setup = function() return setup end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs = {}, {}
  dofile("src/main.lua")
end
local function second() M.now = M.now + 1; M.timer.cb(); local s = M.texts(); ok(not s:find("Error"), "no error: " .. s); return s end
local function xy(s)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local k = (s - a[3]) / math.max(1, b[3] - a[3])
  return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k, math.deg(math.atan(b[1] - a[1], b[2] - a[2])) % 360
end
local function walk(s) local x, y, a = xy(s); M.place(map, x, y, a); return second() end
local function dot(i) for _, w in ipairs(M.widgets) do if w.kind == "label" and w.p.text == tostring(i) and w.p.w == 36 and M.visible(w) then return w.parent end end end
local function dots() local c = 0; for i = 1, 8 do if dot(i) then c = c + 1 end end; return c end
local function felt() local c = 0; for _, b in ipairs(M.buzzes) do if b == "HEALTH_ALERT" then c = c + 1 end end; return c end

for _, gps in ipairs { "always", "screen", "phone" } do
  M.buzzes, kept = {}, nil
  local setup = { stamp = "5", gps = gps }
  local function here(s) -- where you are, by the GPS that is set; then the values of the friend are gone
    if gps == "phone" then send(own(xy(s))); second(); return second() end
    return walk(s)
  end
  open(setup)
  for i = 1, 12 do here(2000 + i) end
  ok(dots() == 0 and felt() == 0 and not M.files["/data/bandnav_friends.txt"], gps .. ": nothing while you walk together")
  -- Friend 2 is lost: the app sends the point and opens the watchface again.
  local x, y = xy(1900)
  send(lost(2, x, y, M.now - 190)); second(); local s = second()
  ok(dot(2) and dots() == 1, gps .. ": the dot of friend 2")
  ok(felt() == 1, gps .. ": one vibration: " .. felt())
  ok(s:find("Friend 2 lost, %d+ m"), gps .. ": the words: " .. s)
  M.dump("friend_" .. gps .. "_" .. look)
  open(setup, M.files); second(); s = second()
  ok(felt() == 1 and dot(2) and s:find("Friend 2 lost"), gps .. ": opened again, not felt again: " .. felt() .. " " .. s)
  for i = 1, 14 do here(2010 + i) end
  ok(dot(2) and not M.texts():find("Friend 2"), gps .. ": the dot stays, the words go: " .. M.texts())
  -- Two more at once are felt as one, or not at all.
  M.now = M.now + 100
  for _, i in ipairs { 1, 8 } do send(lost(i, x + 90 * i, y + 3000, M.now - 200)); second(); second() end
  ok(dots() == 3 and felt() == 2, gps .. ": three dots " .. dots() .. ", felt " .. felt())
  for i = 1, 8 do local d = dot(i); if d then ok(d.p.x >= 0 and d.p.x + 36 <= 336 and d.p.y >= 100 and d.p.y + 36 <= 400, gps .. ": inside the map " .. d.p.x .. " " .. d.p.y) end end
  M.dump("friends_edge_" .. gps .. "_" .. look)
  -- Back: no dot, no vibration. Lost again soon: a dot, but not felt.
  send(back(8)); second(); second(); ok(dots() == 2 and not dot(8) and felt() == 2, gps .. ": 8 is back")
  M.now = M.now + 200; send(lost(8, x, y, M.now - 200)); second(); second(); ok(dot(8) and felt() == 2, gps .. ": lost again, quiet")
  send(back(8)); second(); second(); M.now = M.now + 700; send(lost(8, x, y, M.now - 200)); second(); second(); ok(felt() == 3, gps .. ": much later it is felt")
  -- Another watchface of the same band knows nothing of it.
  local files = { ["/data/bandnav_friends.txt"] = M.files["/data/bandnav_friends.txt"] }
  local was = kept; kept = nil
  open({ stamp = "6", gps = gps }, files); second(); ok(dots() == 0, gps .. ": another watchface")
  for _, junk in ipairs { "", "5", "5 x\n", "5 1\n9 1 1 1 1 1 0\n", ("7"):rep(3000) } do open(setup, { ["/data/bandnav_friends.txt"] = junk }); second(); ok(dots() == 0, "damaged file") end
  -- Everybody is there: real weather. It also ends a hike.
  kept = was; open(setup); second(); second(); ok(dots() == 1, gps .. ": read from the band"); send(40, 2, 7, 60); second(); second(); ok(dots() == 0, gps .. ": weather takes the dots away")
  send(lost(3, x, y, M.now - 200)); second(); second(); ok(dots() == 1, "again"); send(pack(nil, nil, 187, 41)); second(); second(); ok(dots() == 0, gps .. ": the end takes them away")
  -- Forgotten by everybody, it ends by itself, and the old values do not bring it back.
  send(lost(3, x, y, M.now - 200)); second(); second(); ok(dots() == 1, "once more"); M.now = M.now + 3 * 3600 + 10; second(); ok(dots() == 0, gps .. ": three hours are enough"); open(setup, M.files); second(); second(); ok(dots() == 0, gps .. ": still over")
end
-- Vibration switched off.
M.buzzes, kept = {}, nil; open({ stamp = "5", vibration = false }); local x, y = xy(1900); send(lost(2, x, y, M.now - 190)); second(); second(); ok(dot(2) and #M.buzzes == 0, "quiet when vibration is off")
-- The point does not disturb the own GPS, and no part of a message is believed.
kept = nil; open { stamp = "5" }; for i = 1, 5 do walk(3000 + i) end
send(own(xy(100))); second(); second(); local a = { lost(4, x, y, M.now) }
for i = 1, 3 do for _, cb in ipairs(all[KEYS[i]]) do cb(nil, a[i] * 256) end; second(); second(); ok(dots() == 0, "part " .. i .. " of a message") end
for _, cb in ipairs(all[KEYS[4]]) do cb(nil, a[4] * 256) end; second(); second(); ok(dot(4), "the whole message")
for i = 1, 3 do walk(3010 + i) end; ok(M.find("^ig%.png"), "the own GPS goes on")
print(n .. " checks, " .. bad .. " failed"); os.exit(bad == 0)
