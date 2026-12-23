package.path = "src/?.lua;work/?.lua;" .. package.path
local walk, trail, map = require("walk"), require("trail"), require("trailmap")
for _, noise in ipairs({ 0, 6, 16 }) do for _, awake in ipairs({ 1.0, 0.2 }) do for _, steps_on in ipairs({ false, true }) do
  math.randomseed(5); local w, r, jx, jy = walk.new(), trail.new(map), 0, 0
  local s, t = 0, 0
  while s < map.total do t = t + 1; s = s + 1.1
    jx = jx * 0.95 + (math.random() - 0.5) * noise * 0.3; jy = jy * 0.95 + (math.random() - 0.5) * noise * 0.3
    if t % 300 < 300 * awake then
      local p, i = map.pts, 2; while i < #p and p[i][3] < s do i = i + 1 end
      local a, b = p[i - 1], p[i]; local k = math.min(1, (s - a[3]) / math.max(1, b[3] - a[3]))
      local x, y = a[1] + (b[1] - a[1]) * k + jx, a[2] + (b[2] - a[2]) * k + jy
      local q = r:locate(x, y); w:add(t, x, y, not q.off_route and q.along or nil, steps_on and math.floor(s / 0.7) or nil) end end
  print(string.format("noise %d awake %.1f steps %s: %.2f km of %.2f", noise, awake, tostring(steps_on), w.metres / 1000, map.total / 1000))
end end end
