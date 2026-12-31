-- Pretends to be the band: widgets, timer, clock, GPS and compass.
-- files: what the watchface keeps in /data. buzzes: the kinds of vibration played. held: sensors that are open now.
utf8 = nil -- the band does not have it
local M = { widgets = {}, now = 1798000000, dev = {}, subs = {}, battery = 63, files = {}, buzzes = {}, held = 0 }
-- M.sheets: what sheets.lua says. A part of a shared file is then known by its own name, as if it were a file.
local function named(w)
  if not (M.sheets and w.raw) then return end
  local n = w.raw:match("^s(%d+)%.rle$")
  if not n then w.p.src = w.raw; return end
  local key = n .. " " .. -(w.p.offset_x or 0)
  if not M.parts then M.parts = {}; for name, c in pairs(M.sheets) do M.parts[c[1] .. " " .. c[2]] = name .. ".rle" end end
  w.p.src = M.parts[key] or "no part " .. key
end
local function widget(parent, p, kind) local w = { p = {}, kind = kind, hidden = false, parent = parent, clickable = kind == "object" }
  for k, v in pairs(p) do w.p[k] = v end
  w.raw = p.src; named(w)
  function w:set(q)
    for k, v in pairs(q) do self.p[k] = v end
    if q.src then
      assert(not q.offset_x, "the offset comes after the file")
      self.raw = q.src; self.p.src = q.src
    end
    if q.src or q.offset_x then named(self) end
  end
  function w:add_flag(f) if f == 1 then self.hidden = true elseif f == 3 then self.bubbles = true elseif f == 4 then self.clickable = true end end
  function w:clear_flag(f) if f == 1 then self.hidden = false elseif f == 4 then self.clickable = false end end
  function w:onevent(e, cb) self.tap = cb end
  M.widgets[#M.widgets + 1] = w; return w end
package.preload.lvgl = function() return { Object = function(a, p) return widget(a, p, "object") end, Label = function(a, p) return widget(a, p, "label") end, Image = function(a, p) return widget(a, p, "image") end,
  OPA = function(x) return x end, EVENT = { SHORT_CLICKED = 7 }, FLAG = { HIDDEN = 1, SCROLLABLE = 2, EVENT_BUBBLE = 3, CLICKABLE = 4 }, ALIGN = { TOP_LEFT = 1, TOP_MID = 2, TOP_RIGHT = 3 },
  Font = function(_, s) return s end, Timer = function(t) M.timer = t; return { pause = function() t.paused = true end, resume = function() t.paused = false end } end } end
package.preload.vibrator = function() return { type = setmetatable({}, { __index = function(_, k) return k end }), start = function(t) M.buzzes[#M.buzzes + 1] = t.type end } end
-- Only these three were seen to work; another name can stop the device.
package.preload.topic = function() return { subscribe = function(name, _, cb)
  assert(name == "sensor_mag", "topic " .. name)
  M.topics = (M.topics or 0) + 1; M.mag = cb
  return { unsubscribe = function() M.topics = M.topics - 1; M.mag = nil end }
end } end
package.preload.dataman = function() return { subscribe = function(name, _, cb) if name == "systemStatusBattery" then cb(nil, M.battery * 256) elseif name == "healthStepCount" then M.steps = cb else M.subs[name] = cb end end } end
SCRIPT_PATH = ""
os.time = function() return M.now end
local real_open = io.open
io.open = function(p, m)
  if p:find("^/data/") then
    if m == "w" then M.files[p] = ""; return { write = function(_, ...) M.files[p] = M.files[p] .. table.concat({ ... }) end, close = function() end } end
    local s = M.files[p]
    return s and { read = function() return s end, close = function() end } or nil
  end
  if not p:find("^/dev") then return real_open(p, m) end
  if M.missing and M.missing[p] then return nil, "No such file", 2 end
  M.held = M.held + 1
  return { read = function() return M.dev[p] end, close = function() M.held = M.held - 1 end }
end
function M.place(map, x, y, angle)
  M.dev["/dev/uorb/sensor_gps0"] = string.pack("<I8I8fffI4", M.now, 0, map.lat0 + y / map.ky, map.lon0 + x / map.kx, 100, 0) .. string.rep("\0", 136)
  M.dev["/dev/uorb/sensor_compass0"] = string.pack("<I8fff", M.now, 0, angle, 0)
end
function M.visible(w) while w do if w.hidden then return false end; w = w.parent end; return true end
function M.texts() local t = {}; for _, w in ipairs(M.widgets) do if w.kind == "label" and M.visible(w) and w.p.text ~= "" then t[#t + 1] = w.p.text end end; return table.concat(t, " | ") end
function M.find(pattern) for _, w in ipairs(M.widgets) do if w.kind == "image" and M.visible(w) and w.p.src:find(pattern) then return w end end end
-- Tests written before the screen Next turn step over it, unless they set M.turns.
function M.tap(h)
  local done = M.press(h)
  if done and h == 480 and not M.turns and M.find("^h%d") then return M.press(h) end
  return done
end
function M.press(h) for _, w in ipairs(M.widgets) do if w.tap and M.visible(w) and w.p.h == h then w.tap(); return true end end end
function M.dump(name) local f = real_open("work/" .. name .. ".tsv", "w")
  -- As the band draws them: what lies in a box comes with the box.
  local inside, order = {}, {}
  for _, w in ipairs(M.widgets) do local k = w.parent or M; inside[k] = inside[k] or {}; inside[k][#inside[k] + 1] = w end
  local function add(k) for _, w in ipairs(inside[k] or {}) do order[#order + 1] = w; add(w) end end
  add(M)
  for _, w in ipairs(order) do if M.visible(w) then local x, y, q = 0, 0, w; while q do x, y = x + (q.p.x or 0), y + (q.p.y or 0); q = q.parent end; local p = w.p
    f:write(table.concat({ w.kind, x, y, p.w or 0, p.h or 0, tostring(p.bg_color or ""), tostring(p.text_color or ""), p.text_font or 0, p.text_align or 0, p.radius or 0, p.src or "", p.text or "" }, "\t"), "\n") end end; f:close() end
return M
