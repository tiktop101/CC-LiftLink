local args = { ... }
local wanted = args[1]
local ARRIVE_TIMEOUT = tonumber(args[2]) or 45
local POLL = 0.25
local LOG = "liftlink_autotest.log"
local contactName
local p
local floors = {}
local function stamp()
  return os.epoch("utc")
end
local function log(text)
  local handle = fs.open(LOG, "a")
  if handle then
    handle.writeLine("[" .. tostring(stamp()) .. "] " .. text)
    handle.close()
  end
end
local function round(value)
  local number = tonumber(value)
  return number and string.format("%.3f", number) or "-"
end
local function bind()
  contactName = nil
  if wanted and peripheral.getType(wanted) == "create_elevator" then
    contactName = wanted
  else
    for _, name in ipairs(peripheral.getNames()) do
      if peripheral.getType(name) == "create_elevator" then
        contactName = name
        break
      end
    end
  end
  p = contactName and peripheral.wrap(contactName) or nil
  log("bind -> " .. tostring(contactName))
  return p ~= nil
end
local function timed(label, fn, ...)
  log("> " .. label)
  local started = stamp()
  local ok, result = pcall(fn, ...)
  local elapsed = stamp() - started
  log(("< %s ok=%s ms=%d%s"):format(label, tostring(ok), elapsed,
    ok and "" or (" error=" .. tostring(result))))
  if elapsed > 250 then
    log("  SLOW " .. label .. " " .. elapsed .. "ms")
  end
  if not ok then return nil end
  return result
end
local function fetch()
  local state = timed("getState", p.getState)
  local raw = timed("listFloors", p.listFloors)
  floors = {}
  if type(raw) == "table" then
    for _, row in ipairs(raw) do
      local y = type(row) == "table" and tonumber(row.y)
      if y then
        floors[#floors + 1] = {
          y = y,
          name = tostring(row.name or row.shortName or row.longName or y),
        }
      end
    end
  end
  table.sort(floors, function(a, b) return a.y < b.y end)
  return type(state) == "table" and state or nil
end
local function wait(seconds)
  local timer = os.startTimer(seconds)
  while true do
    local event, a = os.pullEvent()
    if event == "timer" and a == timer then
      return true
    elseif event == "key" and a == keys.q then
      return false
    elseif event == "peripheral" or event == "peripheral_detach" then
      bind()
    end
  end
