-- Text made of pictures, for a device that cannot write. Each letter is a picture, and words that never change are one picture each.
-- glyphs.lua comes from the app: which letters there are in which size and colour, how wide they are, and the words.
local lvgl = require("lvgl")
local G = require("glyphs")
local M = { colours = G.theme }

local function size_of(size)
  for _, s in ipairs(G.sizes) do if size <= s + 1 then return s end end
  return G.sizes[#G.sizes]
end
local function key(size, colour) return size .. "_" .. (G.colours[colour] or 1) end

-- The picture of one letter, in another colour or size when it is missing in this one.
local function letter(c, size, colour)
  for _, k in ipairs { key(size, colour), size .. "_1", size .. "_2", G.main } do
    if G.has[k] and G.has[k]:find(c, 1, true) then return k .. "_" .. c:byte(), k end
  end
end
local function advance(c, size, colour)
  if c == " " then return math.floor(size * 0.27 + 0.5) end
  local _, k = letter(c, size, colour)
  return k and G.wide[tonumber(k:match("^%d+"))][c:byte()] or 0
end

function M.width(text, size)
  local w, s = 0, size_of(size)
  for c in text:gmatch(".") do w = w + advance(c, s, G.theme.text) end
  return w
end

-- Breaks a text at its spaces into lines that fit.
local function lines(text, size, room)
  local out, line = {}, nil
  for word in text:gmatch("%S+") do
    local longer = line and line .. " " .. word or word
    if line and M.width(longer, size) > room then out[#out + 1] = line; line = word else line = longer end
  end
  out[#out + 1] = line
  return out
end

local T = {}
T.__index = T
-- Behaves like a label: set, add_flag and clear_flag.
function M.text(parent, x, y, w, size, colour, align, path)
  return setmetatable({ parent = parent, p = { x = x, y = y, w = w, text = "", text_color = colour, text_align = align }, want = size, size = size_of(size), path = path, pics = {}, n = 0 }, T)
end

function T:put(i, src, x, y)
  local o = self.pics[i]
  if not o then
    self.pics[i] = { w = lvgl.Image(self.parent, { x = x, y = y, src = src }), src = src, x = x, y = y, off = false }
    o = self.pics[i]
    if self.hidden then o.w:add_flag(lvgl.FLAG.HIDDEN); o.off = true end
    return
  end
  local new
  if o.src ~= src then new = new or {}; new.src = src; o.src = src end
  if o.x ~= x then new = new or {}; new.x = x; o.x = x end
  if o.y ~= y then new = new or {}; new.y = y; o.y = y end
  if new then o.w:set(new) end
end

function T:show()
  for i, o in ipairs(self.pics) do
    local off = self.hidden or i > self.n
    if o.off ~= off then
      if off then o.w:add_flag(lvgl.FLAG.HIDDEN) else o.w:clear_flag(lvgl.FLAG.HIDDEN) end
      o.off = off
    end
  end
end

function T:draw()
  local p, s, n = self.p, self.size, 0
  local y = p.y + math.floor((self.want - s) * 0.93 + 0.5) - math.floor(s * 0.17 + 0.5)
  local whole = lines(p.text, self.want, p.w)
  for i, line in ipairs(whole) do
    local word = G.words[key(s, p.text_color) .. "_" .. line]
    local tw = word and word[2] or M.width(line, self.want)
    local x = p.text_align == lvgl.ALIGN.TOP_MID and p.x + (p.w - tw) // 2 or p.text_align == lvgl.ALIGN.TOP_RIGHT and p.x + p.w - tw or p.x
    local at = y + (i - 1) * math.floor(s * 1.35)
    if word then
      n = n + 1
      self:put(n, self.path .. "word" .. word[1] .. ".rle", x - 1, at)
    else
      for c in line:gmatch(".") do
        if c ~= " " then
          local name, k = letter(c, s, p.text_color)
          if name then
            local other = tonumber(k:match("^%d+"))
            n = n + 1
            -- A letter of another size stands on the same line.
            self:put(n, self.path .. name .. ".rle", x - 1, at + math.floor((s - other) * 1.1 + 0.5))
          end
        end
        x = x + advance(c, s, p.text_color)
      end
    end
  end
  self.n = n
  self:show()
end

function T:set(q)
  local changed = false
  for k, v in pairs(q) do if self.p[k] ~= v then self.p[k] = v; changed = true end end
  if changed then self:draw() end
end
function T:add_flag(f) if f == lvgl.FLAG.HIDDEN and not self.hidden then self.hidden = true; self:show() end end
function T:clear_flag(f) if f == lvgl.FLAG.HIDDEN and self.hidden then self.hidden = false; self:show() end end

return M
