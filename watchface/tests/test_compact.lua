-- Run from watchface/: lua tests/test_compact.lua [folder with a built watchface: screen.lua, trailmap.lua, pictures] [name for the dumps]
-- compact.lua on one screen: every page along the whole route, texts inside their screen, the place of the phone, tests of the start.
local face, name = arg[1], arg[2]
package.path = face .. "/?.lua;src/compact/?.lua;src/?.lua;tests/?.lua;" .. package.path
local M = require("mock")
M.turns = true
local screen, real = require("screen"), require("trailmap")
local n, bad = 0, 0
local function ok(v, what) n = n + 1; if not v then bad = bad + 1; if bad < 30 then print("FAIL " .. name .. ": " .. what) end end end
local function exists(p) local f = io.open(p, "rb"); if f then f:close() end; return f ~= nil end
local lvgl = require("lvgl")
local trip = require("trip")
local W, H, R = screen.w, screen.h, screen.narrow and screen.w / 2 or 85
-- Text made of pictures is also kept as a label, so that the checks can read it.
if exists(face .. "/letters.lua") then
  package.preload.letters = function()
    local L = assert(loadfile(face .. "/letters.lua"))()
    local make = L.text
    L.text = function(parent, x, y, w, size, ...)
      local o = make(parent, x, y, w, size, ...)
      o.kind, o.p.text_font = "label", size
      M.widgets[#M.widgets + 1] = o
      return o
    end
    return L
  end
end

local function open()
  M.held = 0
  for _, k in ipairs { "letters", "compact", "ahead", "trail", "trip", "walk", "theme", "buzz", "phone", "setup", "marks", "streets" } do package.loaded[k] = nil end
  for i = #M.widgets, 1, -1 do M.widgets[i] = nil end
  M.dev, M.subs, M.timer = {}, {}, nil
  dofile("src/main.lua")
end
local function button() for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == 84 then return w end end end
local function second() M.now = M.now + 1; if not M.timer.paused then M.timer.cb() end end

-- The first opening waits for a tap, and so does the one after a stop.
open()
ok(button() and M.texts():find("Test version"), "the first opening waits: " .. M.texts())
ok(not M.files["/data/bandnav_start.txt"], "nothing is tried before the tap")
button().tap()
ok(M.files["/data/bandnav_start.txt"] == "opening", "marked")
ok(not M.texts():find("Error"), "opens: " .. M.texts())
open(); ok(button() and M.texts():find("Stopped last time"), "a stop is told: " .. M.texts()); button().tap()
for _ = 1, 4 do second() end
ok(M.files["/data/bandnav_start.txt"] == "fine", "settled")
open(); ok(not button(), "opens at once when it went well"); ok(M.texts():find("Waiting"), "waits for the phone: " .. M.texts())

-- The phone sends its place, by the rules of phone.lua.
local P = require("phone")
local grid = P.grid(real.pts)
local function send(x, y)
  local a, b = math.floor((x - grid.left) / grid.unit + 0.5), math.floor((y - grid.bottom) / grid.unit + 0.5)
  local rest = b + 10000 * (M.now // 10 % 187)
  local uv = 40 + rest % 960; rest = rest // 960
  local temp = rest % 200
  local high = rest // 200
  local h = 100 * high + (3 * a + 7 * uv + 11 * temp + 13 * high + 41) % 97
  M.subs.weatherCurrentAirQualityIndex(nil, a * 256); M.subs.weatherCurrentUVIndex(nil, uv * 256)
  M.subs.weatherCurrentTemperature(nil, temp * 256); M.subs.weatherCurrentHumidity(nil, h * 256)
end
local function ended()
  M.subs.weatherCurrentAirQualityIndex(nil, 0); local rest = 1870000
  local uv = 40 + rest % 960; rest = rest // 960; local temp, high = rest % 200, rest // 200
  M.subs.weatherCurrentUVIndex(nil, uv * 256); M.subs.weatherCurrentTemperature(nil, temp * 256)
  M.subs.weatherCurrentHumidity(nil, (100 * high + (7 * uv + 11 * temp + 13 * high + 41) % 97) * 256)
end
local function at(s)
  for i = 2, #real.pts do
    local a, b = real.pts[i - 1], real.pts[i]
    if b[3] >= s then local k = (s - a[3]) / math.max(1, b[3] - a[3]); return a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k end
  end
  return real.pts[#real.pts][1], real.pts[#real.pts][2]
end

-- What a rounded screen cuts off at this height.
local function inset(y) local d = y < R and R - y or y > H - R and y - (H - R) or 0; return d >= R and R or R - math.sqrt(R * R - d * d) end
local function place(w) local x, y, q = 0, 0, w; while q do x, y = x + (q.p.x or 0), y + (q.p.y or 0); q = q.parent end; return x, y end
local letters = package.preload.letters and package.preload.letters()
local most = 0 -- pictures of letters at once
local function check(what)
  local count = 0
  for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and (w.p.src:find("^%d+_") or w.p.src:find("^word")) then count = count + 1 end end
  if count > most then most = count end
  ok(not M.texts():find("Error"), what .. ": " .. M.texts())
  for _, w in ipairs(M.widgets) do if M.visible(w) then
    if w.kind == "image" then ok(exists(face .. "/" .. w.p.src), what .. ": picture " .. w.p.src) end
    if w.kind == "label" and w.p.text ~= "" then
      local size, x, y = w.p.text_font, place(w)
      local tw = letters and letters.width(w.p.text, size) or trip.width(w.p.text, size) * 0.96
      local left = w.p.text_align == 2 and x + (w.p.w - tw) / 2 or w.p.text_align == 3 and x + w.p.w - tw or x
      ok(tw <= w.p.w + 1, what .. ": wider than its place: " .. w.p.text .. " " .. math.floor(tw) .. " > " .. w.p.w)
      local cut = math.max(inset(y + size * 0.25), inset(y + size))
      ok(left >= cut - 2 and left + tw <= W - cut + 2, what .. ": cut by the edge: " .. w.p.text .. " " .. math.floor(left) .. ".." .. math.floor(left + tw) .. " cut " .. math.floor(cut))
    end
  end end
end
local function tap()
  for i = #M.widgets, 1, -1 do local w = M.widgets[i]; if w.tap and M.visible(w) and w.p.w == W and w.p.h == H then w.tap(); return end end
end
local function page()
  local t = M.texts()
  if M.find("^over") then return "overview" elseif M.find("^h%d") then return "turn" elseif t:find("to climb") or t:find("to descend") then return "climb"
  elseif M.find("^iw") then return "trip" elseif M.find("^[tuvw]%d") then return "map" else return "ahead" end
end
local real_dump = M.dump
local function dump(what) real_dump(name .. "_" .. what) end

local seen, pages = {}, 0
local total = real.total
local step = math.max(20, total // 90)
for s = 0, total, step do
  local x, y = at(s)
  send(x, y); second(); second()
  for _ = 1, 6 do
    local p = page()
    if not seen[p] then seen[p] = true; pages = pages + 1 end
    check(p .. " at " .. s)
    if s >= total * 0.3 and s < total * 0.3 + step then dump(p) end
    tap()
    if page() == "map" then break end
  end
  M.now = M.now + 8
end
ok(seen.map and seen.turn and seen.ahead and seen.trip, "all pages")
ok((seen.climb or not real.heights) or not screen.narrow, "climb")
ok(screen.narrow or seen.overview, "overview")

-- The climb over the map.
local function mid_way() local x, y = at(total * 0.3); send(x, y); second(); second() end
if not screen.narrow then
  mid_way()
  for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == 58 then w.tap(); break end end
  check("climb on the map"); dump("panel"); ok(M.find("^e[ud]") or not real.heights, "the climb is there")
  for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == 58 then w.tap(); break end end
end
-- Beside the route.
mid_way()
local x, y = at(total * 0.3)
send(x + 90, y + 90); second(); second(); check("off the route on the map")
tap(); while page() ~= "map" and not M.find("^k") do tap() end
ok(M.find("^k") and M.texts():find("Off route"), "the way back: " .. M.texts()); check("off the route"); dump("off")
while page() ~= "map" or M.find("^k") do tap() end
-- Lost, ended and back again.
mid_way(); local heard = M.now
for _ = 1, 95 do second() end
ok(M.texts():find("Phone lost") and M.texts():find("place 2 min old"), "lost: " .. M.texts()); check("lost"); dump("lost"); ok(M.find("^g%d") and M.find("^cy"), "grey when lost")
mid_way(); ok(not M.texts():find("lost") and M.find("^m%d") and M.find("^cg"), "back again: " .. M.texts())
ended(); second(); second(); ok(M.texts():find("Phone GPS off"), "ended: " .. M.texts()); check("ended")
mid_way(); ok(not M.texts():find("GPS off"), "on again")
send(at(0)); second(); second()
M.subs.weatherCurrentTemperature(nil, 8 * 256); second(); second(); ok(not M.texts():find("Error"), "real weather is no place")
-- Far away.
send(real.pts[1][1] + 4500, real.pts[1][2]); second(); second(); ok(M.texts():find("Route is far") or M.texts():find("lost") , "far: " .. M.texts()); check("far")
-- The screen goes off and on.
mid_way(); pageOnPause(); ok(M.held == 0, "nothing stays open"); M.now = M.now + 400; pageOnResume(); second(); second(); second(); second()
ok(M.texts():find("Phone lost"), "an old place is not shown as new: " .. M.texts())
mid_way(); ok(M.find("^cg"), "a new one is")
-- A second without news changes nothing on the screen.
M.now = M.now - M.now % 60 + 5; mid_way()
for _ = 1, 5 do
  second()
  local calls = 0
  for _, w in ipairs(M.widgets) do for _, f in ipairs { "set", "add_flag", "clear_flag" } do local old = w[f]; w[f] = function(...) calls = calls + 1; return old(...) end end end
  second(); ok(calls <= 1, page() .. " draws " .. calls .. " times"); tap()
end
-- A device that does not let the watchface read its compass.
local function deny(p) return p:find("^/dev") end
local real_io = io.open; io.open = function(p, m) if deny(p) then return nil, "Unknown error" end; return real_io(p, m) end
open(); mid_way(); ok(M.find("^m%d"), "no compass"); check("no compass"); io.open = real_io
print(name .. ": " .. n .. " checks, " .. bad .. " failed, " .. pages .. " pages" .. (letters and ", at most " .. most .. " letters at once" or "")); os.exit(bad == 0)
