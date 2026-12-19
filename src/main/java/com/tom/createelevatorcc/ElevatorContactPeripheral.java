package com.tom.createelevatorcc;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlockEntity;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IPeripheral;
import org.jetbrains.annotations.Nullable;
import java.util.List;
import java.util.Map;
public final class ElevatorContactPeripheral implements IPeripheral {
    private static final ElevatorMethods METHODS = new ElevatorMethods();
    private final ElevatorContactBlockEntity contact;
    public ElevatorContactPeripheral(ElevatorContactBlockEntity contact) {
        this.contact = contact;
    }
    @Override
    public String getType() {
        return "create_elevator";
    }
    @Override
    public void attach(IComputerAccess computer) {
        ElevatorCache.attach(contact);
    }
    @Override
    public void detach(IComputerAccess computer) {
        ElevatorCache.detach(contact);
    }
    @Override
    public Object getTarget() {
        return contact;
    }
    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof ElevatorContactPeripheral p && p.contact == contact;
    }
    @LuaFunction
    public final String getRole() {
        return METHODS.getRole(contact);
    }
    @LuaFunction
    public final List<Map<String, Object>> listFloors(ILuaContext context) throws LuaException {
        return METHODS.listFloors(contact, context);
    }
    @LuaFunction
    public final Map<String, Object> getState(ILuaContext context) throws LuaException {
        return METHODS.getState(contact, context);
    }
    @LuaFunction
    public final Double getCabY(ILuaContext context) throws LuaException {
        return METHODS.getCabY(contact, context);
    }
    @LuaFunction
    public final double getSpeed(ILuaContext context) throws LuaException {
        return METHODS.getSpeed(contact, context);
    }
    @LuaFunction
    public final Double getOffset(ILuaContext context) throws LuaException {
        return METHODS.getOffset(contact, context);
    }
    @LuaFunction
    public final Integer getTargetY(ILuaContext context) throws LuaException {
        return METHODS.getTargetY(contact, context);
    }
    @LuaFunction
    public final boolean isMoving(ILuaContext context) throws LuaException {
        return METHODS.isMoving(contact, context);
    }
    @LuaFunction(mainThread = true)
    public final boolean callToY(int y) throws LuaException {
        return METHODS.callToY(contact, y);
    }
    @LuaFunction(mainThread = true)
    public final boolean callToFloor(String floorName) throws LuaException {
        return METHODS.callToFloor(contact, floorName);
    }
    @LuaFunction
    public final Map<String, Object> getNearestFloor(ILuaContext context) throws LuaException {
        return METHODS.getNearestFloor(contact, context);
    }
    @LuaFunction(mainThread = true)
    public final Map<String, Object> getDiagnostics() {
        net.minecraft.world.level.Level level = contact.getLevel();
        if (level == null) {
            Map<String, Object> map = new java.util.HashMap<>();
            map.put("error", "no level");
            return map;
        }
        return ElevatorHelpers.diagnostics(level, contact.getBlockPos());
    }
}
