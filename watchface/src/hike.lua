-- Hike watchface, started by main.lua. A tap shows the next screen: Map, Overview, Next turn, Ahead, Trip, Settings. Works without the phone.
-- On the map a tap on the bottom shows or hides the climb.
local lvgl = require("lvgl")
local trail, ahead, walk, map, trip = require("trail"), require("ahead"), require("walk"), require("trailmap"), require("trip")
local weather, settings, buzz = require("weather"), require("settings"), require("buzz")
local function optional(name) local ok, t = pcall(require, name); return ok and type(t) == "table" and t or nil end
local setup = optional("setup") or {} -- choices made in the app
local forecast = optional("forecast") -- hourly weather, stored by the app
local streets = optional("streets") or {} -- where each street begins and its name; "" between streets
local marks = optional("marks") or {} -- places near the route: x, y and the letter of the picture; the app has put them beside the line. More of the chosen ones: see ahead.near
assert(type(map.tiles) == "table", "no map pictures")
local set = settings.load(setup, map)
local demo_ok, demo = pcall(require, "demo") -- only in demo watchfaces
local phone = require("phone").new(map.pts) -- the place that the phone sends, when GPS is set to it
local dm_ok, dataman = pcall(require, "dataman")
local W, H = 336, 480
local theme = require("theme")
local SP = theme.path or "" -- set by main.lua
local BG, WHITE, MUTED, AMBER, DARK = theme.bg, theme.text, theme.muted, theme.alert, theme.soft
local EDGE_L, EDGE_R, TURN_ROW = 28, 308, 70 -- the top line and the row of the turn begin and end here; the middle of that row
local CARD, UNIT = theme.card or DARK, theme.unit or MUTED
local COLOUR = theme.trail
local NAME = { red = "Red trail", blue = "Blue trail", green = "Green trail", yellow = "Yellow trail", black = "Black trail", none = "No marks" }
local LEFT, MID, RIGHT = lvgl.ALIGN.TOP_LEFT, lvgl.ALIGN.TOP_MID, lvgl.ALIGN.TOP_RIGHT

local function box(parent, x, y, w, h, colour, radius)
  local o = lvgl.Object(parent, { x = x, y = y, w = w, h = h, bg_color = colour or BG, bg_opa = lvgl.OPA(100), border_width = 0, pad_all = 0, radius = radius or 0 })
  o:clear_flag(lvgl.FLAG.SCROLLABLE)
  o:add_flag(lvgl.FLAG.EVENT_BUBBLE)
  o:clear_flag(lvgl.FLAG.CLICKABLE) -- only the objects given to on_tap react
  return o
end
local function text(parent, x, y, w, size, colour, align)
  return lvgl.Label(parent, { x = x, y = y, w = w, text = "", text_color = colour or WHITE, text_font = lvgl.Font("MiSans-Regular", size), text_align = align or LEFT })
end
local function image(parent, x, y, name) return lvgl.Image(parent, { x = x, y = y, src = SP .. name .. ".png" }) end
-- Every change makes the band draw again, so put, hide and src pass on only what is new.
local kept, hidden = {}, {}
local function put(w, values)
  local old, new = kept[w], nil
  if not old then old = {}; kept[w] = old end
  for k, v in pairs(values) do if old[k] ~= v then new = new or {}; new[k] = v end end
  if not new then return end
  w:set(new)
  for k, v in pairs(new) do old[k] = v end
end
local function hide(w, yes)
  yes = yes and true or false
  if hidden[w] == yes then return end
  if yes then w:add_flag(lvgl.FLAG.HIDDEN) else w:clear_flag(lvgl.FLAG.HIDDEN) end
  hidden[w] = yes
end
local function src(w, name) put(w, { src = SP .. name .. ".png" }) end
local function dir16(a) return math.floor(a / 22.5 + 0.5) % 16 end

local root = box(nil, 0, 0, W, H)
local pages = {}
for i = 1, 6 do pages[i] = box(root, 0, 0, W, H) end
local legs = ahead.legs(map)
local points = ahead.points(map, legs, map.points, marks)
local pace = 1
local function eta(from, to) return math.floor(ahead.seconds(map, from, to) * pace + 0.5) end

-- Height bars of one climb or descent. Steeper parts are brighter, parts behind you are dark.
local COLS, COL_W = 36, 8
local function graph(parent, x, base, tall)
  local cols, steep, drawn = {}, {}, nil
  for i = 1, COLS do cols[i] = box(parent, x + (i - 1) * COL_W, base - 20, COL_W - 1, 20, MUTED) end
  local here = box(parent, x, base - tall - 8, 4, tall + 10, AMBER, 2)
  return function(leg, along)
    local span, lo, hi = leg.to - leg.from, math.min(leg.h1, leg.h2), math.max(leg.h1, leg.h2)
    for i = 1, COLS do
      local a, b = leg.from + span * (i - 1) / COLS, leg.from + span * i / COLS
      if drawn ~= leg then
        local v = trail.height(map, (a + b) / 2).now
        local h = math.max(6, math.min(tall, math.floor(10 + (v - lo) / math.max(1, hi - lo) * (tall - 10))))
        put(cols[i], { y = base - h, h = h })
        local slope = math.abs(trail.height(map, b).now - trail.height(map, a).now) / math.max(1, b - a)
        steep[i] = slope > 0.25 and theme.steep or slope > 0.12 and theme.medium or theme.gentle
      end
      put(cols[i], { bg_color = b < along and DARK or steep[i] })
    end
    drawn = leg
    put(here, { x = x - 2 + math.floor(math.max(0, math.min(1, (along - leg.from) / span)) * COLS * COL_W) })
  end
