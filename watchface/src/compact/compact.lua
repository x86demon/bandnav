-- Hike watchface for narrow bands and for watches, started by main.lua. The place comes from the phone, see phone.lua.
-- A tap shows the next screen: Map, Overview (wide), Next turn, Climb (narrow), Ahead, Trip. On a wide screen a tap on the bottom of the map shows the climb.
local lvgl = require("lvgl")
local trail, ahead, map, trip, buzz = require("trail"), require("ahead"), require("trailmap"), require("trip"), require("buzz")
local function optional(name) local ok, t = pcall(require, name); return ok and type(t) == "table" and t or nil end
local screen, setup = require("screen"), optional("setup") or {}
local streets, marks = optional("streets") or {}, optional("marks") or {}
local letters = optional("letters") -- only for a device that cannot write text
assert(type(map.tiles) == "table", "no map pictures")
local W, H, NARROW = screen.w, screen.h, screen.narrow
local M = W // 2
local TOP = NARROW and 66 or 54 -- the height of the first line
local follow = setup.map ~= "north" and type(map.plan) == "table" and #map.plan > 0 and type(map.turned) == "table"
local phone = require("phone").new(map.pts)
local theme = require("theme")
local SP = theme.path or "" -- set by main.lua
local BG, WHITE, MUTED, AMBER, DARK = theme.bg, theme.text, theme.muted, theme.alert, theme.soft
local CARD, UNIT, COLOUR = theme.card or DARK, theme.unit or MUTED, theme.trail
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
local PIC = letters and ".rle" or ".png"
local function image(parent, x, y, name) return lvgl.Image(parent, { x = x, y = y, src = SP .. name .. PIC }) end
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
local function src(w, name) put(w, { src = SP .. name .. PIC }) end
local function dir16(a) return math.floor(a / 22.5 + 0.5) % 16 end
local function width(s, size) return letters and letters.width(s, size) or trip.width(s, size) end
local function cut(s, size, room) return trip.cut(s, size, room, width) end

