-- Demo only, for the example route: jumps between the interesting parts of the route, about two minutes in total.
local M = { scenes = {
  { name = "Turn onto blue", from = 230, to = 340, s = 17 },
  { name = "Turn, still blue", from = 1465, to = 1570, s = 17 },
  { name = "Straight on, onto red", from = 6545, to = 6655, s = 17 },
  { name = "Turn onto black", from = 10370, to = 10480, s = 16 },
  { name = "Straight on, onto red again", from = 11160, to = 11270, s = 17 },
} }
M.length = 0
for _, c in ipairs(M.scenes) do M.length = M.length + c.s end

-- t: seconds since the start. Returns scene, its number, seconds in it, and x, y, heading (nil without GPS).
function M.at(map, t)
  t = t % M.length
  local n = 1
  while t >= M.scenes[n].s do t = t - M.scenes[n].s; n = n + 1 end
  local c = M.scenes[n]
  if c.lost and t >= 4 then return c, n, t end
  local s = c.from + (c.to - c.from) * t / (c.s - 1)
  local p, i = map.pts, 2
  while i < #p and p[i][3] < s do i = i + 1 end
  local a, b = p[i - 1], p[i]
  local dx, dy = b[1] - a[1], b[2] - a[2]
  local len = math.max(0.001, math.sqrt(dx * dx + dy * dy))
  local k = b[3] > a[3] and (s - a[3]) / (b[3] - a[3]) or 0
  local side = (c.aside or 0) * math.sin(math.pi * t / (c.s - 1))
  return c, n, t, a[1] + dx * k - dy / len * side, a[2] + dy * k + dx / len * side, math.deg(math.atan(dx, dy)) % 360
end
return M