end
-- Metres of climb or descent left, the distance to its end and the time there.
local function climb(now, r)
  local leg, h = ahead.leg(legs, r.along), trail.height(map, r.along)
  if not leg or not h then return nil end
  local up = leg.h2 > leg.h1
  return leg, up, math.max(0, math.floor((up and leg.h2 - h.now or h.now - leg.h2) + 0.5)), trail.metres(leg.to - r.along), os.date("%H:%M", now + eta(r.along, leg.to))
end

-- 1. Map: the row at the bottom shows the street, else the next place on the route, else the time of arrival.
local view = box(pages[1], 0, 0, W, H)
local pool, shown = {}, {}
for i = 1, 12 do pool[i] = image(view, 0, 0, "ef"); hide(pool[i], true) end
local MX, MY, MY_AHEAD = W / 2, 236, 290 -- where you are; lower on the map that follows the route, to see more of the way ahead
local signs = {}
for i = 1, math.min(8, #marks) do signs[i] = image(view, 0, 0, "bh"); hide(signs[i], true) end
local marker = image(view, MX - 24, MY - 24, "m0")
-- The compass, or N with north up. The sign of the trail pushes it down.
local m_north = image(pages[1], EDGE_R - 49, 0, "z0")
local m_turn = box(pages[1], EDGE_L - 14, TURN_ROW - 28, 144, 56, BG, 24)
local m_turn_i, m_turn_l = image(m_turn, 10, 3, "n14"), text(m_turn, 62, 14, 100, 24)
-- The sign of the trail to follow, as painted on trees. Hidden without marks, off the route and before the first position.
local PAINT = { red = "#E3000F", blue = "#0064D2", green = "#009640", yellow = "#FFD500", black = "#000000" }
-- Black gets a thin white line at the sides, otherwise it merges with the black map, and a taller stripe.
local function stripe(obj, colour, w, h)
  local black = colour == PAINT.black
  local side, tall = black and 2 or 0, h // 3 + (black and 4 or 0)
  put(obj, { x = 2 + side, y = 2 + (h - tall) // 2, w = w - 2 * side, h = tall, bg_color = colour })
end
local m_sign = box(pages[1], EDGE_R - 58, TURN_ROW - 21, 58, 43, "#000000", 4)
box(m_sign, 2, 2, 54, 39, "#FFFFFF", 2)
local m_paint = box(m_sign, 2, 15, 54, 13, "#FFFFFF")
-- Beside the turn arrow: the sign to look for after the next manoeuvre, only when the trail changes there.
-- When the marks end, it is the sign of the present trail, crossed out.
local m_next = box(m_turn, 150, 10, 48, 36, "#000000", 4)
box(m_next, 2, 2, 44, 32, "#FFFFFF", 2)
local m_next_paint = box(m_next, 2, 13, 44, 11, "#FFFFFF")
local m_next_none = image(m_next, 0, 0, "end")
local BAR_Y = 430
local m_bar = box(root, 0, BAR_Y, W, H - BAR_Y) -- not inside the page: its tap must not also change the screen
-- Letters as large as those of the clock and the turn; a name that is too long is cut.
local ROW_L, ROW_R, ROW_SIZE = 24, 312, 24
local m_icon, m_name, m_value = image(m_bar, ROW_L, 8, "ph"), text(m_bar, ROW_L, 7, ROW_R - ROW_L, ROW_SIZE), text(m_bar, ROW_R - 120, 7, 120, ROW_SIZE, WHITE, RIGHT)
local m_way = image(m_bar, ROW_R - 30, 8, "j0")
hide(m_way, true)
-- way: the arrow to a place beside the route.
local function show_row(icon, name, value, quiet, way)
  local x = icon and ROW_L + 38 or ROW_L
  hide(m_icon, not icon)
  if icon then src(m_icon, icon) end
  local right = way and ROW_R - 38 or ROW_R
  put(m_name, { x = x, text = trip.cut(name, ROW_SIZE, right - x - 10 - trip.width(value, ROW_SIZE)), text_color = quiet and MUTED or WHITE })
  put(m_value, { x = right - 120, text = value })
  hide(m_way, not way)
  if way then src(m_way, "j" .. way) end
end
phone.friends = require("friends").new(setup.stamp, view, box, text, { 26, 122, W - 26 }, function() return set.vibration end)
-- The panel above the bar: the climb, or one line that says why there is none.
local HILLS = #legs > 0
local PANEL_H = HILLS and 116 or 56
local m_climb = box(root, 0, BAR_Y - PANEL_H, W, PANEL_H)
local m_climb_i, m_climb_l, m_climb_d, m_climb_t, m_graph
if HILLS then
  m_climb_i, m_climb_l = image(m_climb, 40, 6, "eu"), text(m_climb, 68, 2, 90, 24)
  m_climb_d, m_climb_t = text(m_climb, 150, 2, 80, 24, MUTED, RIGHT), text(m_climb, 236, 2, 72, 24, MUTED, RIGHT)
  m_graph = graph(m_climb, 24, 112, 66)
else
  text(m_climb, 0, 12, W, 24, WHITE, MID):set { text = map.flat and (map.flat > 0 and "Flat route, " .. map.flat .. " m" or "Flat route") or "No heights in this route" }
end
-- The app plans from the route where the map turns: the direction that is up, in quarters of a circle, from each distance on.
local function planned(along)
  local up = 0
  for _, p in ipairs(map.plan) do if along >= p[1] then up = p[2] else break end end
  return up
end
local facing
local function map_up(along)
  if set.map ~= "route" then return 0 end
  local a, b = planned(along - 5), planned(along + 5) -- GPS moves a little back and forth: not at once at the border
  if facing ~= a then facing = b end -- also after a sleep, when it is still the side of a place far behind
  return facing
end
-- A turned map is made of the same tiles, each turned. They keep the number they have on the map with north up.
local LETTER = { [0] = "t", [90] = "u", [180] = "v", [270] = "w" }
local FULL_W, FULL_H = map.cols * map.tile, map.rows * map.tile
-- A place in metres as pixels of the map with this side up.
local function pixels(x, y, up)
  local px, py = (x - map.left) / map.mpp, (map.top - y) / map.mpp
  if up == 90 then return py, FULL_W - px elseif up == 180 then return FULL_W - px, FULL_H - py elseif up == 270 then return FULL_H - py, px end
  return px, py
end
-- The signs stay upright. One that would be cut or covered is left out.
local function draw_signs(left, top, up)
  local n = 0
  for _, m in ipairs(#signs > 0 and marks or {}) do
    if n == #signs then break end
    local px, py = pixels(m[1], m[2], up)
    local x, y = math.floor(px - left + 0.5), math.floor(py - top + 0.5)
    if x >= 24 and x <= W - 24 and y >= 120 and y <= 406 and not (x > 225 and y < 166) then
      n = n + 1
      put(signs[n], { src = SP .. "b" .. m[3] .. ".png", x = x - 25, y = y - 25 })
      hide(signs[n], false)
    end
  end
  for i = n + 1, #signs do hide(signs[i], true) end
end
-- The pictures that fill the screen here, by name with their places. whole: none is missing.
local function view_of(x, y, up, my)
  local px, py = pixels(x, y, up)
  local cols, rows = map.cols, map.rows
  if up % 180 == 90 then cols, rows = rows, cols end
  local left, top = math.floor(px - MX + 0.5), math.floor(py - my + 0.5)
  local have = up == 0 and map.tiles or map.turned[up] or {}
  local want, whole = {}, true
  for r = math.max(0, math.floor(top / map.tile)), math.min(rows - 1, math.floor((top + H - 1) / map.tile)) do
    for c = math.max(0, math.floor(left / map.tile)), math.min(cols - 1, math.floor((left + W - 1) / map.tile)) do
      local row, col = r, c
      if up == 90 then row, col = c, map.cols - 1 - r
      elseif up == 180 then row, col = map.rows - 1 - r, map.cols - 1 - c
      elseif up == 270 then row, col = map.rows - 1 - c, r end
      local id = row * map.cols + col
      if have[id] then want[LETTER[up] .. id] = { c * map.tile - left, r * map.tile - top } else whole = false end
    end
  end
  return want, whole, left, top
end
local function draw_map(x, y, up, my)
  local want, _, left, top = view_of(x, y, up, my)
  local used = {}
  for i = 1, #pool do
    local p = shown[i] and want[shown[i]]
    if p then put(pool[i], { x = p[1], y = p[2] }); used[shown[i]] = true end
  end
  for id, p in pairs(want) do
    if not used[id] then
      for i = 1, #pool do
        if not (shown[i] and want[shown[i]]) then
          put(pool[i], { src = SP .. id .. ".png", x = p[1], y = p[2] })
          shown[i] = id
          break
        end
      end
    end
  end
  for i = 1, #pool do hide(pool[i], not (shown[i] and want[shown[i]])) end
  draw_signs(left, top, up)
  phone.friends:draw(os.time(), function(a, b) local px, py = pixels(a, b, up); return px - left, py - top end, MX, my, phone.friends.bottom)
end

-- 2. Overview: the whole route in one picture and where you are.
image(pages[2], 0, 44, "over")
local o_me = image(pages[2], 0, 0, "o0")
local o_text = text(pages[2], 0, 418, W, 24, WHITE, MID)

-- 3. Ahead: you are at the bottom, the next points are above.
local ROWS, ROW_H, ROW_Y = 4, 89, 351
local rows = {}
for i = 1, ROWS do
  local y = ROW_Y - (i - 1) * ROW_H
  rows[i] = { line = box(pages[3], 57, y - 20, 10, ROW_H, WHITE) }
end
for i = 1, ROWS do
  local y, r = ROW_Y - (i - 1) * ROW_H, rows[i]
  r.back = box(pages[3], 38, y - 44, 48, 48, DARK, 24)
  r.icon = image(r.back, 2, 2, "ef")
  r.dot = box(r.back, 12, 12, 24, 24, WHITE, 12)
  r.dist = text(pages[3], 102, y - 46, 130, 32)
  r.what = text(pages[3], 102, y - 8, 150, 20, MUTED)
  r.time = text(pages[3], 200, y - 46, 110, 28, WHITE, RIGHT)
  r.temp, r.sky = text(pages[3], 200, y - 17, 110, 28, WHITE, RIGHT), image(pages[3], 220, y - 10, "yo")
end
local a_me = image(pages[3], 38, 396, "m0")
local a_name, a_height = text(pages[3], 102, 404, 140, 24), text(pages[3], 226, 404, 84, 24, MUTED, RIGHT)

-- 4. Trip: arrival against daylight and rain, then the numbers of the day.
local draw_arrival
do
  local p = pages[4]
  box(p, 18, 44, 300, 184, CARD, 22)
  local t_in = text(p, 40, 52, 222, 24)
  local t_arrive = text(p, 40, 78, 156, 52)
  local t_temp, t_sky = text(p, 196, 92, 102, 40, WHITE, RIGHT), image(p, 262, 60, "xo")
  -- The line: daylight on dark, the part behind you, rain on the lower half, and where you are now.
  local X, LONG, Y, TALL = 40, 256, 174, 12
  box(p, X, Y, LONG, TALL, theme.gentle, 5)
  local t_day, t_rain = {}, {}
  for i = 1, 2 do t_day[i] = box(p, X, Y, 10, TALL, theme.day, 5) end
  local t_done = box(p, X, Y, 6, TALL, MUTED, 5)
  for i = 1, 3 do t_rain[i] = box(p, X, Y + TALL // 2, 10, TALL // 2, COLOUR.blue, 3) end
  local t_now = box(p, X, Y - 4, 6, TALL + 8, WHITE, 3)
  local t_flag = image(p, X, Y - 32, "ef2")
  local t_light = text(p, 40, 192, 256, 22)
  local function spells(boxes, list)
    for i, b in ipairs(boxes) do
      hide(b, not list[i])
      if list[i] then put(b, { x = X + list[i][1], w = list[i][2] }) end
    end
  end
  draw_arrival = function(now, r, first, raw)
    local left = eta(r.along, map.total)
    local arrive, from = now + left, first or now
    local light, _, warning, to = trip.arrival(now, arrive, map.lat0, map.lon0)
    local wet = weather.wet(forecast, now, arrive)
    to = math.max(to, arrive) + 1800
    local function at(t) return math.floor(math.max(0, math.min(1, (t - from) / math.max(1, to - from))) * LONG) end
    put(t_arrive, { text = os.date("%H:%M", arrive) })
    put(t_in, { text = "Arrive in " .. trip.span(left) })
    -- Rain is told only while the light is no problem.
    put(t_light, { text = not warning and weather.words(forecast, wet, now, arrive) or light, text_color = warning and AMBER or WHITE })
    spells(t_day, trip.places(trip.light(from, to, map.lat0, map.lon0), from, to, LONG, 2))
    spells(t_rain, trip.places(wet, from, to, LONG, 3))
    hide(t_done, at(now) < 6)
    put(t_done, { w = math.max(6, at(now)) }); put(t_now, { x = X + math.min(LONG - 6, at(now)) }); put(t_flag, { x = X + at(arrive) - 12 })
    local temp, kind = weather.now(forecast, raw, now)
    hide(t_temp, not temp); hide(t_sky, not (temp and kind))
    if temp then put(t_temp, { text = temp .. "°" }) end
    if temp and kind then src(t_sky, "x" .. weather.picture(kind, not trip.day(now, map.lat0, map.lon0))) end
  end
end
-- The rows begin at the same place on every route.
local hills = map.heights and #map.heights >= 2
local ROWS_Y, ROW_STEP, SIZE = 240, 66, 30
local tiles = {}
local function tile(col, row, name, what)
  local x = col == 1 and 40 or 182
  local t = { row = row, x = x + 30, i = image(pages[4], x, 0, name), v = text(pages[4], x + 30, 0, 112, SIZE), u = text(pages[4], x + 30, 0, 70, 19, UNIT), l = text(pages[4], x + 30, 0, 118, 18, MUTED) }
  put(t.l, { text = what })
  tiles[#tiles + 1] = t
  return t
end
-- The unit stands small beside the number.
local function show_tile(t, value, colour)
  local number, unit = value:match("^(%S+) (.+)$")
  put(t.v, { text = number or value, text_color = colour or WHITE })
  hide(t.u, not unit)
  if unit then put(t.u, { text = unit, x = t.x + trip.width(number, SIZE) + 5 }) end
end
local t_walked, t_speed = tile(1, 1, "iw", ""), tile(2, 1, "iv", "average")
local t_up, t_down, t_height, t_battery
if hills then
  t_up, t_down = tile(1, 2, "eu", "climb left"), tile(2, 2, "ed", "descent left")
  t_height, t_battery = tile(1, 3, "im", "height"), tile(2, 3, "ib", "battery")
else
  t_battery = tile(1, 2, "ib", "battery")
  if map.flat then show_tile(tile(2, 2, "im", map.flat > 0 and "within " .. map.flat .. " m" or "all the way"), "Flat")
  else text(pages[4], 40, ROWS_Y + 2 * ROW_STEP + 9, 256, 20, MUTED):set { text = "No heights in this route" } end
end
-- While GPS sleeps with the screen, the distance walked is not known: its row is left out.
local function place_tiles()
  local few = set.gps ~= "always"
  for _, t in ipairs(tiles) do
    local y = ROWS_Y + (t.row - (few and 2 or 1)) * ROW_STEP
    for _, k in ipairs { "i", "v", "l" } do hide(t[k], few and t.row == 1) end
    if few and t.row == 1 then hide(t.u, true) else
      put(t.i, { y = y + 9 }); put(t.v, { y = y }); put(t.u, { y = y + 12 }); put(t.l, { y = y + 38 })
    end
  end
end

-- 5. Settings: large buttons, because a finger in the cold is not exact. They are not inside the page: their tap must not also change the screen.
text(pages[5], 0, 422, W, 20, MUTED, MID):set { text = "Tap here for the map" }
local buttons = {}
-- Always three. With only one map there is nothing to choose, so that button is pale.
for i, b in ipairs { { "map", "Map", set.both }, { "gps", "GPS", true }, { "vibration", "Vibration", true } } do
  local tall, on = 115, b[3] and true or false
  local o = box(root, 18, 48 + (i - 1) * (tall + 10), 300, tall, on and CARD or theme.pale, 26)
  text(o, 82, tall // 2 - 36, 208, 21, on and MUTED or theme.faint):set { text = b[2] }
  buttons[i] = { key = b[1], on = on, box = o, icon = image(o, 20, tall // 2 - 22, "sa"), value = text(o, 82, tall // 2 - 6, 212, 28, on and WHITE or theme.faint) }
end

-- 6. Next turn, shown after the Overview: a large arrow, then the new way and what follows it.
local draw_turn
do
  local TURN = { "Straight on", "Turn left", "Turn right", "Slightly left", "Slightly right", [8] = "Turn back", [9] = "Turn back", [14] = "Finish" }
  local n_icon, n_dist, n_what = image(pages[6], 28, 78, "h14"), text(pages[6], 166, 88, 164, 46), text(pages[6], 166, 148, 164, 22, MUTED)
  local TO_H, THEN_H = 80, 62 -- the two rows of the card
  local n_card = box(pages[6], 18, 244, 300, TO_H + THEN_H, CARD, 22)
  local n_to, n_then = box(n_card, 14, 6, 272, TO_H - 10, CARD), box(n_card, 14, TO_H + 4, 272, THEN_H - 10, CARD)
  local n_line = box(n_card, 20, TO_H - 1, 260, 2, DARK)
  local n_sign = box(n_to, 6, 17, 48, 36, "#000000", 4)
  box(n_sign, 2, 2, 44, 32, "#FFFFFF", 2)
  local n_paint = box(n_sign, 2, 13, 44, 11, "#FFFFFF")
  local n_name, n_for = text(n_to, 6, 4, 260, 26), text(n_to, 6, 38, 200, 20, MUTED)
  text(n_then, 6, 10, 60, 22, MUTED):set { text = "then" }
  local n_arrow, n_next = image(n_then, 62, 11, "pn1"), text(n_then, 100, 9, 166, 24)
  local THEN_M = 300 -- what comes later than this is not worth remembering
  draw_turn = function(r, now, live)
    local action, metres, change = trail.manoeuvre(r, map.turns)
    src(n_icon, "h" .. action)
    put(n_dist, { text = trail.metres(metres), text_color = live and WHITE or MUTED })
    put(n_what, { text = TURN[action] })
    local a = ahead.after(map, streets, r.along + metres, change)
    local paint = a and PAINT[a.colour]
    local name = a and (a.street or change and NAME[change] or paint and NAME[a.colour])
    if not a then name = "Arrive " .. os.date("%H:%M", now + eta(r.along, map.total)) end
    hide(n_to, not name)
    if name then
      hide(n_sign, not paint)
      if paint then stripe(n_paint, paint, 44, 32) end
      local x = paint and 66 or 6
      put(n_name, { x = x, y = a and 4 or 17, text = trip.cut(name, 26, 266 - x) })
      put(n_for, { x = x, text = a and "for " .. trail.metres(a.metres) or "" })
    end
    local soon = a and a.metres <= THEN_M
    hide(n_then, not soon); hide(n_line, not (soon and name)); hide(n_card, not (soon or name))
    put(n_card, { h = (name and TO_H or 0) + (soon and THEN_H or 0) })
    if soon then
      put(n_then, { y = (name and TO_H or 0) + 4 })
      src(n_arrow, a.action == 14 and "ef2" or "pn" .. a.action)
      put(n_next, { text = trip.cut(a.next_street ~= a.street and a.next_street or a.next_colour and NAME[a.next_colour] or TURN[a.action], 24, 166) })
    end
  end
end

-- Off the route the next points mean nothing, so Ahead and Next turn show the way back instead.
local alarm = box(root, 0, 40, W, 440)
text(alarm, 0, 14, W, 32, AMBER, MID):set { text = "Off the route" }
local alarm_i, alarm_l = image(alarm, 88, 80, "k0"), text(alarm, 0, 260, W, 52, WHITE, MID)
text(alarm, 0, 332, W, 24, MUTED, MID):set { text = "back to the trail" }

-- Shared top line.
local head = box(root, 0, 0, W, 40)
local power_l = text(head, 120, 8, 80, 20, MUTED, MID)
local gps_i, time_l, left_i, left_l = image(head, EDGE_L, 9, "ig"), text(head, EDGE_L + 27, 6, 90, 24), image(head, 186, 10, "if"), text(head, EDGE_R - 100, 6, 100, 24, WHITE, RIGHT)
-- With both maps a tap on the compass or the sign turns the map. Not inside the page: its tap must not also change the screen.
local corner = set.both and box(root, EDGE_R - 74, 40, W - EDGE_R + 74, 109)
if corner then corner:set { bg_opa = lvgl.OPA(0) } end

local cap = box(root, 58, 42, 220, 28, BG, 14)
local cap_l = text(cap, 0, 1, 220, 18, AMBER, MID)

local WHAT = { turn = "Turn", top = "Top", hut = "Hut", peak = "Peak", saddle = "Pass", viewpoint = "Viewpoint", waterfall = "Waterfall", spring = "Spring", shelter = "Shelter", finish = "Finish" }
local ICON = { top = "es", peak = "es", saddle = "es", hut = "eh", viewpoint = "ev", waterfall = "ew", spring = "ew", shelter = "et", finish = "ef" }
local function icon_of(p) return p.kind == "pick" and "e" .. p.icon or ICON[p.kind] end
local STALE_S, FAR_M = 5, 2000
local TURN_M, HERE_M = 60, 15 -- before a turn the street is more important; at the place itself GPS is not exact enough for an arrow
local design, started, scene_n = 1, os.time(), 0
local searching = started -- since when GPS looks for a position
local panel_on, battery, steps, sky = false, nil, nil, {}
if dm_ok and type(dataman) == "table" then
  pcall(dataman.subscribe, "systemStatusBattery", root, function(_, v)
    battery = type(v) == "number" and (v > 100 and v / 256 or v) or nil
    if battery and (battery < 0 or battery > 100) then battery = nil end
  end)
  -- The band calls these when a value changes, so nothing is asked for. Raw values are times 256.
  for key, name in pairs { temp = "weatherCurrentTemperature", sky = "weatherCurrentWeather" } do
    pcall(dataman.subscribe, name, root, function(_, v)
      sky[key] = type(v) == "number" and v / 256 or nil
      if os.time() - started > 3 then sky.at = os.time() end -- a phone sent it just now; the first call only tells the old value
      if key == "temp" then phone:set(key, v) end
    end)
  end
  -- The phone sends its place as these values, see phone.lua.
  for key, name in pairs { air = "weatherCurrentAirQualityIndex", uv = "weatherCurrentUVIndex", humidity = "weatherCurrentHumidity" } do
    pcall(dataman.subscribe, name, root, function(_, v) phone:set(key, v) end)
  end
  -- Raw step values are the count times 256.
  if not demo_ok then pcall(dataman.subscribe, "healthStepCount", root, function(_, v) steps = type(v) == "number" and v / 256 or nil end) end
end

-- GPS stays open while the screen is off, unless the settings say otherwise: a new search takes about 26 s. The compass closes, because nobody looks.
local gps, compass, read_gps
do
local gps_raw
function read_gps()
  gps = gps or io.open("/dev/uorb/sensor_gps0", "rb")
  local data = gps and gps:read("*a")
  if not data or #data < 28 or data == gps_raw then return nil end
  gps_raw = data
  local lat, lon = string.unpack("<ff", data, 17)
  if lat ~= lat or lon ~= lon or (lat == 0 and lon == 0) or math.abs(lat) > 90 or math.abs(lon) > 180 then return nil end
  return lat, lon
end
end
local heading, compass_on = 0, false
local function read_compass()
  compass = compass or io.open("/dev/uorb/sensor_compass0", "rb")
  local data = compass and compass:read("*a")
  if not data or #data < 20 then return end
  local a = string.unpack("<f", data, 13)
  if a == a and a >= 0 and a <= 360 then heading, compass_on = a, true end
end
-- keep: GPS goes on. Until the compass answers again, the arrow stays as it was, and the direction does not count for a turn.
local function close_sensors(keep)
  if gps and not keep then pcall(gps.close, gps); gps = nil end
  if compass then pcall(compass.close, compass) end
  compass, compass_on = nil, false
end

-- Before the first position, and far from the route, the screens show the plan from the start.
local plan = trail.new(map):locate(map.pts[1][1], map.pts[1][2])
local route, r, walked, warn, settling = trail.new(map), plan, walk.new(), buzz.new(), buzz.settling()
local pos, fixed_at, first_fix, first_along, along_at, counted -- counted: since when the distance walked is measured
local located -- the last answer of the route; r is what the screens show
local steady = false -- the position has settled after a search

local shown_up -- the side of the map that is up on the screen
local draw = {}
draw[1] = function(now, live, x, y)
  if panel_on and HILLS then
    local leg, up, rest, dist, at = climb(now, r)
    if leg then
      src(m_climb_i, up and "eu" or "ed")
      put(m_climb_l, { text = rest .. " m" }); put(m_climb_d, { text = dist }); put(m_climb_t, { text = at })
      m_graph(leg, r.along)
    end
  end
  local up, my = map_up(r.along), set.map == "route" and not panel_on and MY_AHEAD or MY
  -- While the position still jumps, the side stays as long as its pictures fill the screen.
  if x and not steady and not demo_ok and shown_up and shown_up ~= up and set.map == "route" and select(2, view_of(x, y, shown_up, my)) then up, facing = shown_up, shown_up end
  shown_up = x and up or nil
  phone.friends.bottom = panel_on and BAR_Y - PANEL_H - 22 or 380
  draw_map(x or map.pts[1][1], y or map.pts[1][2], up, my)
  hide(marker, x == nil)
  put(marker, { y = my - 24 })
  local action, action_in, change = trail.manoeuvre(r, map.turns)
  if r.off_route then change = nil end
  local far = trail.metres(r.off_route and r.off or action_in)
  local right = 62 + trip.width(far, 24) + 12
  put(m_turn, { w = change and right + 58 or right + 2 }); put(m_next, { x = right })
  hide(m_next, not change)
  if change then
    hide(m_next_none, PAINT[change] ~= nil)
    stripe(m_next_paint, PAINT[change] or PAINT[r.colour] or "#FFFFFF", 44, 32)
  end
  src(marker, (live and "m" or "g") .. dir16(heading - up))
  if r.off_route then
    src(m_turn_i, "r" .. dir16(r.back - up)); put(m_turn_l, { text = far, text_color = AMBER })
  else
    src(m_turn_i, "n" .. action); put(m_turn_l, { text = far, text_color = live and WHITE or MUTED })
  end
  local paint = x and not r.off_route and PAINT[r.colour]
  hide(m_sign, not paint)
  if paint then stripe(m_paint, paint, 54, 39) end
  src(m_north, set.map == "route" and "z" .. up or "zn"); put(m_north, { y = paint and TURN_ROW + 30 or TURN_ROW - 20 })
  local street, arrow
  if not r.off_route then street, arrow = ahead.street(streets, map.turns, r.along) end
  local place = not r.off_route and ahead.place(points, r.along)
  local soon = x and not r.off_route and not (street and r.turn ~= 14 and r.turn_in < TURN_M) and ahead.near(marks, r.along)
  if soon then
    local dx, dy = soon[5] - x, soon[6] - y
    local far = math.sqrt(dx * dx + dy * dy)
    if far < HERE_M then show_row("p" .. soon[3], soon[4], "here")
    else show_row("p" .. soon[3], soon[4], math.floor(far / 10 + 0.5) * 10 .. " m", false, dir16(math.deg(math.atan(dx, dy)) - up)) end
  elseif street then show_row(arrow and "pn" .. arrow, street, "")
  elseif place then show_row("p" .. icon_of(place):sub(2), place.name or WHAT[place.kind], trail.metres(place.at - r.along))
  else show_row(nil, "Arrive", os.date("%H:%M", now + eta(r.along, map.total)), true) end
end
draw[2] = function(now, live, x, y)
  local ox, oy = 0, 0
  if x then ox, oy = (x - map.over.left) / map.over.mpp, 44 + (map.over.top - y) / map.over.mpp end
  local out = x == nil or ox < 8 or ox > W - 8 or oy < 50 or oy > 408
  hide(o_me, out)
  if not out then
    src(o_me, (live and "o" or "q") .. dir16(heading))
    put(o_me, { x = math.floor(ox - 18), y = math.floor(oy - 18) })
  end
  put(o_text, { text = r.off_route and "Off the route " .. trail.metres(r.off) or string.format("%.1f of %.1f km", r.along / 1000, map.total / 1000),
    text_color = r.off_route and AMBER or WHITE })
end
draw[3] = function(now, live)
  local list = ahead.list(map, points, r, ROWS)
  -- Each part of the line has the colour of the trail just after the point below it.
  local from, times = r.along, {}
  for i, p in ipairs(list) do times[i] = now + eta(r.along, p.at) end
  local skies = weather.changes(forecast, times)
  local function colour_after(s)
    for _, c in ipairs(map.sections) do if s + 6 < c.to then return c.colour end end
    return map.sections[#map.sections].colour
  end
  for i = 1, ROWS do
    local w, p = rows[i], list[i]
    for k, o in pairs(w) do if p == nil or k ~= "dot" and k ~= "icon" and k ~= "temp" and k ~= "sky" then hide(o, p == nil) end end
    if p then
      put(w.line, { bg_color = COLOUR[colour_after(from)] })
      from = p.at
      if p.kind == "colour" then put(w.dot, { bg_color = COLOUR[p.colour] }) end
      hide(w.dot, p.kind ~= "colour"); hide(w.icon, p.kind == "colour")
      if p.kind == "turn" then src(w.icon, "n" .. p.action) elseif icon_of(p) then src(w.icon, icon_of(p)) end
      put(w.dist, { text = trail.metres(math.max(0, p.at - r.along)), text_color = live and WHITE or MUTED })
      local s, room = skies[i], 208
      hide(w.temp, not s); hide(w.sky, not (s and s.kind))
      if s then
        local t = s.temp .. "°"
        local left = 310 - trip.width(t, 28) - 4 - 26
        put(w.temp, { text = t })
        if s.kind then put(w.sky, { x = left }); src(w.sky, "y" .. weather.picture(s.kind, not trip.day(times[i], map.lat0, map.lon0))) end
        room = left - 8 - 102
      end
      local what = p.kind == "colour" and NAME[p.colour] or p.kind == "top" and string.format("Top %d m", math.floor(p.h + 0.5)) or p.name or WHAT[p.kind]
      put(w.what, { w = room, text = trip.cut(what, 20, room) })
      put(w.time, { text = os.date("%H:%M", times[i]) })
    end
  end
  src(a_me, live and "m0" or "g0")
  put(a_name, { text = NAME[r.colour], text_color = COLOUR[r.colour] })
  local h = trail.height(map, r.along)
  put(a_height, { text = h and h.now .. " m" or "" })
end
draw[4] = function(now, live)
  local h = trail.height(map, r.along)
  draw_arrival(now, r, first_fix, phone:sends() and {} or sky)
  local time = counted and now - counted or 0
  place_tiles()
  if set.gps == "always" then
    show_tile(t_walked, trail.metres(walked.metres)); put(t_walked.l, { text = time >= 60 and "in " .. trip.span(time) or "walked" })
    show_tile(t_speed, time >= 60 and walked.metres >= 50 and string.format("%.1f km/h", walked.metres / time * 3.6) or "--")
  end
  if h then show_tile(t_up, h.up .. " m"); show_tile(t_down, h.down .. " m"); show_tile(t_height, h.now .. " m") end
  show_tile(t_battery, battery and string.format("%d %%", math.floor(battery + 0.5)) or "--", battery and battery <= 20 and AMBER or WHITE)
end
draw[5] = function()
  for _, b in ipairs(buttons) do
    if b.key == "map" then src(b.icon, (b.on and "s" or "d") .. (set.map == "route" and "a" or "n")); put(b.value, { text = set.map == "route" and "Follows route" or "North up" })
    elseif b.key == "gps" then src(b.icon, set.gps == "phone" and "sp" or "sg"); put(b.value, { text = set.gps == "screen" and "Screen on only" or set.gps == "phone" and "From phone" or "Always on" })
    else src(b.icon, set.vibration and "sv" or "so"); put(b.value, { text = set.vibration and "On" or "Off" }) end
  end
end

draw[6] = function(now, live) draw_turn(r, now, live) end

local function show()
  local now, caption = os.time(), nil
  local live = false
  if demo_ok then
    local scene, n, t, x, y, angle = demo.at(map, now - started)
    if n ~= scene_n then scene_n = n; route = trail.new(map); route.along = scene.from end
    if x then heading, pos, live = angle, { x, y }, true; r = route:locate(x, y) end
    -- The clock jumps with the demo; walked and planned time agree.
    first_fix, counted = started, started; now = started + ahead.seconds(map, 0, r.along); walked.metres = r.along
    caption = t < 3 and "Demo: " .. scene.name or nil
  else
    local by_phone = set.gps == "phone"
    local px, py, age
    if by_phone then px, py, age = phone:next(now)
    else
      local lat, lon = read_gps()
      if lat then px, py = trail.to_xy(map, lat, lon); age = 0 end
      phone:next(now) -- only for friends who are out of reach
    end
    read_compass()
    r = located or plan
    if not by_phone and not px then steady = settling:next(now) end
    if px then
      pos = { px, py }
      if age then fixed_at = now - age end
      if age and age <= phone.SILENT_S then searching = nil end
      -- The phone has settled long ago.
      if by_phone then steady = age ~= nil and age <= phone.SILENT_S else steady = settling:next(now, px, py) end
      located = route:locate(pos[1], pos[2], steps, compass_on and heading or nil)
      r = located
      -- Start and finish were mixed up: what was measured from the wrong place does not count.
      if r.switched then first_along = nil; if walked.last then walked.last.along = nil end end
      if r.off <= FAR_M then
        first_fix = first_fix or now
        if not r.off_route then
          if not first_along then first_along, along_at = r.along, now end -- the way to the route is not part of the plan
          pace = ahead.pace(map, first_along, r.along, now - along_at)
        end
        if set.gps == "always" then counted = counted or now; walked:add(now, pos[1], pos[2], not r.off_route and r.along or nil, steps) end
        if steady then
          local action, distance, change = trail.manoeuvre(r, map.turns)
          local kind = warn:next(r, action, distance, change)
          if kind and set.vibration then buzz.play(kind) end
        end
      end
    end
    live = fixed_at ~= nil and math.abs(now - fixed_at) <= (by_phone and phone.SILENT_S or STALE_S) -- the clock can be set back
    if by_phone then
      if phone.ended then live = false; caption = "Phone: broadcast is off"
      elseif not live and searching and now >= searching then
        local wait = now - searching
        local gone = fixed_at and now - fixed_at > phone.SILENT_S and wait > 2
        caption = not gone and wait <= phone.SILENT_S and "Waiting for the phone" or fixed_at and "Phone lost, last " .. os.date("%H:%M", fixed_at) or "No place from the phone"
      elseif not live then searching = now - phone.SILENT_S - 1 end
    elseif searching and not live and now >= searching then caption = "GPS search " .. now - searching .. " s" end
  end
  local x, y = pos and pos[1], pos and pos[2]
  do
    local who, far = phone.friends:news(now, pos)
    if who then caption = who .. (far and ", " .. trail.metres(far) or "") end
  end
  if r.off > FAR_M then caption = "Route is " .. trail.metres(r.off) .. " away"; r, x, y = plan, nil, nil end
  if set.gps == "phone" and not demo_ok then src(gps_i, pos == nil and "cs" or live and "cg" or "cy")
  else src(gps_i, pos == nil and "is" or live and "ig" or "iy") end
  put(time_l, { text = os.date("%H:%M", now) })
  do
    local left = trail.metres(r.left)
    local flag = EDGE_R - trip.width(left, 24) - 24
    put(left_l, { text = left }); put(left_i, { x = flag })
    put(power_l, { x = (EDGE_L + 27 + 66 + flag) // 2 - 40, text = battery and string.format("%d %%", math.floor(battery + 0.5)) or "", text_color = battery and battery <= 20 and AMBER or MUTED })
  end
  for i = 1, #pages do hide(pages[i], i ~= design) end
  for _, b in ipairs(buttons) do hide(b.box, design ~= 5) end
  local lost = r.off_route and (design == 3 or design == 6)
  hide(alarm, not lost)
  if corner then hide(corner, design ~= 1) end
  hide(m_bar, design ~= 1); hide(m_climb, design ~= 1 or not panel_on)
  if lost then src(alarm_i, "k" .. dir16((r.back - heading) % 360)); put(alarm_l, { text = trail.metres(r.off) }) end
  draw[design](now, live or pos == nil, x, y)
  if design == 4 and r.off_route then caption = "Off the route " .. trail.metres(r.off) end
  if design == 5 then caption = nil end
  hide(cap, not caption)
  if caption then put(cap_l, { text = caption }); put(cap, { y = design ~= 1 and 448 or panel_on and 398 - PANEL_H or 398 }) end
end
local function safe_show()
  local ok, err = pcall(show)
  if not ok then pcall(function() hide(cap, false); put(cap_l, { text = "Error " .. tostring(err):sub(-26) }) end) end
end

local function on_tap(targets, action)
  for _, o in ipairs(targets) do
    o:add_flag(lvgl.FLAG.CLICKABLE)
    o:onevent(lvgl.EVENT.SHORT_CLICKED, function() action(); safe_show() end)
  end
end
-- The map is always there; the app can leave out the others.
local order, here = { 1 }, 1
for _, s in ipairs { { "overview", 2 }, { "turn", 6 }, { "ahead", 3 }, { "trip", 4 }, { "settings", 5 } } do
  if not (type(setup.screens) == "table" and setup.screens[s[1]] == false) then order[#order + 1] = s[2] end
end
on_tap({ pages[1], pages[2], pages[3], pages[4], pages[5], pages[6], alarm, head }, function() here = here % #order + 1; design = order[here] end)
local function turn_map()
  set.map, facing = set.map == "route" and "north" or "route", nil
  settings.save(set)
end
if corner then on_tap({ corner }, turn_map) end
for _, b in ipairs(buttons) do
  if b.on then on_tap({ b.box }, function()
    if b.key == "map" then turn_map()
    elseif b.key == "gps" then
      set.gps = set.gps == "always" and "screen" or set.gps == "screen" and "phone" or "always"
      if set.gps ~= "screen" then -- the place comes from somewhere else now
        close_sensors() -- the ones still needed open again at once
        fixed_at, searching, steady = nil, os.time(), false
        settling:reset(); phone:again(os.time())
      end
      walked, counted = walk.new(), nil -- not measured all the time, so it begins again
    else
      set.vibration = not set.vibration
      if set.vibration then buzz.play(buzz.TURN) end
    end
    settings.save(set)
  end) end
end
on_tap({ m_bar, m_climb }, function() panel_on = not panel_on end)

local face = {}
phone:wake(os.time())
local timer = lvgl.Timer { period = 1000, cb = function()
  safe_show()
  -- main.lua wants to know when the watchface has run for some seconds.
  local after = face.after
  if after then
    after.seconds = after.seconds - 1
    if after.seconds <= 0 then after.run() end
  end
end }
safe_show()
function face.pause()
  timer:pause()
  close_sensors(set.gps == "always")
end
function face.resume()
  phone:wake(os.time())
  if set.gps == "phone" then searching = os.time(); steady = false
  elseif set.gps == "screen" and not gps then searching = os.time(); settling:reset(); steady = false end
  safe_show()
  timer:resume()
end
return face
