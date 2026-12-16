local args = { ... }
local wanted = args[1]

local contacts = {}
for _, name in ipairs(peripheral.getNames()) do
  if peripheral.getType(name) == "create_elevator" then
    contacts[#contacts + 1] = name
  end
end
if #contacts == 0 then
  print("No elevator contact found.")
  print("Attach the computer to a Create elevator contact, or use a wired modem.")
  return
end
table.sort(contacts)
local contactName = wanted or contacts[1]
local p = peripheral.wrap(contactName)
if not p then
  print("Could not wrap " .. tostring(contactName))
  return
end

local function normalize(raw)
  if type(raw) ~= "table" then return {} end
  if type(raw.floors) == "table" then raw = raw.floors end
  local list = {}
  for k, v in pairs(raw) do
    if type(v) == "table" then
      local y = tonumber(v.y or v.Y or v.height or v.level or v.floorY)
      if y then
        list[#list + 1] = { y = y, name = v.name or v.label or v.shortName }
      end
    elseif type(v) == "number" then
      list[#list + 1] = { y = v, name = type(k) == "string" and k or nil }
    end
  end
  table.sort(list, function(a, b) return a.y < b.y end)
  return list
end

local function fetch()
  local ok, state = pcall(p.getState)
  state = ok and type(state) == "table" and state or {}
  local ok2, raw = pcall(p.listFloors)
  local floors = ok2 and normalize(raw) or {}
  return state, floors
end

local function currentIndex(state, floors)
  local cabY = tonumber(state and state.cabY)
  if not cabY then return nil end
  local best, bestDistance = nil, math.huge
  for i, floor in ipairs(floors) do
    local distance = math.abs(floor.y - cabY)
    if distance < bestDistance then
      best, bestDistance = i, distance
    end
  end
  return best
end

local function floorName(floor, index)
  if floor and floor.name and floor.name ~= "" then return tostring(floor.name) end
  return tostring(index or "?")
end

local function status(state, floors)
  local cur = currentIndex(state, floors)
  local cabY = tonumber(state.cabY)
  local speed = tonumber(state.speed) or 0
  local moving = state.moving == true
  local targetY = tonumber(state.targetY)
  term.setTextColour(moving and colours.orange or colours.green)
  print(("Floor %s   Y %s   Speed %.2f   %s"):format(
    cur and floorName(floors[cur], cur) or "-",
    cabY and string.format("%.1f", cabY) or "-",
    speed,
    moving and "MOVING" or "IDLE"))
  term.setTextColour(colours.white)
  print(("Target: %s%s"):format(
    targetY and string.format("%.1f", targetY) or "-",
    state.targetAvailable == false and "  (unavailable)" or ""))
end

local function floorTable(state, floors)
  local cur = currentIndex(state, floors)
  local targetY = tonumber(state.targetY)
  for i, floor in ipairs(floors) do
    local mark = " "
    local colour = colours.white
    if i == cur then
      mark = "*"
      colour = colours.green
    elseif targetY and math.abs(floor.y - targetY) < 0.5 then
      mark = "^"
      colour = colours.red
    end
    term.setTextColour(colour)
    print(("%s %2d  %-18s y=%s"):format(mark, i, tostring(floor.name or ""), tostring(floor.y)))
  end
  term.setTextColour(colours.white)
end

local function call(floor, index)
  local ok, result = pcall(p.callToY, floor.y)
  if ok then
    print("Called " .. floorName(floor, index))
    status(fetch())
  else
    print("Error: " .. tostring(result))
  end
end

term.clear()
term.setCursorPos(1, 1)
print("LiftLink  " .. contactName)
term.setTextColour(colours.gray)
print("floor number or name | u/d step | r redraw | enter status | q quit")
term.setTextColour(colours.white)
print("")

local state, floors = fetch()
status(state, floors)
floorTable(state, floors)
print("")

while true do
  term.setTextColour(colours.yellow)
  write("> ")
  term.setTextColour(colours.white)
  local input = read()
  if not input then break end
  input = input:gsub("^%s+", ""):gsub("%s+$", "")
  local lower = input:lower()

  if lower == "q" or lower == "quit" or lower == "exit" then
    break
  end

  state, floors = fetch()
  local cur = currentIndex(state, floors)

  if input == "" then
    status(state, floors)
  elseif lower == "r" then
    status(state, floors)
    floorTable(state, floors)
  elseif lower == "u" or lower == "up" then
    local index = cur and math.min(cur + 1, #floors) or 1
    if floors[index] then call(floors[index], index) else print("No floors") end
  elseif lower == "d" or lower == "down" then
    local index = cur and math.max(cur - 1, 1) or 1
    if floors[index] then call(floors[index], index) else print("No floors") end
  else
    local number = tonumber(input)
    local floor, index = nil, nil
    if number and floors[number] then
      floor, index = floors[number], number
    else
      for i, f in ipairs(floors) do
        if f.name and f.name:lower() == lower then
          floor, index = f, i
          break
        end
      end
      if not floor and number then
        for i, f in ipairs(floors) do
          if math.abs(f.y - number) < 1.5 then
            floor, index = f, i
            break
          end
        end
      end
    end
    if floor then
      call(floor, index)
    else
      print("No floor matching '" .. input .. "'")
    end
  end
end

term.setTextColour(colours.white)
print("Bye")
