local args = { ... }
local contactName = args[1]
local REFRESH = 0.25
local p
local function bind()
  if contactName and peripheral.getType(contactName) == "create_elevator" then
    p = peripheral.wrap(contactName)
    return p ~= nil
  end
  for _, name in ipairs(peripheral.getNames()) do
    if peripheral.getType(name) == "create_elevator" then
      contactName = name
      p = peripheral.wrap(name)
      return p ~= nil
    end
  end
  p = nil
  return false
end
local function fetch()
  if not p then return nil, {} end
  local ok, state = pcall(p.getState)
  local okFloors, raw = pcall(p.listFloors)
  if not ok or not okFloors then
    bind()
    if p then
      ok, state = pcall(p.getState)
      okFloors, raw = pcall(p.listFloors)
    end
  end
  if not ok or type(state) ~= "table" then state = nil end
  local floors = {}
  if okFloors and type(raw) == "table" then
    for _, row in ipairs(raw) do
      local y = type(row) == "table" and tonumber(row.y)
      if y then
        floors[#floors + 1] = {
          y = y,
          name = tostring(row.name or row.shortName or row.longName or "?"),
        }
      end
    end
  end
  table.sort(floors, function(a, b) return a.y < b.y end)
  return state, floors
end
local function nearestIndex(floors, y)
  if not y then return nil end
  local best, bestDistance = nil, math.huge
  for i, floor in ipairs(floors) do
    local distance = math.abs(floor.y - y)
    if distance < bestDistance then
      best, bestDistance = i, distance
    end
  end
  return best
end
local function draw(state, floors, selectedY, message)
  local width = term.getSize()
  term.clear()
  term.setCursorPos(1, 1)
  term.setTextColour(colours.yellow)
  write("LiftLink ")
  term.setTextColour(colours.white)
  print(contactName or "no contact")
  if not state then
    term.setTextColour(colours.red)
    print("No elevator contact found.")
    term.setTextColour(colours.white)
    print("Attach the computer to a Create elevator contact")
    print("or run: elevator_gui <peripheral_name>")
    return
  end
  local cabY = tonumber(state.cabY)
  local speed = tonumber(state.speed) or 0
  local moving = state.moving == true
  local targetY = tonumber(state.targetY)
  local nearest = nearestIndex(floors, cabY)
  local floorName = state.currentFloorName or (nearest and floors[nearest].name) or "-"
  term.setTextColour(moving and colours.orange or colours.green)
  print(("Floor: %s   Y: %s   Speed: %.2f   %s"):format(
    tostring(floorName),
    cabY and string.format("%.1f", cabY) or "-",
    speed,
    moving and "MOVING" or "IDLE"))
  term.setTextColour(colours.white)
  print(("Target: %s%s"):format(
    targetY and string.format("%.1f", targetY) or "-",
    state.targetAvailable == false and " (unavailable)" or ""))
  print(string.rep("-", width))
  for i, floor in ipairs(floors) do
    local selected = floor.y == selectedY
    local current = i == nearest
    local targeted = targetY and math.abs(floor.y - targetY) < 0.5
    term.setTextColour(selected and colours.yellow
      or current and colours.green
      or targeted and colours.red
      or colours.white)
    print(("%s%s%s %2d %-10s y=%d"):format(
      selected and ">" or " ",
      current and "*" or " ",
      targeted and "^" or " ",
      i, floor.name, floor.y))
  end
  term.setTextColour(colours.white)
  local row = term.getCursorPos()
  term.setCursorPos(1, math.max(row, term.getSize() - 2))
  term.setTextColour(colours.lightBlue)
  print(message or "")
  term.setTextColour(colours.grey)
  print("[Up/Down] select  [Enter] call  [R] refresh  [Q] quit")
  term.setTextColour(colours.white)
end
bind()
local state, floors = fetch()
local selectedY = nil
local message = ""
local function ensureSelection()
  if #floors == 0 then
    selectedY = nil
    return
  end
  for _, floor in ipairs(floors) do
    if floor.y == selectedY then return end
  end
  local index = nearestIndex(floors, tonumber(state and state.cabY)) or 1
  selectedY = floors[index].y
end
local function move(delta)
  if #floors == 0 then return end
  local index = 1
  for i, floor in ipairs(floors) do
    if floor.y == selectedY then index = i break end
  end
  index = math.max(1, math.min(#floors, index + delta))
  selectedY = floors[index].y
end
local function call()
  if not p or not selectedY then return end
  local ok, result = pcall(p.callToY, selectedY)
  if ok and result then
    message = "Called " .. tostring(selectedY)
  elseif ok then
    message = "Call refused at " .. tostring(selectedY)
  else
    message = "Error: " .. tostring(result)
  end
  state, floors = fetch()
end
local timer = os.startTimer(REFRESH)
while true do
  ensureSelection()
  local drawn, drawError = pcall(draw, state, floors, selectedY, message)
  if not drawn then
    message = "draw error: " .. tostring(drawError)
  end
  local event, a = os.pullEvent()
  if event == "timer" and a == timer then
    state, floors = fetch()
    timer = os.startTimer(REFRESH)
  elseif event == "key" then
    if a == keys.up then
      move(-1)
    elseif a == keys.down then
      move(1)
    elseif a == keys.enter then
      call()
    elseif a == keys.r then
      state, floors = fetch()
      message = "Refreshed"
    elseif a == keys.q then
      break
    end
  elseif event == "peripheral" or event == "peripheral_detach" then
    bind()
    state, floors = fetch()
    message = p and "Peripheral connected" or "Peripheral lost"
  end
end
term.clear()
term.setCursorPos(1, 1)
term.setTextColour(colours.white)
print("Bye")
