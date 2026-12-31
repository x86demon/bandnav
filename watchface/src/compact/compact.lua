-- Hike watchface for narrow bands and for watches, started by main.lua. The place comes from the GPS of the watch, see gps.lua, or from the phone, see phone.lua.
-- A tap shows the next screen: Map, Overview (wide), Next turn, Climb (narrow), Ahead, Trip, Settings (wide). On a wide screen a tap on the bottom of the map shows the climb.
local lvgl = require("lvgl")
local trail, ahead, map, trip, buzz, weather = require("trail"), require("ahead"), require("trailmap"), require("trip"), require("buzz"), require("weather")
local function optional(name) local ok, t = pcall(require, name); return ok and type(t) == "table" and t or nil end
local screen, setup = require("screen"), optional("setup") or {}
local streets, marks = optional("streets") or {}, optional("marks") or {}
local forecast = optional("forecast") -- hourly weather, stored by the app
local letters = optional("letters") -- only for a device that cannot write text
assert(type(map.tiles) == "table", "no map pictures")
local W, H, NARROW = screen.w, screen.h, screen.narrow
local M = W // 2
local TOP = NARROW and 66 or 54 -- the height of the first line
-- Of a wide screen: everything is larger on a large one. Icons are 1.15 times as large there. L and R are the edges of what stands at the left and the right,
-- ROW the middle of the row with the next turn.
local BIG = not NARROW and W > 400
local L, R, ROW = BIG and 48 or 40, BIG and 382 or 350, BIG and 92 or 88
local function k(n) return BIG and math.floor(n * 1.15 + 0.5) or n end
local function pick(a, b) if BIG then return b end return a end
local phone = require("phone").new(map.pts)
local settings = require("settings")
local set = settings.load(setup, map)
local follow = set.map == "route" -- the map turns with the route
if package and package.loaded then package.loaded.gps, package.loaded.dark = nil, nil end -- another watchface may have left its own
local own = screen.gps and require("gps").new() or nil
local night = own and require("dark")
-- On a Redmi Watch 4 some kinds of vibration never end, and only a restart stops them. This one was tried there.
local function buzz_now(kind) buzz.play(letters and "NOTIFICATION" or kind) end
if not own then set.gps = "phone" end
local gps = set.gps ~= "phone" and own or nil -- nil: only the phone knows the place
local theme = require("theme")
local SP = theme.path or "" -- set by main.lua
local BG, WHITE, MUTED, AMBER, DARK = theme.bg, theme.text, theme.muted, theme.alert, theme.soft
local CARD, UNIT, COLOUR = theme.card or DARK, theme.unit or MUTED, theme.trail
local PALE, FAINT = theme.pale or CARD, theme.faint or MUTED -- a button without a choice
local RAIN, NIGHT = COLOUR.blue, theme.gentle or DARK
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
  if letters then return letters.text(parent, x, y, w, size, colour or WHITE, align or LEFT, SP) end
  return lvgl.Label(parent, { x = x, y = y, w = w, text = "", text_color = colour or WHITE, text_font = lvgl.Font("MiSans-Regular", size), text_align = align or LEFT })
end
-- On a wide screen y is the one of the drawings. A label begins a little lower than text made of pictures.
local function words(parent, x, y, w, size, colour, align) return text(parent, x, letters and y or y + math.floor(size * 0.15 + 0.5), w, size, colour, align) end
-- Where a text begins whose digits have their middle on this line.
local function middle(line, size) return math.floor(letters and line - 0.574 * size - 1.5 or line - 0.724 * size + 0.5) end
local PIC = letters and ".rle" or ".png"
local function image(parent, x, y, name)
  if letters then return letters.image(parent, x, y, name, SP) end
  return lvgl.Image(parent, { x = x, y = y, src = SP .. name .. PIC })
end
-- Every change makes the device draw again, so put, hide and src pass on only what is new.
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
local function src(w, name)
  if letters then return letters.change(w, name, SP) end
  put(w, { src = SP .. name .. PIC })
end
local function dir16(a) return math.floor(a / 22.5 + 0.5) % 16 end
local function width(s, size) return letters and letters.width(s, size) or trip.width(s, size) end
local function cut(s, size, room) return trip.cut(s, size, room, width) end

local root = box(nil, 0, 0, W, H)
local MAP, OVER, TURN, CLIMB, AHEAD, TRIP, SET = 1, 2, 3, 4, 5, 6, 7
local pages = {}
for i = 1, 7 do pages[i] = box(root, 0, 0, W, H) end
local legs = ahead.legs(map)
local points = ahead.points(map, legs, map.points, marks)
local HILLS = #legs > 0
local pace = 1
local function eta(from, to) return math.floor(ahead.seconds(map, from, to) * pace + 0.5) end
local function clock(t) return os.date("%H:%M", t) end

