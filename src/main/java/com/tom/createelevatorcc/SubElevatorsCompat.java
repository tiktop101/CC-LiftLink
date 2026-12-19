package com.tom.createelevatorcc;
import com.charliewk.subelevators.SubElevator;
import com.charliewk.subelevators.content.Floor;
import com.charliewk.subelevators.content.ZincElevatorPulleyBlockEntity;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
public final class SubElevatorsCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static Field elevatorField;
    private static boolean elevatorFieldLookedUp;
    private static boolean warnedMissingCabin;
    private SubElevatorsCompat() {
    }
    @Nullable
    private static ZincElevatorPulleyBlockEntity owner(Level level, ZincElevatorPulleyBlockEntity zinc) {
        BlockPos parent = zinc.getSupportParent();
        if (parent == null) {
            return zinc;
        }
        if (level.isLoaded(parent)
                && level.getBlockEntity(parent) instanceof ZincElevatorPulleyBlockEntity main
                && main != zinc) {
            return main;
        }
        return null;
    }
    @Nullable
    private static ZincElevatorPulleyBlockEntity drivingOwner(Level level, ElevatorPulleyBlockEntity pulley) {
        if (!(pulley instanceof ZincElevatorPulleyBlockEntity zinc)) {
            return null;
        }
        ZincElevatorPulleyBlockEntity owner = owner(level, zinc);
        return owner != null && owner.isDrivingCabin() ? owner : null;
    }
    @Nullable
    private static SubElevator elevator(Level level, ZincElevatorPulleyBlockEntity zinc) {
        SubElevator viaField = elevatorFromField(zinc);
        if (viaField != null) {
            return viaField;
        }
        SubElevator viaPlot = elevatorFromPlot(level, zinc);
        if (viaPlot == null && zinc.isDrivingCabin() && !warnedMissingCabin) {
            warnedMissingCabin = true;
            LOGGER.warn("LiftLink: zinc pulley at {} is driving a cabin but its SubElevator could not be read "
                    + "(field lookup and byBlock both failed). Cabin position will be unavailable.",
                    zinc.getBlockPos());
        }
        return viaPlot;
    }
    @Nullable
    private static SubElevator elevatorFromField(ZincElevatorPulleyBlockEntity zinc) {
        try {
            if (!elevatorFieldLookedUp) {
                elevatorFieldLookedUp = true;
                try {
                    elevatorField = ZincElevatorPulleyBlockEntity.class.getDeclaredField("elevator");
                    elevatorField.setAccessible(true);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    elevatorField = null;
                    LOGGER.warn("LiftLink: could not reflect ZincElevatorPulleyBlockEntity.elevator, "
                            + "falling back to SubElevator.byBlock", e);
                }
            }
            if (elevatorField == null) {
                return null;
            }
            return elevatorField.get(zinc) instanceof SubElevator e ? e : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
    @Nullable
    private static SubElevator elevatorFromPlot(Level level, ZincElevatorPulleyBlockEntity zinc) {
        BlockPos plotAnchor = zinc.getPlotAnchor();
        if (plotAnchor == null || !zinc.isDrivingCabin()) {
            return null;
        }
        try {
            return SubElevator.byBlock(level, plotAnchor);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
    @Nullable
    public static ElevatorHelpers.CabinInfo cabinInfo(Level level, ElevatorPulleyBlockEntity pulley) {
        ZincElevatorPulleyBlockEntity zinc = drivingOwner(level, pulley);
        if (zinc == null) {
            return null;
        }
        SubElevator elevator = elevator(level, zinc);
        Double cabY = null;
        Integer targetY = zinc.getTargetContactY();
        Integer minY = null;
        Integer maxY = null;
        if (elevator != null) {
            int contactYOffset = elevator.contactYOffset();
            double anchorY = elevator.anchorY();
            if (!Double.isNaN(anchorY)) {
                cabY = anchorY + contactYOffset;
            } else {
                cabY = (double) (zinc.getBlockPos().getY() - 1) - zinc.offset + contactYOffset;
            }
            targetY = elevator.getCurrentTargetY(level);
            minY = elevator.minContactY();
            maxY = elevator.maxContactY();
        }
        List<ElevatorHelpers.CompatFloor> floors = new ArrayList<>();
        for (Floor floor : zinc.getFloors()) {
            floors.add(new ElevatorHelpers.CompatFloor(floor.contactY(), floor.shortName(), floor.longName()));
        }
        return new ElevatorHelpers.CabinInfo(cabY, targetY, minY, maxY,
                zinc.getCabinId(), zinc.getPlotAnchor(), true, floors);
    }
    @Nullable
    public static Boolean callToY(Level level, ElevatorColumn column, @Nullable ElevatorPulleyBlockEntity pulley, int y) {
        Boolean reachable = reachable(level, pulley, y);
        if (reachable == null) {
            return null;
        }
        if (!reachable) {
            return false;
        }
        column.target(y);
        column.markDirty();
        mirrorTarget(level, pulley, y);
        return true;
    }
    @Nullable
    public static Boolean reachable(Level level, @Nullable ElevatorPulleyBlockEntity pulley, int y) {
        if (pulley == null) {
            return null;
        }
        ZincElevatorPulleyBlockEntity zinc = drivingOwner(level, pulley);
        if (zinc == null) {
            return null;
        }
        SubElevator elevator = elevator(level, zinc);
        return elevator != null ? elevator.isReachable(y) : zinc.isFloorReachable(y);
    }
    @Nullable
    public static ElevatorPulleyBlockEntity mainPulley(Level level, ElevatorPulleyBlockEntity pulley) {
        if (pulley instanceof ZincElevatorPulleyBlockEntity zinc) {
            BlockPos parent = zinc.getSupportParent();
            if (parent != null && level.isLoaded(parent)
                    && level.getBlockEntity(parent) instanceof ElevatorPulleyBlockEntity main && main != pulley) {
                return main;
            }
        }
        return null;
    }
    @Nullable
    public static Boolean drivesColumn(ElevatorPulleyBlockEntity pulley, ElevatorColumn.ColumnCoords coords) {
        if (!(pulley instanceof ZincElevatorPulleyBlockEntity zinc)) {
            return null;
        }
        Level level = zinc.getLevel();
        if (level == null) {
            return null;
        }
        ZincElevatorPulleyBlockEntity owner = owner(level, zinc);
        if (owner == null || !owner.isDrivingCabin()) {
            return Boolean.FALSE;
        }
        SubElevator elevator = elevator(level, owner);
        if (elevator == null) {
            return null;
        }
        ElevatorColumn.ColumnCoords cabinColumn = elevator.column();
        if (cabinColumn == null) {
            return null;
        }
        return cabinColumn.x() == coords.x() && cabinColumn.z() == coords.z();
    }
    public static void mirrorTarget(Level level, @Nullable ElevatorPulleyBlockEntity pulley, int y) {
        if (pulley == null) {
            return;
        }
        ZincElevatorPulleyBlockEntity zinc = drivingOwner(level, pulley);
        if (zinc == null) {
            return;
        }
        SubElevator elevator = elevator(level, zinc);
        if (elevator == null || !elevator.isReachable(y)) {
            return;
        }
        ElevatorColumn cabinColumn = ElevatorColumn.getOrCreate(level, elevator.column());
        cabinColumn.target(y);
        cabinColumn.markDirty();
    }
    public static Map<String, Object> diagnostics(Level level, ElevatorPulleyBlockEntity pulley) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (!(pulley instanceof ZincElevatorPulleyBlockEntity zinc)) {
            map.put("subPulley", false);
            return map;
        }
        map.put("subPulley", true);
        map.put("subDriving", zinc.isDrivingCabin());
        map.put("subSupportParent", zinc.getSupportParent() != null ? zinc.getSupportParent().toShortString() : null);
        map.put("subCabinId", zinc.getCabinId() != null ? zinc.getCabinId().toString() : null);
        map.put("subTargetContactY", zinc.getTargetContactY());
        map.put("subFloorCount", zinc.getFloors().size());
        SubElevator viaField = elevatorFromField(zinc);
        SubElevator elevator = viaField != null ? viaField : elevatorFromPlot(level, zinc);
        map.put("subElevatorInstance", elevator != null);
        map.put("subElevatorVia", viaField != null ? "field" : elevator != null ? "byBlock" : "none");
        map.put("subElevatorFieldOk", elevatorField != null);
        if (elevator != null) {
            map.put("subAnchorY", elevator.anchorY());
            map.put("subContactYOffset", elevator.contactYOffset());
            map.put("subMinContactY", elevator.minContactY());
            map.put("subMaxContactY", elevator.maxContactY());
            ElevatorColumn.ColumnCoords coords = elevator.column();
            if (coords != null) {
                map.put("subColumnX", coords.x());
                map.put("subColumnZ", coords.z());
                map.put("subColumnSide", coords.side().getName());
            }
            map.put("subCurrentTargetY", elevator.getCurrentTargetY(level));
            List<String> supports = new ArrayList<>();
            for (BlockPos support : elevator.supportPulleys()) {
                supports.add(support.toShortString());
            }
            map.put("subSupports", supports);
        }
        return map;
    }
}
