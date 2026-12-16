local args = { ... }
local seconds = tonumber(args[1]) or 20
local floorName = args[2]

local elevators = {}
for _, name in ipairs(peripheral.getNames()) do
  if peripheral.getType(name) == "create_elevator" then
    elevators[#elevators + 1] = { name = name, p = peripheral.wrap(name) }
  end
end
if #elevators == 0 then
  print("No elevator contact found. Attach the computer to a Create elevator contact.")
  return
end

print(("Testing %d elevator contact(s) for %d seconds"):format(#elevators, seconds))
if floorName then
  print("Will call every elevator to floor '" .. floorName .. "' at the end")
end

local methods = { "getState", "listFloors", "getCabY", "getSpeed", "getOffset", "getTargetY", "isMoving", "getNearestFloor" }
local stats = {}
for i = 1, #elevators do
  stats[i] = { calls = 0, total = 0, max = 0, errors = 0 }
end

local started = os.epoch("utc")
local finish = started + seconds * 1000
local rounds = 0
while os.epoch("utc") < finish do
  for i, elevator in ipairs(elevators) do
    local s = stats[i]
    for _, method in ipairs(methods) do
      local fn = elevator.p[method]
      if fn then
        local t0 = os.epoch("utc")
        local ok, result = pcall(fn)
        local dt = os.epoch("utc") - t0
        s.calls = s.calls + 1
        s.total = s.total + dt
        if dt > s.max then s.max = dt end
        if not ok then
          s.errors = s.errors + 1
          print(elevator.name .. "." .. method .. " error: " .. tostring(result))
        end
      end
    end
  end
  rounds = rounds + 1
end
local elapsed = os.epoch("utc") - started

for i, elevator in ipairs(elevators) do
  local s = stats[i]
  print(("%s: %d calls, avg %.2f ms, max %d ms, %d errors"):format(
    elevator.name, s.calls, s.total / math.max(s.calls, 1), s.max, s.errors))
end
print(("rounds: %d in %d ms -> %.2f ms per round (%d calls per round)"):format(
  rounds, elapsed, elapsed / math.max(rounds, 1), #elevators * #methods))
print("Before the fix every call waited for the next server tick, so a round over several elevators took seconds.")

if floorName then
  print("Calling all elevators to '" .. floorName .. "' at the same time...")
  local tasks = {}
  for _, elevator in ipairs(elevators) do
    tasks[#tasks + 1] = function()
      local t0 = os.epoch("utc")
      local ok, result = pcall(elevator.p.callToFloor, floorName)
      local dt = os.epoch("utc") - t0
      print(("%s: %s (%d ms)"):format(elevator.name, ok and tostring(result) or ("error: " .. tostring(result)), dt))
    end
  end
  parallel.waitForAll(unpack(tasks))
end
