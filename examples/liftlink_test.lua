local LOG = "liftlink_test.log"
local INTERVAL = 0.5
local contactName
local p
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
local function bind()
  contactName = nil
  for _, name in ipairs(peripheral.getNames()) do
    if peripheral.getType(name) == "create_elevator" then
      contactName = name
      break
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
  log("< " .. label .. " ok=" .. tostring(ok) .. " ms=" .. tostring(elapsed))
  if not ok then
    log("  error: " .. tostring(result))
    return nil
  end
  if elapsed > 250 then
    log("  SLOW: " .. label .. " took " .. tostring(elapsed) .. " ms")
  end
  return result
end
local function serialise(value)
  local ok, text = pcall(textutils.serialise, value)
  return ok and text or tostring(value)
end
local lastCabY
local lastDiag
local lastFloors
local samples = 0
local lastLine = ""
local function sample()
  samples = samples + 1
  if not p then bind() end
  if not p then
    lastLine = "no peripheral"
    log("sample " .. samples .. ": no peripheral")
    return
  end
  local state = timed("getState", p.getState)
  local floors = timed("listFloors", p.listFloors)
  local diag = timed("getDiagnostics", p.getDiagnostics)
  if type(state) == "table" then
    local cabY = tonumber(state.cabY)
    local delta = cabY and lastCabY and (cabY - lastCabY) or 0
    if cabY then lastCabY = cabY end
    lastLine = ("Y=%s d=%+.3f target=%s speed=%s moving=%s"):format(
      cabY and string.format("%.3f", cabY) or "-",
      delta,
      tostring(state.targetY),
      tostring(state.speed),
      tostring(state.moving))
    if state.status then
      lastLine = "status=" .. tostring(state.status) .. " " .. tostring(state.error or "") .. " | " .. lastLine
    end
    log(("sample %d: %s offset=%s mode=%s pulley=%s"):format(
      samples, lastLine, tostring(state.offset), tostring(state.trackingMode), tostring(state.hasPulley)))
  else
    lastLine = "getState returned nothing"
    log("sample " .. samples .. ": getState returned nothing")
  end
  local diagText = serialise(diag)
  if diagText ~= lastDiag then
    lastDiag = diagText
    log("  diag: " .. diagText)
  end
  local floorsText = serialise(floors)
  if floorsText ~= lastFloors then
    lastFloors = floorsText
    log("  floors: " .. floorsText)
  end
end
local function draw()
  term.clear()
  term.setCursorPos(1, 1)
  term.setTextColour(colours.yellow)
  print("LiftLink test  " .. tostring(contactName))
  term.setTextColour(colours.white)
  print("samples: " .. samples .. "   log: " .. LOG)
  print(lastLine)
  print("")
  print("Leave it running while you ride the elevator.")
  print("If it freezes, the last line in the log is the call it hung on.")
  print("")
  term.setTextColour(colours.grey)
  print("[Q] quit")
  term.setTextColour(colours.white)
end
log("=== liftlink_test start ===")
bind()
while true do
  sample()
  draw()
  os.startTimer(INTERVAL)
  local waiting = true
  while waiting do
    local event, a = os.pullEvent()
    if event == "timer" then
      waiting = false
    elseif event == "peripheral" or event == "peripheral_detach" then
      bind()
      waiting = false
    elseif event == "key" and a == keys.q then
      log("=== liftlink_test stop ===")
      term.clear()
      term.setCursorPos(1, 1)
      return
    end
  end
end