local root = box(nil, 0, 0, W, H)
local MAP, OVER, TURN, CLIMB, AHEAD, TRIP = 1, 2, 3, 4, 5, 6
local pages = {}
for i = 1, 6 do pages[i] = box(root, 0, 0, W, H) end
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
local BAR_Y = H - (NARROW and 88 or 58)
local MID_Y, LOW_Y = screen.mid, screen.low -- where you are; lower on the map that follows the route
local pool, shown, signs = {}, {}, {}
for i = 1, (W // map.tile + 2) * (H // map.tile + 2) do pool[i] = image(pages[MAP], 0, 0, "ef"); hide(pool[i], true) end
for i = 1, math.min(6, #marks) do signs[i] = image(pages[MAP], 0, 0, "bh"); hide(signs[i], true) end
local marker = image(pages[MAP], M - 24, MID_Y - 24, "m0")
local TX, TY, TW = NARROW and M - 86 or 24, NARROW and 72 or 60, NARROW and 172 or 142
local m_turn = box(pages[MAP], TX, TY, TW, NARROW and 46 or 52, BG, 22)
local m_turn_i, m_turn_l = image(m_turn, NARROW and 0 or 6, NARROW and 1 or 4, "n14"), text(m_turn, NARROW and 44 or 54, NARROW and 8 or 11, 82, 24)
-- Beside the arrow: the sign to look for after the next manoeuvre. A narrow screen shows there the present sign until the trail changes.
local m_next = sign(m_turn, NARROW and 124 or 142, NARROW and 5 or 8, 48, 36)
local m_end = image(m_next.box, 0, 0, "end") -- the marks end there
local m_sign, m_north
if not NARROW then m_sign, m_north = sign(pages[MAP], W - 90, 62, 58, 43), image(pages[MAP], W - 80, 116, "z0") end
local m_bar = box(root, 0, BAR_Y, W, H - BAR_Y) -- not inside the page: on a wide screen its tap must not also change the screen
local m_icon, m_way, m_name, m_value
if NARROW then m_name, m_value = text(m_bar, 12, 8, W - 24, 22, WHITE, MID), text(m_bar, M - 60, 38, 120, 20, MUTED, MID)
else m_icon, m_way, m_name, m_value = image(m_bar, 63, 9, "ph"), image(m_bar, W - 94, 9, "j0"), text(m_bar, 100, 10, W - 166, 24), text(m_bar, W - 186, 10, 120, 24, WHITE, RIGHT) end
local panel, panel_on, p_icon, p_rest, p_far, p_time, p_graph
if not NARROW then
  panel = box(root, 0, H - 172, W, 114)
  if HILLS then
    p_icon, p_rest = image(panel, 39, 11, "eu"), text(panel, 68, 7, 90, 24)
    p_far, p_time = text(panel, M - 36, 7, 100, 24, MUTED, MID), text(panel, W - 138, 7, 100, 24, MUTED, RIGHT)
    p_graph = graph(panel, 36, 112, 62, 36, (W - 72) // 36)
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
  local x, right = icon and 100 or 66, way and W - 102 or W - 66
  hide(m_icon, not icon)
  if icon then src(m_icon, icon) end
  put(m_name, { x = x, text = cut(name, 24, right - x - 10 - width(value, 24)), text_color = quiet and MUTED or WHITE })
  put(m_value, { x = right - 120, text = value })
  hide(m_way, not way)
  if way then src(m_way, "j" .. way) end
end
-- The app plans from the route where the map turns: the direction that is up, in quarters of a circle, from each distance on.
local function planned(along)
  local up = 0
  for _, p in ipairs(map.plan) do if along >= p[1] then up = p[2] else break end end
  return up
end
phone.friends = require("friends").new(setup.stamp, pages[MAP], box, text, { 26, TY + 76, W - 26 }, function() return setup.vibration ~= false end)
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
    if x >= 24 and x <= W - 24 and y >= TY + 76 and y <= BAR_Y - 24 and not (m_north and follow and x > W - 106 and y < 180) then
      n = n + 1
      put(signs[n], { src = SP .. "b" .. m[3] .. PIC, x = x - 25, y = y - 25 })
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
  phone.friends:draw(os.time(), function(a, b) local qx, qy = pixels(a, b, up); return qx - left, qy - top end, M, my, (panel_on and H - 172 or BAR_Y) - 26)
end

local r, pos, live, heading -- what the screens show
local course -- where you walked last
local covered -- a message lies over the upper part
local draw = {}
draw[MAP] = function(now)
  local x, y = pos and pos[1], pos and pos[2]
  if panel then
    hide(panel, not panel_on)
    if panel_on and HILLS then
      local leg, up, rest, far, at = climb(now, r)
      if leg then
        src(p_icon, up and "eu" or "ed")
        put(p_rest, { text = rest .. " m" }); put(p_far, { text = far }); put(p_time, { text = at })
        p_graph(leg, r.along)
      end
    end
  end
  local up, my = map_up(r.along), follow and not panel_on and LOW_Y or MID_Y
  draw_map(x or map.pts[1][1], y or map.pts[1][2], up, my)
  hide(marker, x == nil)
  put(marker, { y = my - 24 })
  src(marker, (live and "m" or "g") .. dir16(heading - up))
  if m_north then hide(m_north, not follow or covered); src(m_north, "z" .. up) end
  local action, action_in, change = trail.manoeuvre(r, map.turns)
  if r.off_route then
    change = nil
    src(m_turn_i, "r" .. dir16(r.back - up)); put(m_turn_l, { text = trail.metres(r.off), text_color = AMBER })
  else
    src(m_turn_i, "n" .. action); put(m_turn_l, { text = trail.metres(action_in), text_color = live and WHITE or MUTED })
  end
  local present = x and not covered and not r.off_route and PAINT[r.colour]
  if NARROW then paint(m_next, change and (PAINT[change] or PAINT[r.colour] or "#FFFFFF") or present)
  else
    put(m_turn, { w = change and TW + 58 or TW })
    paint(m_next, change and (PAINT[change] or PAINT[r.colour] or "#FFFFFF"))
    paint(m_sign, present)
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

-- 2. Overview: the whole route in one picture and where you are. Too small to be of use on a narrow screen.
if not NARROW then
  local O = screen.over
  image(pages[OVER], O.x, O.y, "over")
  local me, words = image(pages[OVER], 0, 0, "o0"), text(pages[OVER], 60, H - 50, W - 120, 24, WHITE, MID)
  draw[OVER] = function()
    local ox, oy = 0, 0
    if pos then ox, oy = (pos[1] - map.over.left) / map.over.mpp, (map.over.top - pos[2]) / map.over.mpp end
    local out = pos == nil or ox < 4 or ox > O.w - 4 or oy < 4 or oy > O.h - 4
    hide(me, out)
    if not out then
      src(me, (live and "o" or "q") .. dir16(heading))
      put(me, { x = math.floor(O.x + ox - 18), y = math.floor(O.y + oy - 18) })
    end
    put(words, { text = string.format("%.1f of %.1f km", r.along / 1000, map.total / 1000) })
  end
end

-- 3. Next turn: a large arrow, then the new way and what follows it.
do
  local p = pages[TURN]
  local S = NARROW and (H - 490) // 2 or 0
  local mid = math.floor(H * 0.38)
  local n_icon = image(p, NARROW and M - 64 or M - math.floor(W * 0.2) - 64, NARROW and 80 + S or mid - 84, "h14")
  local BIG = NARROW and 50 or W < 400 and 48 or 54
  local n_far = text(p, NARROW and 0 or M + 8, NARROW and 212 + S or mid - BIG, NARROW and W or M - 12, BIG, WHITE, NARROW and MID or LEFT)
  local n_what = text(p, NARROW and 0 or M + 8, NARROW and 272 + S or mid + 11, NARROW and W or M - 12, 22, MUTED, NARROW and MID or LEFT)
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
    local y, TO_H, THEN_H = math.floor(H * 0.6), 64, 64
    local card = box(p, 30, y, W - 60, TO_H + THEN_H, CARD, 24)
    local n_to, n_then = box(card, 14, 6, W - 88, TO_H - 10, CARD), box(card, 14, TO_H + 4, W - 88, THEN_H - 10, CARD)
    local n_line = box(card, 20, TO_H - 1, W - 100, 2, DARK)
    local n_sign = sign(n_to, 4, 9, 48, 36)
    local n_name, n_for = text(n_to, 6, 10, W - 100, 26), text(n_to, W - 194, 13, 100, 22, MUTED, RIGHT)
    text(n_then, 6, 14, 60, 22, MUTED):set { text = "then" }
    local n_arrow, n_next = image(n_then, 64, 13, "pn1"), text(n_then, 104, 12, W - 198, 24)
    draw[TURN] = function(now)
      local action, metres, change = trail.manoeuvre(r, map.turns)
      local a, name, colour, after = follows(now, action, metres, change)
      src(n_icon, "h" .. action)
      put(n_far, { text = trail.metres(metres), text_color = live and WHITE or MUTED })
      put(n_what, { text = WORDS[action] })
      hide(n_to, not name); hide(n_then, not after); hide(n_line, not (name and after)); hide(card, not (name or after))
      if name then
        paint(n_sign, colour)
        local far, x = a and trail.metres(a.metres) or "", colour and 64 or 6
        put(n_name, { x = x, text = cut(name, 26, W - 106 - x - width(far, 22)) })
        put(n_for, { text = far })
      end
      put(card, { h = (name and TO_H or 0) + (after and THEN_H or 0) })
      if after then
        put(n_then, { y = (name and TO_H or 0) + 4 })
        src(n_arrow, after.action == 14 and "ef2" or "pn" .. after.action)
        put(n_next, { text = cut(after.next_street ~= after.street and after.next_street or after.next_colour and NAME[after.next_colour] or WORDS[after.action], 24, W - 200) })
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
  local p, ROWS = pages[AHEAD], 3
  local x, bottom = NARROW and 40 or 66, H - (NARROW and 96 or 66)
  local step = (bottom - TOP - 46) // 3
  local rows, tx = {}, x + 34
  local room = NARROW and W - tx - 10 or W - tx - 50
  for i = 1, ROWS do rows[i] = { line = box(p, x - 5, bottom - i * step, 10, step, WHITE) } end
  for i = 1, ROWS do
    local y, w = bottom - i * step, rows[i]
    w.back = box(p, x - 24, y - 24, 48, 48, DARK, 24)
    w.icon, w.dot = image(w.back, 2, 2, "ef"), box(w.back, 12, 12, 24, 24, WHITE, 12)
    w.far, w.what = text(p, tx, y - 24, 110, 27), text(p, tx, y + 8, room, 19, MUTED)
    w.time = NARROW and text(p, tx, y + 31, 80, 19) or text(p, W - 140, y - 21, 100, 24, WHITE, RIGHT)
  end
  local me, name = image(p, x - 24, bottom - 24, "m0"), text(p, tx, bottom - 13, room, 21)
  draw[AHEAD] = function(now)
    local list = ahead.list(map, points, r, ROWS)
    local from = r.along
    local function colour_after(s)
      for _, c in ipairs(map.sections) do if s + 6 < c.to then return c.colour end end
      return map.sections[#map.sections].colour
    end
    for i = 1, ROWS do
      local w, q = rows[i], list[i]
      for _, k in ipairs { "line", "back", "far", "what", "time" } do hide(w[k], not q) end
      if q then
        put(w.line, { bg_color = COLOUR[colour_after(from)] })
        from = q.at
        local dot = q.kind == "colour"
        if dot then put(w.dot, { bg_color = COLOUR[q.colour] }) end
        hide(w.dot, not dot); hide(w.icon, dot)
        if q.kind == "turn" then src(w.icon, "n" .. q.action) elseif icon_of(q) then src(w.icon, icon_of(q)) end
        put(w.far, { text = trail.metres(math.max(0, q.at - r.along)), text_color = live and WHITE or MUTED })
        put(w.what, { text = cut(dot and NAME[q.colour] or q.kind == "top" and string.format("Top %d m", math.floor(q.h + 0.5)) or q.name or WHAT[q.kind], 19, room) })
        put(w.time, { text = clock(now + eta(r.along, q.at)) })
      end
    end
    src(me, live and "m0" or "g0")
    put(name, { text = NARROW and NAME[r.colour]:gsub(" trail", "") or NAME[r.colour], text_color = COLOUR[r.colour] })
  end
end

-- 6. Trip: arrival against daylight, then the numbers of the day.
local since, since_along, first_seen, battery
do
  local p = pages[TRIP]
  local x = NARROW and 12 or 28
  local w, y = W - 2 * x, TOP + 8
  box(p, x, y, w, 128, CARD, 24)
  local t_in, t_at, t_left
  if NARROW then
    t_in, t_at = text(p, x, y + 11, w, 20, MUTED, MID), text(p, x, y + 35, w, 46, WHITE, MID)
  else
    t_in, t_at = text(p, x + 20, y + 11, w - 40, 22, MUTED), text(p, x + 20, y + 37, 150, 48)
    t_left = text(p, W - 178, y + 56, 130, 28, WHITE, RIGHT)
  end
  local BAR_X, BAR_W, BY = x + 18, w - 36, y + 102
  box(p, BAR_X, BY, BAR_W, 8, DARK, 4)
  local t_day, t_done, t_now = box(p, BAR_X, BY, 10, 8, theme.day, 4), box(p, BAR_X, BY, 6, 8, MUTED, 4), box(p, BAR_X, BY - 5, 6, 18, WHITE, 3)
  y = y + 128
  local cells = {}
  local function cell(i, icon, what)
    local cx, cy, size
    if NARROW then cx, cy, size = 62, y + 42 + math.floor((i - 1) * (H - 70 - y - 42) / 2.35), 28
    else cx, cy, size = 70 + (i - 1) % 2 * (M - 14), y + (H - y - 170) // 2 + 48 + (i - 1) // 2 * 84, 29 end
    image(p, cx - 31, cy - 20, icon)
    local c = { x = cx, size = size, v = text(p, cx, cy - size, 110, size), u = text(p, cx, cy - 18, 60, 19, UNIT), l = text(p, cx, cy + 7, 120, 19, MUTED) }
    put(c.l, { text = what })
    cells[i] = c
    return c
  end
  local function show(c, value, colour)
    local number, unit = value:match("^(%S+) (.+)$")
    put(c.v, { text = number or value, text_color = colour or WHITE })
    hide(c.u, not unit)
    if unit then put(c.u, { text = unit, x = c.x + width(number, c.size) + 6 }) end
  end
  local c_done = cell(1, "iw", "of " .. trail.metres(map.total))
  local hills = map.heights and #map.heights >= 2
  local c_up = hills and cell(2, "eu", "climb left")
  local c_battery = cell(hills and 3 or 2, "ib", "battery")
  local c_speed = (not NARROW or not hills) and cell(hills and 4 or 3, "iv", "average")
  draw[TRIP] = function(now)
    local rest = eta(r.along, map.total)
    local arrive, sunset = now + rest, trip.sunset(now, map.lat0, map.lon0)
    put(t_at, { text = clock(arrive) })
    put(t_in, { text = NARROW and "Arrive" or "Arrive in " .. trip.span(rest) })
    if t_left then put(t_left, { text = trail.metres(r.left) }) end
    -- Where the light ends, where you are now; the end of the bar is the arrival or the sunset, whichever is later.
    local from = first_seen or now
    local to = math.max(arrive, sunset or arrive)
    local function at(t) return math.floor(math.max(0, math.min(1, (t - from) / math.max(1, to - from))) * BAR_W) end
    put(t_day, { w = math.max(8, at(sunset or to)) }); put(t_done, { w = math.max(8, at(now)) }); put(t_now, { x = BAR_X + math.min(BAR_W - 6, at(now)) })
    put(t_at, { text_color = sunset and arrive > sunset and AMBER or WHITE })
    show(c_done, trail.metres(r.along))
    local h = trail.height(map, r.along)
    if h and c_up then show(c_up, h.up .. " m") end
    show(c_battery, battery and string.format("%d %%", math.floor(battery + 0.5)) or "--", battery and battery <= 20 and AMBER or WHITE)
    if c_speed then
      local time, way = since and now - since or 0, since and r.along - since_along or 0
      show(c_speed, time >= 60 and way >= 50 and string.format("%.1f km/h", way / time * 3.6) or "--")
    end
  end
end

-- Off the route these pages would tell something wrong, so they show the way back.
local alarm = box(root, 0, TOP, W, H - TOP)
text(alarm, 0, 14, W, 26, AMBER, MID):set { text = "Off route" }
local alarm_i, alarm_l = image(alarm, M - 80, 62, "k0"), text(alarm, 0, 232, W, 48, WHITE, MID)
text(alarm, 0, 292, W, 20, MUTED, MID):set { text = "back to the trail" }

-- What is wrong, over the upper part of any page.
local CW, CX = W - (NARROW and 24 or 80), NARROW and 12 or 40
local cap = box(root, CX, TOP + 12, CW, 96, CARD, 22)
local cap_t, cap_s = text(cap, 4, 14, CW - 8, NARROW and 22 or 26, AMBER, MID), text(cap, 4, 51, CW - 8, NARROW and 18 or 22, WHITE, MID)

-- Shared top line.
local head = box(root, 0, 0, W, TOP)
local HX, HY = NARROW and M - 50 or M - 95, NARROW and 29 or 17
local head_i, head_t = image(head, HX, HY + 3, "cs"), text(head, HX + 30, HY, 84, 24)
local head_l
if not NARROW then image(head, M + 25, HY + 4, "if"); head_l = text(head, M + 49, HY, 100, 24) end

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
local compass, refused, turned
local function read_compass()
  if refused then return end
  compass = compass or io.open("/dev/uorb/sensor_compass0", "rb")
  if not compass then refused = true; return end
  local data = compass:read("*a")
  if not data or #data < 20 then return end
  local a = string.unpack("<f", data, 13)
  if a == a and a >= 0 and a <= 360 then turned = a end
end
local function close_compass() if compass then pcall(compass.close, compass) end; compass = nil end
local came -- the place from which the direction of walking is measured
local function walked_to(x, y)
  if not came then came = { x, y }; return end
  local dx, dy = x - came[1], y - came[2]
  if dx * dx + dy * dy >= 100 then course = math.deg(math.atan(dx, dy)); came = { x, y } end
end

local FAR_M = 2000
local plan = trail.new(map):locate(map.pts[1][1], map.pts[1][2]) -- what is shown before the first place, and far from the route
local route, located, warn = trail.new(map), nil, buzz.new()
local fixed_at, searching = nil, os.time()
local design = MAP
local function way(along)
  local p, a, b = map.pts, nil, nil
  for i = 2, #p do a, b = p[i - 1], p[i]; if b[3] > along then break end end
  return math.deg(math.atan(b[1] - a[1], b[2] - a[2]))
end

local function show()
  local now = os.time()
  local x, y, age = phone:next(now)
  if x then
    local near = age and age <= phone.SILENT_S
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
        if kind and setup.vibration ~= false then buzz.play(kind) end
      end
    end
  end
  pcall(read_compass)
  r = located or plan
  live = not phone.ended and fixed_at ~= nil and math.abs(now - fixed_at) <= phone.SILENT_S -- the clock can be set back
  local seen, title, line = pos, nil, nil
  if phone.ended then title, line = "Phone GPS off", "start a hike"
  elseif not pos then title, line = "Waiting", "for the phone"
  elseif not live and now - searching > 2 then title, line = "Phone lost", "place " .. trip.span(math.max(60, now - fixed_at)) .. " old" end
  if not title then
    local who, far = phone.friends:news(now, pos)
    if who then title, line = who, far and trail.metres(far) .. " away" or "" end
  end
  if r.off > FAR_M then
    title, line = title or "Route is far", line or trail.metres(r.off) .. " away"
    r, pos = plan, nil
  end
  heading, covered = turned or course or way(r.along), title ~= nil
  if live then searching = now end
  src(head_i, seen == nil and "cs" or live and "cg" or "cy")
  put(head_t, { text = clock(now) })
  if head_l then put(head_l, { text = trail.metres(r.left) }) end
  for i = 1, #pages do hide(pages[i], i ~= design) end
  local lost = r.off_route and (design == TURN or design == CLIMB or design == AHEAD)
  hide(alarm, not lost)
  hide(m_bar, design ~= MAP)
  if panel then hide(panel, design ~= MAP or not panel_on) end
  if lost then src(alarm_i, "k" .. dir16((r.back - heading) % 360)); put(alarm_l, { text = trail.metres(r.off) }) end
  if draw[design] then draw[design](now) end
  pos = seen
  hide(cap, not title or design == TRIP)
  if title then put(cap_t, { text = title }); put(cap_s, { text = line }) end
end
local function safe_show()
  local ok, err = pcall(show)
  if not ok then pcall(function() hide(cap, false); put(cap_t, { text = "Error" }); put(cap_s, { text = tostring(err):sub(-18) }) end) end
end

local function on_tap(targets, action)
  for _, o in ipairs(targets) do
    o:add_flag(lvgl.FLAG.CLICKABLE)
    o:onevent(lvgl.EVENT.SHORT_CLICKED, function() action(); safe_show() end)
  end
end
-- The map is always there; the app can leave out the others.
local order, here = { MAP }, 1
local wanted = type(setup.screens) == "table" and setup.screens or {}
if not NARROW and wanted.overview ~= false then order[#order + 1] = OVER end
if wanted.turn ~= false then order[#order + 1] = TURN end
if NARROW and HILLS then order[#order + 1] = CLIMB end
if wanted.ahead ~= false then order[#order + 1] = AHEAD end
if wanted.trip ~= false then order[#order + 1] = TRIP end
local all = { pages[1], pages[2], pages[3], pages[4], pages[5], pages[6], alarm, head, cap }
if NARROW then all[#all + 1] = m_bar else on_tap({ m_bar, panel }, function() panel_on = not panel_on end) end
on_tap(all, function() here = here % #order + 1; design = order[here] end)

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
function face.pause() timer:pause(); close_compass() end
function face.resume() phone:wake(os.time()); searching = os.time(); safe_show(); timer:resume() end
return face
