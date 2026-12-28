-- The route measures only the parts near you. The answers must be the same as with all parts: lua tests/test_parts.lua
package.path = "src/?.lua;" .. package.path
local trail = require("trail")
local function same(a, b) for k, v in pairs(a) do if b[k] ~= v then return false, k end end; for k in pairs(b) do if a[k] == nil then return false, k end end; return true end
local function route(shape)
  local p, s = { { 0, 0, 0 } }, 0
  local function to(x, y) local q = p[#p]; s = s + math.sqrt((x - q[1]) ^ 2 + (y - q[2]) ^ 2); p[#p + 1] = { x, y, s } end
  if shape == "loop" then for i = 1, 120 do local a = i / 120 * 2 * math.pi; to(900 * math.sin(a), 900 - 900 * math.cos(a)) end
  elseif shape == "back" then for i = 1, 40 do to(i * 45, 200 * math.sin(i / 5)) end; for i = 39, 0, -1 do to(i * 45, 200 * math.sin(i / 5)) end
  elseif shape == "zigzag" then for i = 1, 60 do to(i % 2 * 300, i * 25) end
  else for i = 1, 150 do local q = p[#p]; to(q[1] + math.random(-90, 90), q[2] + math.random(-90, 90)) end end
  local h = {}; for i = 0, 50 do h[#h + 1] = { s * i / 50, 300 + 80 * math.sin(i), i, i } end
  return { pts = p, total = s, sections = { { to = s / 2, colour = "red" }, { to = s, colour = "blue" } }, turns = { { at = s / 3, action = 2 }, { at = s / 1.5, action = 3 } }, heights = h }
end
math.randomseed(5)
local n, most = 0, 0
for _, shape in ipairs { "loop", "back", "zigzag", "tangle", "tangle", "tangle" } do
  local map = route(shape)
  for _, noise in ipairs { 4, 15 } do
    local a, b, s, i, steps, side = trail.new(map), trail.new(map), 0, 2, 0, 0
    while s < map.total do
      local go = math.random(60) == 1 and math.random(500) or 1.3 -- the screen was off
      s = s + go; steps = steps + go / 0.7
      if math.random(150) == 1 then side = side == 0 and math.random(-2500, 2500) or 0 end -- far from the route and back
      while i < #map.pts and map.pts[i][3] < s do i = i + 1 end
      local p, q = map.pts[i - 1], map.pts[i]
      local k = math.min(1, (s - p[3]) / math.max(1e-9, q[3] - p[3]))
      local x, y = p[1] + (q[1] - p[1]) * k + side + math.random(-noise, noise), p[2] + (q[2] - p[2]) * k + math.random(-noise, noise)
      b.scan = nil -- measures all parts again
      local ok, what = same(a:locate(x, y, math.floor(steps), 90), b:locate(x, y, math.floor(steps), 90))
      assert(ok, shape .. ": another " .. tostring(what) .. " at " .. math.floor(s))
      n = n + 1
    end
  end
  -- Heights: the same as a search from the start.
  for _ = 1, 300 do
    local at, h, i = math.random() * map.total * 1.1 - 20, map.heights, 2
    while i < #h and h[i][1] < at do i = i + 1 end
    local u, v = h[i - 1], h[i]
    local k = math.max(0, math.min(1, (at - u[1]) / (v[1] - u[1])))
    assert(trail.height(map, at).now == math.floor(u[2] + (v[2] - u[2]) * k + 0.5), "height")
  end
end
print(n .. " places, the same answers")
