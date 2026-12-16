package com.tom.createelevatorcc;

import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlockEntity;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.GenericPeripheral;
import dan200.computercraft.api.peripheral.PeripheralType;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;

public class ElevatorMethods implements GenericPeripheral {
    @Override
    public String id() {
        return "ccliftlink:elevator";
    }

    @Override
    public PeripheralType getType() {
        return PeripheralType.ofType("create_elevator");
    }

    @LuaFunction
    public final String getRole(ElevatorContactBlockEntity contact) {
        return "contact";
    }

    @LuaFunction
    public final List<Map<String, Object>> listFloors(ElevatorContactBlockEntity contact, ILuaContext context)
            throws LuaException {
        return ElevatorCache.get(contact, context).floors();
    }

    @LuaFunction
    public final Map<String, Object> getState(ElevatorContactBlockEntity contact, ILuaContext context)
            throws LuaException {
        return ElevatorCache.get(contact, context).state();
    }

    @LuaFunction
    public final Double getCabY(ElevatorContactBlockEntity contact, ILuaContext context) throws LuaException {
        return ElevatorCache.get(contact, context).cabY();
    }

    @LuaFunction
    public final double getSpeed(ElevatorContactBlockEntity contact, ILuaContext context) throws LuaException {
        return ElevatorCache.get(contact, context).speed();
    }

    @LuaFunction
    public final Double getOffset(ElevatorContactBlockEntity contact, ILuaContext context) throws LuaException {
        return ElevatorCache.get(contact, context).offset();
    }

    @LuaFunction
    public final Integer getTargetY(ElevatorContactBlockEntity contact, ILuaContext context) throws LuaException {
        return ElevatorCache.get(contact, context).targetY();
    }

    @LuaFunction
    public final boolean isMoving(ElevatorContactBlockEntity contact, ILuaContext context) throws LuaException {
        return ElevatorCache.get(contact, context).moving();
    }

    @LuaFunction(mainThread = true)
    public final boolean callToY(ElevatorContactBlockEntity contact, int y) throws LuaException {
        Level level = contact.getLevel();
        ElevatorColumn column = requireColumn(level, contact);
        ElevatorContactBlockEntity target = ElevatorHelpers.findContactByY(level, column, y);
        if (target != null) return ElevatorHelpers.callTo(level, column, target);
        if (ElevatorHelpers.callToArbitraryY(level, column, contact.getBlockPos(), y)) return true;
        throw new LuaException("Y=" + y + " is not a real floor and is outside the elevator travel range");
    }

    @LuaFunction(mainThread = true)
    public final boolean callToFloor(ElevatorContactBlockEntity contact, String floorName) throws LuaException {
        Level level = contact.getLevel();
        ElevatorColumn column = requireColumn(level, contact);
        ElevatorContactBlockEntity target = ElevatorHelpers.findContactByName(level, column, floorName);
        if (target == null) throw new LuaException("No floor named '" + floorName + "'");
        return ElevatorHelpers.callTo(level, column, target);
    }

    @LuaFunction
    public final Map<String, Object> getNearestFloor(ElevatorContactBlockEntity contact, ILuaContext context)
            throws LuaException {
        return ElevatorCache.get(contact, context).nearest();
    }

    private static ElevatorColumn requireColumn(Level level, net.minecraft.world.level.block.entity.BlockEntity be) throws LuaException {
        ElevatorColumn column = ElevatorHelpers.resolveColumn(level, be.getBlockPos());
        if (column == null) throw new LuaException("No elevator column found for this contact");
        return column;
    }
}