-- The sign of a trail as it is painted on trees.
local PAINT = { red = "#E3000F", blue = "#0064D2", green = "#009640", yellow = "#FFD500", black = "#000000" }
local function sign(parent, x, y, w, h)
  local s = { w = w - 4, h = h - 4, box = box(parent, x, y, w, h, "#000000", 4) }
  box(s.box, 2, 2, w - 4, h - 4, "#FFFFFF", 2)
  s.paint = box(s.box, 2, 2 + (h - 4) // 3, w - 4, (h - 4) // 3, "#FFFFFF")
  return s
end
local function paint(s, colour)
  hide(s.box, not colour)
  if not colour then return end
  -- Black gets a thin white line at the sides and a taller stripe.
  local black = colour == PAINT.black
  local side, tall = black and 2 or 0, s.h // 3 + (black and 4 or 0)
  put(s.paint, { x = 2 + side, y = 2 + (s.h - tall) // 2, w = s.w - 2 * side, h = tall, bg_color = colour })
end

-- Height bars of one climb or descent. Steeper parts are brighter, parts behind you are dark.
local function graph(parent, x, base, tall, cols_n, col_w)
  local cols, steep, drawn = {}, {}, nil
  for i = 1, cols_n do cols[i] = box(parent, x + (i - 1) * col_w, base - 20, col_w - 1, 20, MUTED) end
  local here = box(parent, x, base - tall - 8, 4, tall + 8, AMBER, 2)
  return function(leg, along)
    local span, lo, hi = leg.to - leg.from, math.min(leg.h1, leg.h2), math.max(leg.h1, leg.h2)
    for i = 1, cols_n do
      local a, b = leg.from + span * (i - 1) / cols_n, leg.from + span * i / cols_n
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
    put(here, { x = x - 2 + math.floor(math.max(0, math.min(1, (along - leg.from) / span)) * cols_n * col_w) })
  end
end
-- Metres of climb or descent left, the distance to its end and the time there.
local function climb(now, r)
  local leg, h = ahead.leg(legs, r.along), trail.height(map, r.along)
  if not leg or not h then return nil end
  local up = leg.h2 > leg.h1
  return leg, up, math.max(0, math.floor((up and leg.h2 - h.now or h.now - leg.h2) + 0.5)), trail.metres(leg.to - r.along), clock(now + eta(r.along, leg.to))
end

local WHAT = { turn = "Turn", top = "Top", hut = "Hut", peak = "Peak", saddle = "Pass", viewpoint = "Viewpoint", waterfall = "Waterfall", spring = "Spring", shelter = "Shelter", finish = "Finish" }
local ICON = { top = "es", peak = "es", saddle = "es", hut = "eh", viewpoint = "ev", waterfall = "ew", spring = "ew", shelter = "et", finish = "ef" }
local WORDS = { "Straight on", "Turn left", "Turn right", "Slightly left", "Slightly right", [8] = "Turn back", [9] = "Turn back", [14] = "Finish" }
local function icon_of(p) return p.kind == "pick" and "e" .. p.icon or ICON[p.kind] end

-- 1. Map.
local BAR_Y = H - (NARROW and 88 or BIG and 64 or 58)
local MID_Y, LOW_Y = screen.mid, screen.low -- where you are; lower on the map that follows the route
local pool, shown, signs = {}, {}, {}
for i = 1, (W // map.tile + 2) * (H // map.tile + 2) do pool[i] = lvgl.Image(pages[MAP], { x = 0, y = 0, src = SP .. "k0" .. PIC }); hide(pool[i], true) end
for i = 1, math.min(6, #marks) do signs[i] = image(pages[MAP], 0, 0, "bh"); hide(signs[i], true) end
local marker = image(pages[MAP], M - 24, MID_Y - 24, "m0")
local TX, TY = NARROW and M - 86 or L - 14, NARROW and 72 or ROW - 28
local m_turn = box(pages[MAP], TX, TY, 172, NARROW and 46 or 56, BG, NARROW and 22 or 24)
local TEXT_X, TS = NARROW and 44 or 18 + k(44), pick(24, 28)
local m_turn_i = image(m_turn, NARROW and 0 or 10, NARROW and 1 or 28 - math.floor(24.5 * k(100) / 100 + 0.5), "n14")
local m_turn_l = NARROW and text(m_turn, 44, 8, 82, 24) or words(m_turn, TEXT_X, middle(28, TS), pick(100, 120), TS)
-- Beside the arrow: the sign to look for after the next manoeuvre. A narrow screen shows there the present sign until the trail changes.
local m_next = sign(m_turn, 124, NARROW and 5 or 28 - k(36) // 2, k(48), k(36))
local m_end = image(m_next.box, 0, 0, "end") -- the marks end there
-- In the same row at the right the sign of the present trail, the compass under it. Without marks the compass is in the row.
local m_sign, m_north, corner
if not NARROW then
  m_sign, m_north = sign(pages[MAP], R - k(58), ROW - k(43) // 2, k(58), k(43)), image(pages[MAP], R - k(58) // 2 - k(40) // 2, ROW - k(40) // 2, "z0")
  -- With both maps a tap on this corner turns the map. It is not inside the page: its tap must not also change the screen.
  if set.both then corner = box(root, R - k(58) - 16, TOP, W - R + k(58) + 16, ROW + k(43) // 2 + 8 + k(40) + 10 - TOP); corner:set { bg_opa = lvgl.OPA(0) } end
end
local m_bar = box(root, 0, BAR_Y, W, H - BAR_Y) -- not inside the page: on a wide screen its tap must not also change the screen
local m_icon, m_way, m_name, m_value
if NARROW then m_name, m_value = text(m_bar, 12, 8, W - 24, 22, WHITE, MID), text(m_bar, M - 60, 38, 120, 20, MUTED, MID)
else
  local mid = pick(26, 29)
  local y = middle(mid, TS)
  m_icon, m_way = image(m_bar, L - 1, mid - k(30) // 2, "ph"), image(m_bar, R - k(30), mid - k(30) // 2, "j0")
  m_name, m_value = words(m_bar, L + k(30) + 8, y, R - L - k(30) - 8, TS), words(m_bar, R - 130, y, 130, TS, WHITE, RIGHT)
end
local panel, panel_on, leg_ = nil, nil, {}
if not NARROW then
  panel = box(root, 0, BAR_Y - 114, W, 114)
  if HILLS then
    leg_.icon, leg_.rest = image(panel, L - 1, 11, "eu"), text(panel, L + k(26), 7, 110, TS)
    leg_.far, leg_.time = text(panel, M - 36, 7, 110, TS, MUTED, MID), text(panel, R - 100, 7, 100, TS, MUTED, RIGHT)
    leg_.graph = graph(panel, 36, 112, pick(62, 58), 36, (W - 72) // 36)
  else
    text(panel, 0, 40, W, 24, WHITE, MID):set { text = map.flat and (map.flat > 0 and "Flat route, " .. map.flat .. " m" or "Flat route") or "No heights in this route" }
  end
end
-- way: the arrow to a place beside the route.
local function show_row(icon, name, value, quiet, way)
  if NARROW then
    put(m_name, { text = cut(name, 22, W - 28), text_color = quiet and MUTED or WHITE })
    put(m_value, { text = value })
    return
  end
  local x, right = icon and L + k(30) + 8 or L, way and R - k(30) - 6 or R
  hide(m_icon, not icon)
  if icon then src(m_icon, icon) end
  put(m_name, { x = x, text = cut(name, TS, right - x - 10 - width(value, TS)), text_color = quiet and MUTED or WHITE })
  put(m_value, { x = right - 130, text = value })
  hide(m_way, not way)
  if way then src(m_way, "j" .. way) end
end
-- The app plans from the route where the map turns: the direction that is up, in quarters of a circle, from each distance on.
local function planned(along)
  local up = 0
  for _, p in ipairs(map.plan) do if along >= p[1] then up = p[2] else break end end
  return up
end
phone.friends = require("friends").new(setup.stamp, pages[MAP], box, text, { 26, TY + 76, W - 26 }, function() return set.vibration end)
local facing
local function map_up(along)
  if not follow then return 0 end
  local a, b = planned(along - 5), planned(along + 5) -- the place moves a little back and forth: not at once at the border
  if facing ~= a then facing = b end
  return facing
end
-- A turned map is made of the same tiles, each turned. They keep the number they have on the map with north up.
local LETTER = { [0] = "t", [90] = "u", [180] = "v", [270] = "w" }
local FULL_W, FULL_H = map.cols * map.tile, map.rows * map.tile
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
    if x >= 24 and x <= W - 24 and y >= TY + 76 and y <= BAR_Y - 24 and not (m_north and x > R - k(58) - 24 and y < ROW + 100) then
      n = n + 1
      src(signs[n], "b" .. m[3]); put(signs[n], { x = x - 25, y = y - 25 })
      hide(signs[n], false)
    end
  end
  for i = n + 1, #signs do hide(signs[i], true) end
end
local function draw_map(x, y, up, my)
  local px, py = pixels(x, y, up)
  local cols, rows = map.cols, map.rows
  if up % 180 == 90 then cols, rows = rows, cols end
  local left, top = math.floor(px - M + 0.5), math.floor(py - my + 0.5)
  local have, want, used = up == 0 and map.tiles or map.turned[up] or {}, {}, {}
  for r = math.max(0, math.floor(top / map.tile)), math.min(rows - 1, math.floor((top + H - 1) / map.tile)) do
    for c = math.max(0, math.floor(left / map.tile)), math.min(cols - 1, math.floor((left + W - 1) / map.tile)) do
      local row, col = r, c
      if up == 90 then row, col = c, map.cols - 1 - r
      elseif up == 180 then row, col = map.rows - 1 - r, map.cols - 1 - c
      elseif up == 270 then row, col = map.rows - 1 - c, r end
      local id = row * map.cols + col
      if have[id] then want[LETTER[up] .. id] = { c * map.tile - left, r * map.tile - top } end
    end
  end
  for i = 1, #pool do
    local p = shown[i] and want[shown[i]]
    if p then put(pool[i], { x = p[1], y = p[2] }); used[shown[i]] = true end
  end
  for id, p in pairs(want) do
    if not used[id] then
      for i = 1, #pool do
        if not (shown[i] and want[shown[i]]) then
          put(pool[i], { src = SP .. id .. PIC, x = p[1], y = p[2] })
          shown[i] = id
          break
        end
      end
    end
  end
  for i = 1, #pool do hide(pool[i], not (shown[i] and want[shown[i]])) end
  draw_signs(left, top, up)
  phone.friends:draw(os.time(), function(a, b) local qx, qy = pixels(a, b, up); return qx - left, qy - top end, M, my, (panel_on and BAR_Y - 114 or BAR_Y) - 26)
end

local r, pos, live, heading -- what the screens show
local note -- what is wrong, for the page Ahead
local course -- where you walked last
local draw = {}
local arrow = {} -- for pages with an arrow that turns with the compass: draws only that
local map_side = 0 -- the side of the map that is up now
draw[MAP] = function(now)
  local x, y = pos and pos[1], pos and pos[2]
  if panel then
    hide(panel, not panel_on)
    if panel_on and HILLS then
      local leg, up, rest, far, at = climb(now, r)
      if leg then
        src(leg_.icon, up and "eu" or "ed")
        put(leg_.rest, { text = rest .. " m" }); put(leg_.far, { text = far }); put(leg_.time, { text = at })
        leg_.graph(leg, r.along)
      end
    end
  end
  local up, my = map_up(r.along), follow and not panel_on and LOW_Y or MID_Y
  draw_map(x or map.pts[1][1], y or map.pts[1][2], up, my)
  hide(marker, x == nil)
  put(marker, { y = my - 24 })
  map_side = up
  arrow[MAP]()
  local action, action_in, change = trail.manoeuvre(r, map.turns)
  if r.off_route then
    change = nil
    src(m_turn_i, "r" .. dir16(r.back - up)); put(m_turn_l, { text = trail.metres(r.off), text_color = AMBER })
  else
    src(m_turn_i, "n" .. action); put(m_turn_l, { text = trail.metres(action_in), text_color = live and WHITE or MUTED })
  end
  local present = x and not r.off_route and PAINT[r.colour]
  if NARROW then paint(m_next, change and (PAINT[change] or PAINT[r.colour] or "#FFFFFF") or present)
  else
    local right = TEXT_X + width(trail.metres(r.off_route and r.off or action_in), TS) + 12
    put(m_turn, { w = change and right + k(48) + 10 or right + 2 })
    put(m_next.box, { x = right })
    paint(m_next, change and (PAINT[change] or PAINT[r.colour] or "#FFFFFF"))
    paint(m_sign, present)
    src(m_north, follow and "z" .. up or "zn"); put(m_north, { y = present and ROW + k(43) // 2 + 8 or ROW - k(40) // 2 })
  end
  hide(m_end, not change or PAINT[change] ~= nil)
  local street, arrow
  if not r.off_route then street, arrow = ahead.street(streets, map.turns, r.along) end
  local place = not r.off_route and ahead.place(points, r.along)
  local soon = x and not r.off_route and not (street and r.turn ~= 14 and r.turn_in < 60) and ahead.near(marks, r.along)
  if soon then
    local dx, dy = soon[5] - x, soon[6] - y
    local far = math.sqrt(dx * dx + dy * dy)
    if far < 15 then show_row("p" .. soon[3], soon[4], "here")
    else show_row("p" .. soon[3], soon[4], math.floor(far / 10 + 0.5) * 10 .. " m", false, dir16(math.deg(math.atan(dx, dy)) - up)) end
  elseif street then show_row(arrow and "pn" .. arrow, street, "")
  elseif place then show_row("p" .. icon_of(place):sub(2), place.name or WHAT[place.kind], trail.metres(place.at - r.along))
  else show_row(nil, "Arrive", clock(now + eta(r.along, map.total)), true) end
end
arrow[MAP] = function() src(marker, (live and "m" or "g") .. dir16(heading - map_side)) end

-- 2. Overview: the whole route in one picture and where you are. Too small to be of use on a narrow screen.
if not NARROW then
  local O = screen.over
  image(pages[OVER], O.x, O.y, "over")
  local me, words = image(pages[OVER], 0, 0, "o0"), text(pages[OVER], 60, pick(400, 460), W - 120, TS, WHITE, MID)
  draw[OVER] = function()
    local ox, oy = 0, 0
    if pos then ox, oy = (pos[1] - map.over.left) / map.over.mpp, (map.over.top - pos[2]) / map.over.mpp end
    local out = pos == nil or ox < 4 or ox > O.w - 4 or oy < 4 or oy > O.h - 4
    hide(me, out)
    if not out then
      arrow[OVER]()
      put(me, { x = math.floor(O.x + ox - 18), y = math.floor(O.y + oy - 18) })
    end
    put(words, { text = string.format("%.1f of %.1f km", r.along / 1000, map.total / 1000) })
  end
  arrow[OVER] = function() src(me, (live and "o" or "q") .. dir16(heading)) end
end

-- 3. Next turn: a large arrow, then the new way and what follows it.
do
  local p = pages[TURN]
  local S = NARROW and (H - 490) // 2 or 0
  local n_icon = image(p, NARROW and M - 64 or 53, NARROW and 80 + S or pick(94, 104), "h14")
  local n_far = NARROW and text(p, 0, 212 + S, W, 50, WHITE, MID) or words(p, pick(203, 216), pick(110, 118), pick(170, 200), pick(48, 58))
  local n_what = NARROW and text(p, 0, 272 + S, W, 22, MUTED, MID) or words(p, pick(203, 218), pick(169, 188), pick(170, 200), pick(22, 26), MUTED)
  local function follows(now, action, metres, change)
    local a = ahead.after(map, streets, r.along + metres, change)
    local colour = a and PAINT[a.colour]
    local name = a and (a.street or change and NAME[change] or colour and NAME[a.colour])
    if not a then name = "Arrive " .. clock(now + eta(r.along, map.total)) end
    local after = a and a.metres <= 300 and a
    return a, name, colour, after
  end
  if NARROW then
    local n_sign, n_for = sign(p, M - 31, 306 + S, 62, 42), text(p, 0, 358 + S, W, 22, WHITE, MID)
    local n_then = box(p, M - 74, 346 + S, 148, 50, CARD, 18)
    text(n_then, 14, 13, 56, 20, MUTED):set { text = "then" }
    local n_arrow, n_next = image(n_then, 58, 10, "pn1"), text(n_then, 92, 13, 56, 20)
    local n_left = text(p, M - 80, H - 58, 160, 20, MUTED, MID)
    draw[TURN] = function(now)
      local action, metres, change = trail.manoeuvre(r, map.turns)
      local a, name, colour, after = follows(now, action, metres, change)
      src(n_icon, "h" .. action)
      put(n_far, { text = trail.metres(metres), text_color = live and WHITE or MUTED })
      -- A street has a name, a trail its sign.
      local street = a and a.street or not a and name
      put(n_what, { text = street and cut(street, 22, W - 16) or WORDS[action], text_color = street and WHITE or MUTED })
      paint(n_sign, not street and colour)
      local low = not street and colour
      put(n_for, { y = (low and 358 or 304) + S, text = a and "for " .. trail.metres(a.metres) or "" })
      hide(n_then, not after or low)
      if after then src(n_arrow, after.action == 14 and "ef2" or "pn" .. after.action); put(n_next, { text = trail.metres(after.metres) }) end
      put(n_left, { text = trail.metres(r.left) .. " left" })
    end
  else
    -- The same card as in hike.lua.
    local x, y, CW = pick(20, 24), pick(258, 288), W - 2 * pick(20, 24)
    local TO_H, THEN_H, NX = pick(80, 92), pick(62, 72), pick(64, 72)
    local card = box(p, x, y, CW, TO_H + THEN_H, CARD, pick(24, 26))
    local n_to, n_then = box(card, 14, 6, CW - 28, TO_H - 10, CARD), box(card, 14, TO_H + 2, CW - 28, THEN_H - 10, CARD)
    local n_line = box(card, 20, TO_H - 1, CW - 40, 2, DARK)
    local n_sign = sign(n_to, pick(6, 8), pick(17, 20), k(48), k(36))
    local n_name, n_for = words(n_to, 6, 4, CW - 34, pick(26, 31)), words(n_to, 6, pick(38, 44), 200, pick(20, 23), MUTED)
    words(n_then, 6, pick(12, 17), 70, pick(22, 25), MUTED):set { text = "then" }
    local n_arrow, n_next = image(n_then, pick(64, 73), pick(13, 15), "pn1"), words(n_then, pick(104, 116), pick(11, 15), CW - pick(138, 150), TS)
    draw[TURN] = function(now)
      local action, metres, change = trail.manoeuvre(r, map.turns)
      local a, name, colour, after = follows(now, action, metres, change)
      src(n_icon, "h" .. action)
      put(n_far, { text = trail.metres(metres), text_color = live and WHITE or MUTED })
      put(n_what, { text = WORDS[action] })
      hide(n_to, not name); hide(n_then, not after); hide(n_line, not (name and after)); hide(card, not (name or after))
      if name then
        paint(n_sign, colour)
        local x, size = colour and NX + 6 or 6, pick(26, 31)
        put(n_name, { x = x, y = (a and 4 or 17) + (letters and 0 or math.floor(size * 0.15 + 0.5)), text = cut(name, size, CW - 34 - x) })
        put(n_for, { x = x, text = a and "for " .. trail.metres(a.metres) or "" })
      end
      put(card, { h = (name and TO_H or 0) + (after and THEN_H or 0) })
      if after then
        put(n_then, { y = (name and TO_H or 0) + 2 })
        src(n_arrow, after.action == 14 and "ef2" or "pn" .. after.action)
        put(n_next, { text = cut(after.next_street ~= after.street and after.next_street or after.next_colour and NAME[after.next_colour] or WORDS[after.action], TS, CW - pick(138, 150)) })
      end
    end
  end
end

-- 4. Climb, on a narrow screen a page of its own.
if NARROW and HILLS then
  local p, base = pages[CLIMB], math.floor(H * 0.68)
  local n = (W - 32) // 5
  local c_icon, c_rest, c_what = image(p, M - 78, 94, "eu"), text(p, M - 50, 81, 140, 38), text(p, 0, 128, W, 20, MUTED, MID)
  local c_graph = graph(p, (W - n * 5) // 2, base, math.floor(H * 0.27), n, 5)
  local c_far, c_time = text(p, 0, base + 16, W, 22, WHITE, MID), text(p, 0, base + 46, W, 22, MUTED, MID)
  draw[CLIMB] = function(now)
    local leg, up, rest, far, at = climb(now, r)
    if not leg then return end
    src(c_icon, up and "eu" or "ed")
    -- The number stands in the middle, together with its arrow.
    local words = rest .. " m"
    local x = M - (width(words, 38) + 28) // 2
    put(c_icon, { x = x }); put(c_rest, { x = x + 28, text = words })
    put(c_what, { text = up and "to climb" or "to descend" })
    c_graph(leg, r.along)
    put(c_far, { text = (up and "top in " or "down in ") .. far })
    put(c_time, { text = "at " .. at })
  end
end

-- 5. Ahead: you are at the bottom, the next points are above.
do
  local p, ROWS = pages[AHEAD], NARROW and 3 or 4
  local x, bottom = NARROW and 40 or pick(44, 52), NARROW and H - 96 or pick(392, 452)
  local step, C = NARROW and (bottom - TOP - 46) // 3 or pick(77, 90), k(48)
  local rows, tx = {}, NARROW and x + 34 or pick(80, 94)
  local right = NARROW and W - 10 or pick(370, 408)
  for i = 1, ROWS do rows[i] = { line = box(p, x - k(10) // 2, bottom - i * step, k(10), step, WHITE) } end
  for i = 1, ROWS do
    local y, w = bottom - i * step, rows[i]
    w.back = box(p, x - C // 2, y - C // 2, C, C, DARK, C // 2)
    w.icon, w.dot = image(w.back, 2, 2, "ef"), box(w.back, C // 4, C // 4, C // 2, C // 2, WHITE, C // 4)
    if NARROW then
      w.far, w.what, w.time = text(p, tx, y - 24, 110, 27), text(p, tx, y + 8, right - tx, 19, MUTED), text(p, tx, y + 31, 60, 19)
      w.sky, w.temp = image(p, tx + 51, y + 29, "yo"), text(p, tx + 78, y + 31, 42, 19, MUTED)
    else
      w.far, w.what = words(p, tx, y - pick(25, 31), 150, pick(27, 32)), words(p, tx, y + 6, right - tx, pick(19, 22), MUTED)
      w.time, w.temp = words(p, right - 110, y - pick(23, 28), 110, pick(24, 28), WHITE, RIGHT), words(p, right - 90, y + 6, 90, pick(20, 23), MUTED, RIGHT)
      w.sky = image(p, 0, y + pick(7, 6), "yo")
    end
  end
  local me, name = image(p, x - 24, bottom - 24, "m0"), NARROW and text(p, tx, bottom - 13, W - tx - 10, 21) or words(p, tx, bottom - pick(13, 15), 240, pick(21, 25))
  local high = not NARROW and words(p, right - pick(120, 116), bottom - pick(12, 14), 100, pick(20, 23), MUTED, RIGHT)
  draw[AHEAD] = function(now)
    local list = ahead.list(map, points, r, ROWS)
    local from, times = r.along, {}
    for i, q in ipairs(list) do times[i] = now + eta(r.along, q.at) end
    local skies = weather.changes(forecast, times)
    local function colour_after(s)
      for _, c in ipairs(map.sections) do if s + 6 < c.to then return c.colour end end
      return map.sections[#map.sections].colour
    end
    for i = 1, ROWS do
      local w, q = rows[i], list[i]
      for _, part in ipairs { "line", "back", "far", "what", "time" } do hide(w[part], not q) end
      local s, room = q and skies[i], right - tx
      hide(w.temp, not s); hide(w.sky, not (s and s.kind))
      if s then
        local t = s.temp .. "°"
        put(w.temp, { text = t })
        if s.kind then
          src(w.sky, "y" .. weather.picture(s.kind, not trip.day(times[i], map.lat0, map.lon0)))
          if not NARROW then local left = right - width(t, pick(20, 23)) - k(26) - 5; put(w.sky, { x = left }); room = left - 8 - tx end
        end
      end
      if q then
        put(w.line, { bg_color = COLOUR[colour_after(from)] })
        from = q.at
        local dot = q.kind == "colour"
        if dot then put(w.dot, { bg_color = COLOUR[q.colour] }) end
        hide(w.dot, not dot); hide(w.icon, dot)
        if q.kind == "turn" then src(w.icon, "n" .. q.action) elseif icon_of(q) then src(w.icon, icon_of(q)) end
        put(w.far, { text = trail.metres(math.max(0, q.at - r.along)), text_color = live and WHITE or MUTED })
        put(w.what, { text = cut(dot and NAME[q.colour] or q.kind == "top" and string.format("Top %d m", math.floor(q.h + 0.5)) or q.name or WHAT[q.kind], NARROW and 19 or pick(19, 22), room) })
        put(w.time, { text = clock(times[i]) })
      end
    end
    src(me, live and "m0" or "g0")
    if NARROW then put(name, { text = NAME[r.colour]:gsub(" trail", ""), text_color = COLOUR[r.colour] }); return end
    -- What is wrong stands here instead of the trail, so that it covers nothing.
    put(name, { text = note or NAME[r.colour], text_color = note and AMBER or COLOUR[r.colour] })
    local h = trail.height(map, r.along)
    put(high, { text = h and h.now .. " m" or "" })
  end
end

-- 6. Trip: arrival against daylight, then the numbers of the day.
local since, since_along, first_seen, battery
do
  local p = pages[TRIP]
  local x, y, h = NARROW and 12 or pick(20, 24), NARROW and TOP + 6 or 60, NARROW and 152 or pick(158, 180)
  box(p, x, y, W - 2 * x, h, CARD, pick(24, 26))
  local t_in, t_at, t_words, t_sky, t_temp
  local BX, BW, BY, BH = NARROW and 30 or pick(42, 46), NARROW and W - 60 or pick(306, 340), NARROW and TOP + 106 or pick(162, 176), NARROW and 12 or pick(12, 14)
  if NARROW then
    t_in, t_at = text(p, x, y + 13, W - 2 * x, 20, MUTED), text(p, x, y + 41, W - 2 * x, 46, WHITE, MID)
    t_sky, t_temp = image(p, M, y + 10, "yo"), text(p, M, y + 13, 50, 20)
    t_words = text(p, x + 2, y + 122, W - 2 * x - 4, 17, WHITE, MID)
  else
    t_in, t_at = words(p, BX, pick(68, 69), pick(240, 260), pick(24, 27)), words(p, BX - 1, pick(90, 95), 190, pick(48, 60))
    t_sky, t_temp = image(p, BX + BW - k(36), pick(68, 72), "xo"), words(p, BX + BW - 110, pick(105, 109), 110, pick(38, 43), WHITE, RIGHT)
    t_words = words(p, BX, pick(182, 199), BW, pick(24, 25))
  end
  -- The line: daylight on dark, the part behind you, rain on the lower half, and where you are now.
  box(p, BX, BY, BW, BH, NIGHT, 5)
  local t_day, t_rain = {}, {}
  for i = 1, 2 do t_day[i] = box(p, BX, BY, 10, BH, theme.day, 5) end
  local t_done = box(p, BX, BY, 6, BH, MUTED, 5)
  for i = 1, 3 do t_rain[i] = box(p, BX, BY + BH // 2, 10, BH // 2, RAIN, 3) end
  local t_now = box(p, BX, BY - 4, 6, BH + 8, WHITE, 3)
  local function spells(boxes, list)
    for i, b in ipairs(boxes) do
      hide(b, not list[i])
      if list[i] then put(b, { x = BX + list[i][1], w = list[i][2] }) end
    end
  end
  local cells, hills = {}, map.heights and #map.heights >= 2
  local function cell(icon, iw, ih, what)
    local i = #cells
    local cx, cy, size, small
    if NARROW then cx, cy, size, small = 62, TOP + 202 + math.floor(i * (H - 334) / 2.35), 28, 19
    else cx, cy, size, small = pick(64, 78) + i % 2 * pick(171, 184), (hills and pick(258, 278) or pick(270, 292)) + i // 2 * (hills and pick(65, 76) or pick(80, 88)), pick(28, 34), pick(20, 22) end
    local put_in = NARROW and text or words
    image(p, cx - pick(17, 20) - iw // 2, cy - pick(12, 9) - ih // 2, icon)
    if not NARROW then cx = cx + pick(4, 0) end
    local up, down = NARROW and size or pick(32, 32), NARROW and 7 or pick(4, 6)
    local c = { x = cx, size = size, v = put_in(p, cx, cy - up, 120, size), u = put_in(p, cx, cy - (NARROW and 20 or pick(25, 20)), 62, small, UNIT), l = put_in(p, cx, cy + down, pick(130, 146), small, MUTED) }
    put(c.l, { text = what })
    cells[#cells + 1] = c
    return c
  end
  local function show(c, value, colour)
    local number, unit = value:match("^(%S+) (.+)$")
    put(c.v, { text = number or value, text_color = colour or WHITE })
    hide(c.u, not unit)
    if unit then put(c.u, { text = unit, x = c.x + width(number, c.size) + 6 }) end
  end
  local c_done = cell("iw", k(20), k(22), "walked")
  local c_speed = not NARROW and cell("iv", k(22), k(22), "average")
  local c_up = hills and cell("eu", k(22), k(22), "climb left")
  local c_down = hills and not NARROW and cell("ed", k(22), k(22), "descent left")
  local c_high = hills and not NARROW and cell("im", k(22), k(22), "height")
  local c_battery = cell("ib", k(22), k(22), "battery")
  if NARROW and not hills then c_speed = cell("iv", 22, 22, "average") end
  draw[TRIP] = function(now)
    local rest = eta(r.along, map.total)
    local arrive, from = now + rest, first_seen or now
    local light, short, warning, to = trip.arrival(now, arrive, map.lat0, map.lon0)
    local wet = weather.wet(forecast, now, arrive)
    put(t_at, { text = clock(arrive) })
    put(t_in, { text = NARROW and "Arrive" or "Arrive in " .. trip.span(rest) })
    -- Rain is told only while the light is no problem.
    local rain = not warning and weather.words(forecast, wet, now, arrive)
    put(t_words, { text = rain or NARROW and short or light, text_color = warning and AMBER or WHITE })
    spells(t_day, trip.places(trip.light(from, to, map.lat0, map.lon0), from, to, BW, 2))
    spells(t_rain, trip.places(wet, from, to, BW, 3))
    local at = math.floor(math.max(0, math.min(1, (now - from) / math.max(1, to - from))) * BW)
    hide(t_done, at < 6); put(t_done, { w = math.max(6, at) }); put(t_now, { x = BX + math.min(BW - 6, at) })
    local temp, kind = weather.now(forecast, {}, now)
    hide(t_temp, not temp); hide(t_sky, not (temp and kind))
    if temp then put(t_temp, { text = temp .. "°" }) end
    if temp and kind then src(t_sky, (NARROW and "y" or "x") .. weather.picture(kind, not trip.day(now, map.lat0, map.lon0))) end
    if NARROW then
      -- The word, the picture and the temperature stand in the middle together.
      local a, b = width("Arrive", 20), temp and width(temp .. "°", 20) or 0
      local left = M - (a + (temp and kind and 34 or temp and 8 or 0) + b) // 2
      put(t_in, { x = left }); put(t_sky, { x = left + a + 5 }); put(t_temp, { x = left + a + (kind and 34 or 8) })
    end
    local time, far = since and now - since or 0, since and r.along - since_along or 0
    show(c_done, trail.metres(math.max(0, far))); put(c_done.l, { text = time >= 60 and "in " .. trip.span(time) or "walked" })
    if c_speed then show(c_speed, time >= 60 and far >= 50 and string.format("%.1f km/h", far / time * 3.6) or "--") end
    local h = trail.height(map, r.along)
    if h and c_up then show(c_up, h.up .. " m") end
    if h and c_down then show(c_down, h.down .. " m"); show(c_high, h.now .. " m") end
    show(c_battery, battery and string.format("%d %%", math.floor(battery + 0.5)) or "--", battery and battery <= 20 and AMBER or WHITE)
  end
end

-- 7. Settings: large buttons, because a finger in the cold is not exact. They are not inside the page: their tap must not also change the screen.
local buttons, hint = {}, nil
if not NARROW then
  -- Always three. One without a choice is pale: the map with only one map, the GPS where only the phone has one.
  local x, w, first, tall, step = pick(20, 24), pick(350, 384), pick(60, 62), pick(102, 122), pick(112, 132)
  hint = words(pages[SET], 0, pick(402, 460), W, pick(20, 23), MUTED, MID)
  put(hint, { text = "Tap here for the map" })
  for i, b in ipairs { { "map", "Map", set.both }, { "gps", "GPS", own }, { "vibration", "Vibration", true } } do
    local on = b[3] and true or false
    local o = box(root, x, first + (i - 1) * step, w, tall, on and CARD or PALE, pick(26, 28))
    local m = tall // 2
    put(words(o, pick(88, 96), m - pick(36, 38), 220, pick(20, 24), on and MUTED or FAINT), { text = b[2] })
    buttons[i] = { key = b[1], on = on, box = o, icon = image(o, pick(24, 26), m - k(44) // 2, "sa"), value = words(o, pick(88, 96), m - 7, 258, pick(28, 32), on and WHITE or FAINT) }
  end
  draw[SET] = function()
    for _, b in ipairs(buttons) do
      local look = b.on and "s" or "d"
      if b.key == "map" then src(b.icon, look .. (follow and "a" or "n")); put(b.value, { text = follow and "Follows route" or "North up" })
      elseif b.key == "gps" then src(b.icon, set.gps == "phone" and look .. "p" or "sg"); put(b.value, { text = set.gps == "screen" and "Screen on" or set.gps == "phone" and "From phone" or "Always on" })
      else src(b.icon, set.vibration and "sv" or "so"); put(b.value, { text = set.vibration and "On" or "Off" }) end
    end
  end
end

-- Off the route these pages would tell something wrong, so they show the way back.
local alarm = box(root, 0, TOP, W, H - TOP)
text(alarm, 0, 14, W, 26, AMBER, MID):set { text = "Off route" }
local alarm_i, alarm_l = image(alarm, M - 80, 62, "k0"), text(alarm, 0, 232, W, 48, WHITE, MID)
text(alarm, 0, 292, W, 20, MUTED, MID):set { text = "back to the trail" }

-- What is wrong, in one line near the bottom of the page. It is only as wide as its text.
local CW, CS = W - (NARROW and 16 or 80), NARROW and 18 or pick(20, 22)
local cap = box(root, 0, 0, CW, 28, BG, 14)
local cap_l = text(cap, 0, 1, CW, CS, AMBER, MID)
local function say(line, y, colour)
  hide(cap, not line)
  if not line then return end
  line = cut(line, CS, CW - 12)
  local w = math.min(CW, width(line, CS) + (NARROW and 12 or 24))
  put(cap, { x = (W - w) // 2, y = y, w = w })
  put(cap_l, { x = (w - CW) // 2, text = line, text_color = colour or AMBER })
end

-- Shared top line.
local head = box(root, 0, 0, W, TOP)
local HS = pick(28, 31)
local top = {}
if NARROW then top.i, top.t = image(head, M - 50, 32, "cs"), text(head, M - 20, 29, 84, 24)
else
  local mid = 33
  top.i, top.t = image(head, L, mid - k(22) // 2, "cs"), words(head, L + k(22) + pick(5, 4), middle(mid, HS), 100, HS)
  top.f, top.l = image(head, M + 60, mid - k(20) // 2, "if"), words(head, R - 120, middle(mid, HS), 120, HS, WHITE, RIGHT)
  top.b = words(head, M - 45, middle(mid, pick(20, 22)), 90, pick(20, 22), MUTED, MID)
end

local dm_ok, dataman = pcall(require, "dataman")
if dm_ok and type(dataman) == "table" then
  pcall(dataman.subscribe, "systemStatusBattery", root, function(_, v)
    battery = type(v) == "number" and (v > 100 and v / 256 or v) or nil
    if battery and (battery < 0 or battery > 100) then battery = nil end
  end)
  -- The phone sends its place as these values, see phone.lua.
  for key, name in pairs { temp = "weatherCurrentTemperature", air = "weatherCurrentAirQualityIndex", uv = "weatherCurrentUVIndex", humidity = "weatherCurrentHumidity" } do
    pcall(dataman.subscribe, name, root, function(_, v) phone:set(key, v) end)
  end
end

-- The compass of the device is better than the one of the phone, which may lie in a backpack. Not every device lets a watchface read it:
-- then the arrow shows where you walked last.
local compass, tried, turned, turned_at
-- On a Redmi Watch 4 its own Compass app must have been open once, so this tries again now and then.
local function read_compass(now)
  if turned and math.abs(now - turned_at) > 5 then turned = nil end
  if not compass then
    if tried and math.abs(now - tried) < 10 then return end
    tried, compass = now, io.open("/dev/uorb/sensor_compass0", "rb")
    if not compass then return end
  end
  local data = compass:read("*a")
  if not data or #data < 20 then return end
  local a = string.unpack("<f", data:sub(-24), 13) -- several records can come at once, the newest is the last
  if a ~= a or a < 0 or a > 360 then return end
  -- A hand is never quite still: small changes would draw the arrow again and again.
  if not turned or math.abs((a - turned + 180) % 360 - 180) >= 4 then turned = a end
  turned_at = now
end
local function close_compass() if compass then pcall(compass.close, compass) end; compass, tried, turned = nil, nil, nil end
local came -- the place from which the direction of walking is measured
local function walked_to(x, y)
  if not came then came = { x, y }; return end
  local dx, dy = x - came[1], y - came[2]
  if dx * dx + dy * dy >= 100 then course = math.deg(math.atan(dx, dy)); came = { x, y } end
end

local FAR_M, STALE_S = 2000, 5
local plan = trail.new(map):locate(map.pts[1][1], map.pts[1][2]) -- what is shown before the first place, and far from the route
local route, located, warn, settling = trail.new(map), nil, buzz.new(), buzz.settling()
local by_phone = not gps -- who told the last place
local fixed_at, searching = nil, os.time()
local design = MAP
local function way(along)
  local p, a, b = map.pts, nil, nil
  for i = 2, #p do a, b = p[i - 1], p[i]; if b[3] > along then break end end
  return math.deg(math.atan(b[1] - a[1], b[2] - a[2]))
end

-- Asks for the place, finds it on the route and vibrates. Draws nothing, so it also works in the dark. Returns the place when there is a new one.
local function follow_route(now)
  local x, y, age = phone:next(now)
  if gps then
    local lat, lon = gps:next(now)
    if lat then x, y = trail.to_xy(map, lat, lon); age, by_phone = 0, false
    elseif x and (by_phone or not live) then by_phone = true -- the phone helps out while the own GPS finds nothing
    else x, y = nil, nil end
    if not lat then settling:next(now) end
  end
  if x then
    local near = age and age <= phone.SILENT_S
    if not by_phone then near = settling:next(now, x, y) end
    pos, fixed_at = { x, y }, now - (age or phone.SILENT_S + 1)
    walked_to(x, y)
    located = route:locate(x, y, nil, turned)
    if located.off <= FAR_M then
      first_seen = first_seen or now
      if not located.off_route then
        if not since then since, since_along = now, located.along end
        pace = ahead.pace(map, since_along, located.along, now - since)
      end
      if near then
        local action, distance, change = trail.manoeuvre(located, map.turns)
        local kind = warn:next(located, action, distance, change)
        if kind and set.vibration then buzz_now(kind) end
      end
    end
  end
  return x, y
end

local function show()
  local now = os.time()
  follow_route(now)
  pcall(read_compass, now)
  r = located or plan
  live = not (by_phone and phone.ended) and fixed_at ~= nil and math.abs(now - fixed_at) <= (by_phone and phone.SILENT_S or STALE_S) -- the clock can be set back
  if gps and not live then by_phone = false end
  local seen, line, colour = pos, nil, nil
  if gps then
    local wait = now - searching
    if wait < 0 then searching, wait = now, 0 end
    if not live and (not pos or wait > 2) then line = "GPS search " .. wait .. " s" end
  elseif phone.ended then line = "Phone GPS is off"
  elseif not (pos and fixed_at) then line = "Waiting for phone"
  elseif not live and now - searching > 2 then line = "Phone lost, " .. trip.span(math.max(60, now - fixed_at)) end
  if not line then
    local who, far = phone.friends:news(now, pos)
    if who then line, colour = who .. (far and ", " .. trail.metres(far) or ""), letters and MUTED end
  end
  if r.off > FAR_M then
    local far = trail.metres(r.off)
    line = line or (NARROW and far .. " to route" or "Route is " .. far .. " away")
    r, pos = plan, nil
  end
  heading = turned or course or way(r.along)
  if live then searching = now end
  if by_phone then src(top.i, seen == nil and "cs" or live and "cg" or "cy") else src(top.i, seen == nil and "is" or live and "ig" or "iy") end
  put(top.t, { text = clock(now) })
  if top.l then
    local left = trail.metres(r.left)
    put(top.l, { text = left })
    local flag, hour = R - width(left, HS) - pick(27, 28), L + k(22) + 5 + width("00:00", HS)
    put(top.f, { x = flag })
    put(top.b, { x = (hour + flag) // 2 - 45, text = battery and string.format("%d %%", math.floor(battery + 0.5)) or "", text_color = battery and battery <= 20 and AMBER or MUTED })
  end
  for i = 1, #pages do hide(pages[i], i ~= design) end
  local lost = r.off_route and (design == TURN or design == CLIMB or design == AHEAD)
  hide(alarm, not lost)
  hide(m_bar, design ~= MAP)
  if panel then hide(panel, design ~= MAP or not panel_on) end
  if corner then hide(corner, design ~= MAP) end
  note = design == AHEAD and not NARROW and line or nil
  for _, b in ipairs(buttons) do hide(b.box, design ~= SET) end
  arrow.lost = lost and function() src(alarm_i, "k" .. dir16((r.back - heading) % 360)) end or nil
  if lost then arrow.lost(); put(alarm_l, { text = trail.metres(r.off) }) end
  if draw[design] then draw[design](now) end
  pos = seen
  if hint then hide(hint, line ~= nil) end
  -- On a wide screen the pages with a card end just above it.
  local low = NARROW and 84 or (design == TRIP or design == TURN) and 34 or 52
  say(not (NARROW and design == TRIP) and not (note and not lost) and line or nil, design ~= MAP and H - low or (panel_on and BAR_Y - 114 or BAR_Y) - 34, colour)
end
local function safe_show()
  local ok, err = pcall(show)
  if not ok then pcall(say, "Error " .. tostring(err):sub(-14), BAR_Y - 34) end
end

local function on_tap(targets, action)
  for _, o in ipairs(targets) do
    o:add_flag(lvgl.FLAG.CLICKABLE)
    o:onevent(lvgl.EVENT.SHORT_CLICKED, function() action(); safe_show() end)
  end
end
local function turn_map()
  follow, facing = not follow, nil
  set.map = follow and "route" or "north"
  settings.save(set)
end
-- The map is always there; the app can leave out the others.
local order, here = { MAP }, 1
local wanted = type(setup.screens) == "table" and setup.screens or {}
if not NARROW and wanted.overview ~= false then order[#order + 1] = OVER end
if wanted.turn ~= false then order[#order + 1] = TURN end
if NARROW and HILLS then order[#order + 1] = CLIMB end
if wanted.ahead ~= false then order[#order + 1] = AHEAD end
if wanted.trip ~= false then order[#order + 1] = TRIP end
if not NARROW and wanted.settings ~= false then order[#order + 1] = SET end
local all = { pages[1], pages[2], pages[3], pages[4], pages[5], pages[6], pages[7], alarm, head, cap }
if NARROW then all[#all + 1] = m_bar else on_tap({ m_bar, panel }, function() panel_on = not panel_on end) end
if corner then on_tap({ corner }, function() turn_map() end) end
on_tap(all, function() here = here % #order + 1; design = order[here] end)
for _, b in ipairs(buttons) do
  on_tap({ b.box }, function()
    if not b.on then return end
    if b.key == "map" then turn_map(); return
    elseif b.key == "vibration" then
      set.vibration = not set.vibration
      if set.vibration then buzz_now(buzz.TURN) end
    else
      set.gps = set.gps == "always" and "screen" or set.gps == "screen" and "phone" or "always"
      if set.gps ~= "screen" then -- the place comes from somewhere else now
        if gps then gps:close() end
        gps = set.gps == "always" and own or nil
        by_phone, fixed_at, searching = not gps, nil, os.time()
        settling:reset(); phone:again(os.time())
      end
    end
    settings.save(set)
  end)
end

local face = {}
-- While the screen is dark. The compass is closed, nothing is drawn; the messages of the magnetic sensor let the route be followed.
local sub, dark, looked, ticked
local function let_go()
  if sub then pcall(function() sub:unsubscribe() end) end
  sub = nil
end
local function sleep(now)
  if dark then return end
  dark, looked = night and night.new(now) or true, now
  close_compass()
  if gps and set.gps == "screen" then gps:close() end
  if not gps or set.gps == "screen" then let_go() end
end
local function message()
  local now = os.time()
  if not dark and ticked and now - ticked >= night.AFTER_S then sleep(now) end
  if not dark or not sub or now >= looked and now - looked < night.EVERY_S then return end
  looked = now
  local good, x, y = pcall(follow_route, now)
  live = fixed_at ~= nil and math.abs(now - fixed_at) <= STALE_S + night.EVERY_S
  if dark:enough(now, good and x, y, warn.finished or located and located.off > FAR_M, set.vibration) then
    gps:close()
    let_go()
  end
end
local function listen()
  if not own or sub then return end
  pcall(function() sub = require("topic").subscribe("sensor_mag", 0, function() pcall(message) end) end)
end
local function wake(now)
  dark = nil
  phone:wake(now)
  searching = now
  if gps then
    gps:wake(now)
    if not gps.file then settling:reset() end
  end
  listen()
end

phone:wake(os.time())
listen()
local drawn
local timer = lvgl.Timer { period = own and 200 or 1000, cb = function()
  local now = os.time()
  if dark or own and ticked and math.abs(now - ticked) >= night.AFTER_S then wake(now) end
  ticked = now
  -- Between two seconds only the arrow turns.
  if own and now == drawn then
    local turn = arrow.lost or arrow[design]
    if turn and compass then
      pcall(function() read_compass(now); if turned and heading ~= turned then heading = turned; turn() end end)
    end
    return
  end
  drawn = now
  safe_show()
  -- main.lua wants to know when the watchface has run for some seconds.
  local after = face.after
  if after then
    after.seconds = after.seconds - 1
    if after.seconds <= 0 then after.run() end
  end
end }
safe_show()
-- A Redmi Watch 4 does not always call these two.
function face.pause()
  timer:pause()
  sleep(os.time())
end
function face.resume()
  wake(os.time())
  safe_show()
  timer:resume()
end
return face