end
local stats = {
  floors = 0, arrived = 0, timeouts = 0, errors = 0,
  targetMismatch = 0, maxSpeed = 0, moved = false,
}
local lastCabY
local function draw(index, floor, state)
  term.clear()
  term.setCursorPos(1, 1)
  term.setTextColour(colours.yellow)
  print("LiftLink autotest  " .. tostring(contactName))
  term.setTextColour(colours.white)
  print(("floor %d/%d  y=%s"):format(index, #floors, tostring(floor.y)))
  print(("Y=%s  target=%s  speed=%s  %s"):format(
    round(state and state.cabY),
    tostring(state and state.targetY),
    round(state and state.speed),
    state and state.moving == true and "MOVING" or "IDLE"))
  if state and state.status then
    term.setTextColour(colours.red)
    print("status=" .. tostring(state.status) .. " " .. tostring(state.error or ""))
    term.setTextColour(colours.white)
  end
  print("")
  print(("max speed: %s   moved: %s"):format(round(stats.maxSpeed), tostring(stats.moved)))
  print(("arrived %d  timeouts %d  errors %d  target mismatches %d"):format(
    stats.arrived, stats.timeouts, stats.errors, stats.targetMismatch))
  print("")
  print("log: " .. LOG)
  term.setTextColour(colours.grey)
  print("[Q] abort")
  term.setTextColour(colours.white)
end
local function checkReads(floorY)
  local cabY = timed("getCabY", p.getCabY)
  local speed = timed("getSpeed", p.getSpeed)
  local target = timed("getTargetY", p.getTargetY)
  local moving = timed("isMoving", p.isMoving)
  local nearest = timed("getNearestFloor", p.getNearestFloor)
  local offset = timed("getOffset", p.getOffset)
  local role = timed("getRole", p.getRole)
  log(("  reads y=%d cabY=%s speed=%s target=%s moving=%s offset=%s role=%s nearest=%s"):format(
    floorY, round(cabY), round(speed), tostring(target), tostring(moving),
    round(offset), tostring(role),
    type(nearest) == "table" and tostring(nearest.y) or "-"))
end
local function runFloor(index, floor)
  stats.floors = stats.floors + 1
  local useName = index % 2 == 0 and floor.name ~= tostring(floor.y)
  local label = useName and ("callToFloor(" .. floor.name .. ")") or ("callToY(" .. floor.y .. ")")
  log(("=== floor %d/%d name=%s y=%d via %s"):format(index, #floors, floor.name, floor.y, label))
  local result
  if useName then
    result = timed(label, p.callToFloor, floor.name)
  else
    result = timed(label, p.callToY, floor.y)
  end
  if result == nil then
    stats.errors = stats.errors + 1
    return true
  end
  local deadline = stamp() + ARRIVE_TIMEOUT * 1000
  local near = 0
  local samples = 0
  local mismatchLogged = false
  while stamp() < deadline do
    local ok, state = pcall(p.getState)
    state = ok and type(state) == "table" and state or nil
    samples = samples + 1
    if state then
      local cabY = tonumber(state.cabY)
      local speed = tonumber(state.speed)
      if speed and math.abs(speed) > stats.maxSpeed then stats.maxSpeed = math.abs(speed) end
      if cabY and lastCabY and math.abs(cabY - lastCabY) > 0.01 then stats.moved = true end
      if cabY then lastCabY = cabY end
      local targetY = tonumber(state.targetY)
      if targetY and math.abs(targetY - floor.y) > 0.5 and not mismatchLogged then
        mismatchLogged = true
        stats.targetMismatch = stats.targetMismatch + 1
        log(("TARGET MISMATCH called y=%d but peripheral targetY=%s"):format(floor.y, tostring(targetY)))
      end
      if cabY and math.abs(cabY - floor.y) <= 0.75 then
        near = near + 1
      else
        near = 0
      end
      if near >= 2 then
        stats.arrived = stats.arrived + 1
        log(("ARRIVED y=%d cabY=%s after %.1fs"):format(floor.y, round(cabY), samples * POLL))
        checkReads(floor.y)
        return true
      end
      if samples % 20 == 0 then
        log(("waiting y=%d cabY=%s target=%s speed=%s moving=%s"):format(
          floor.y, round(cabY), tostring(targetY), round(speed), tostring(state.moving)))
      end
    end
    draw(index, floor, state)
    if not wait(POLL) then return false end
  end
  stats.timeouts = stats.timeouts + 1
  log(("TIMEOUT y=%d after %ds"):format(floor.y, ARRIVE_TIMEOUT))
  return true
end
log("=== liftlink_autotest start ===")
if not bind() then
  log("no create_elevator peripheral")
  term.clear()
  term.setCursorPos(1, 1)
  print("No create_elevator peripheral found.")
  return
end
fetch()
if #floors == 0 then
  log("no floors")
  print("No floors reported by the peripheral.")
  return
end
log(("floors: %s"):format(textutils.serialise(floors)))
for index, floor in ipairs(floors) do
  if not runFloor(index, floor) then
    log("aborted by user")
    break
  end
end
log(("=== done floors=%d arrived=%d timeouts=%d errors=%d targetMismatch=%d maxSpeed=%.3f moved=%s"):format(
  stats.floors, stats.arrived, stats.timeouts, stats.errors, stats.targetMismatch, stats.maxSpeed, tostring(stats.moved)))
term.clear()
term.setCursorPos(1, 1)
print("LiftLink autotest finished")
print(("floors %d  arrived %d  timeouts %d  errors %d"):format(
  stats.floors, stats.arrived, stats.timeouts, stats.errors))
print(("target mismatches %d  max speed %s  moved %s"):format(
  stats.targetMismatch, round(stats.maxSpeed), tostring(stats.moved)))
print("Full details in " .. LOG)
