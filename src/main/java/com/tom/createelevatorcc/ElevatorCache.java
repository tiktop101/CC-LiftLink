package com.tom.createelevatorcc;
import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlockEntity;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import com.mojang.logging.LogUtils;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
public final class ElevatorCache {
    private static final Logger LOGGER = LogUtils.getLogger();
    public record Snapshot(Map<String, Object> state, List<Map<String, Object>> floors,
                           Map<String, Object> nearest, Double cabY, Double speed,
                           Double offset, Integer targetY, boolean moving) {
    }
    private static final class Entry {
        volatile Snapshot snapshot;
        volatile long lastAccess;
        volatile boolean hadFloors;
        final AtomicInteger attached = new AtomicInteger();
        double lastCabY = Double.NaN;
        long lastCabTick;
        double observedSpeed;
        String lastError;
        long lastErrorTick;
    }
    private static final Map<ElevatorContactBlockEntity, Entry> ENTRIES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final long EXPIRE_TICKS = 200;
    private static final long IDLE_REFRESH_TICKS = 20;
    private static final int MAX_COLD_ATTEMPTS = 3;
    private static volatile long tick;
    private ElevatorCache() {
    }
    public static long now() {
        return tick;
    }
    public static Snapshot get(ElevatorContactBlockEntity contact, ILuaContext context)
            throws LuaException {
        Entry entry = entry(contact);
        entry.lastAccess = tick;
        Snapshot snapshot = entry.snapshot;
        if (snapshot == null || (snapshot.floors().isEmpty() && !entry.hadFloors)) {
            for (int attempt = 0; attempt < MAX_COLD_ATTEMPTS; attempt++) {
                try {
                    context.executeMainThreadTask(() -> {
                        refresh(contact, entry);
                        return null;
                    });
                } catch (LuaException | RuntimeException e) {
                    LOGGER.debug("LiftLink cold refresh failed at {}", contact.getBlockPos(), e);
                }
                snapshot = entry.snapshot;
                if (snapshot != null && !snapshot.floors().isEmpty()) break;
            }
        }
        return snapshot != null ? snapshot : empty(contact);
    }
    public static void refreshNow(ElevatorContactBlockEntity contact) {
        Entry entry = entry(contact);
        entry.lastAccess = tick;
        refresh(contact, entry);
    }
    private static Entry entry(ElevatorContactBlockEntity contact) {
        synchronized (ENTRIES) {
            return ENTRIES.computeIfAbsent(contact, k -> new Entry());
        }
    }
    public static void attach(ElevatorContactBlockEntity contact) {
        Entry entry = entry(contact);
        entry.attached.incrementAndGet();
        entry.lastAccess = tick;
    }
    public static void detach(ElevatorContactBlockEntity contact) {
        Entry entry = entry(contact);
        if (entry.attached.decrementAndGet() < 0) entry.attached.set(0);
    }
    public static void tick() {
        tick++;
        List<ElevatorContactBlockEntity> contacts;
        synchronized (ENTRIES) {
            contacts = new ArrayList<>(ENTRIES.keySet());
        }
        for (ElevatorContactBlockEntity contact : contacts) {
            Entry entry;
            synchronized (ENTRIES) {
                entry = ENTRIES.get(contact);
            }
            if (entry == null) {
                continue;
            }
            if (contact.isRemoved() || contact.getLevel() == null) {
                synchronized (ENTRIES) {
                    ENTRIES.remove(contact);
                }
                continue;
            }
            if (tick - entry.lastAccess > EXPIRE_TICKS) {
                if (entry.attached.get() <= 0) {
                    entry.snapshot = null;
                    continue;
                }
                if (entry.snapshot != null && tick % IDLE_REFRESH_TICKS != 0) {
                    continue;
                }
            }
            refresh(contact, entry);
        }
    }
    private static void refresh(ElevatorContactBlockEntity contact, Entry entry) {
        Level level = contact.getLevel();
        if (level == null) {
            return;
        }
        try {
            ElevatorColumn column = ElevatorHelpers.resolveColumn(level, contact.getBlockPos());
            if (column == null) {
                entry.snapshot = failure(contact, "no_column", null);
                return;
            }
            ElevatorPulleyBlockEntity pulley = ElevatorHelpers.resolvePulley(level, contact.getBlockPos());
            ElevatorHelpers.CabinInfo cabin = ElevatorHelpers.subElevatorCabinInfo(level, pulley);
            List<ElevatorContactBlockEntity> contacts = ElevatorHelpers.getSortedContacts(level, column);
            ElevatorContactBlockEntity current = currentFloor(contacts);
            Integer columnTargetY = column.isTargetAvailable() ? column.getTargetedYLevel() : null;
            Integer currentTargetY = cabin != null && cabin.targetY() != null
                    ? cabin.targetY()
                    : ElevatorHelpers.getCurrentTargetY(level, pulley);
            Integer targetY = currentTargetY != null ? currentTargetY : columnTargetY;
            Double offset = ElevatorHelpers.getCurrentOffset(pulley);
            Double cabY = cabin != null && cabin.cabY() != null
                    ? cabin.cabY()
                    : ElevatorHelpers.getCurrentCabY(level, pulley);
            if (cabY == null && current != null) cabY = (double) current.getBlockPos().getY();
            if (current == null && cabY != null) {
                ElevatorContactBlockEntity nearestContact = ElevatorHelpers.findBestContact(contacts, cabY);
                if (nearestContact != null && Math.abs(nearestContact.getBlockPos().getY() - cabY) <= 1.0) {
                    current = nearestContact;
                }
            }
            boolean liveCabY = (cabin != null && cabin.cabY() != null)
                    || ElevatorHelpers.hasAttachedContraption(pulley);
            double speed = updateObservedSpeed(entry, cabY, liveCabY);
            boolean moving = Math.abs(speed) > 0.0001;
            if (!liveCabY && targetY != null && current != null) {
                moving = targetY.intValue() != current.getBlockPos().getY();
            }
            List<Map<String, Object>> floors = new ArrayList<>();
            for (ElevatorContactBlockEntity floor : contacts) {
                floors.add(contactFloorRow(floor, targetY, current));
            }
            ElevatorHelpers.CompatFloor nearestCabinFloor = null;
            if (floors.isEmpty() && cabin != null) {
                nearestCabinFloor = nearest(cabin.floors(), cabY);
                for (ElevatorHelpers.CompatFloor floor : cabin.floors()) {
                    floors.add(pulleyFloorRow(floor, targetY, floor.equals(nearestCabinFloor)));
                }
            }
            Map<String, Object> nearest = null;
            ElevatorContactBlockEntity best = ElevatorHelpers.findBestContact(contacts, cabY);
            if (best == null) best = current;
            if (best != null) {
                nearest = new HashMap<>();
                nearest.put("y", best.getBlockPos().getY());
                nearest.put("shortName", best.shortName);
                nearest.put("longName", best.longName);
                nearest.put("name", ElevatorHelpers.bestFloorName(best));
                nearest.put("distance", cabY == null ? 0.0 : Math.abs(best.getBlockPos().getY() - cabY));
            } else if (nearestCabinFloor != null) {
                nearest = new HashMap<>();
                nearest.put("y", nearestCabinFloor.y());
                nearest.put("shortName", nearestCabinFloor.shortName());
                nearest.put("longName", nearestCabinFloor.longName());
                nearest.put("name", firstNonBlank(nearestCabinFloor.shortName(), nearestCabinFloor.longName()));
                nearest.put("distance", cabY == null ? 0.0 : Math.abs(nearestCabinFloor.y() - cabY));
            }
            BlockPos pos = contact.getBlockPos();
            Map<String, Object> state = new HashMap<>();
            state.put("modName", "CC:LiftLink");
            state.put("role", "contact");
            state.put("active", column.isActive());
            state.put("targetAvailable", column.isTargetAvailable());
            state.put("targetY", targetY);
            state.put("columnTargetY", columnTargetY);
            state.put("currentTargetY", currentTargetY);
            state.put("gameTime", level.getGameTime());
            state.put("speed", speed);
            state.put("offset", offset);
            state.put("cabY", cabY);
            state.put("moving", moving);
            state.put("floorCount", floors.size());
            state.put("blockX", pos.getX());
            state.put("blockY", pos.getY());
            state.put("blockZ", pos.getZ());
            state.put("hasPulley", pulley != null);
            state.put("hasContraption", ElevatorHelpers.hasAttachedContraption(pulley));
            state.put("trackingMode", cabin != null ? "sublevel_pulley" : pulley != null ? "live_pulley" : "single_contact");
            state.put("currentFloorName", current != null ? ElevatorHelpers.bestFloorName(current) : null);
            state.put("currentFloorY", current != null ? current.getBlockPos().getY() : null);
            if (cabin != null) {
                state.put("subLevel", true);
                state.put("cabinDriving", cabin.driving());
                state.put("cabinId", cabin.cabinId() != null ? cabin.cabinId().toString() : null);
                state.put("reachableMinY", cabin.minY());
                state.put("reachableMaxY", cabin.maxY());
                if (cabin.plotAnchor() != null) {
                    state.put("plotAnchorX", cabin.plotAnchor().getX());
                    state.put("plotAnchorY", cabin.plotAnchor().getY());
                    state.put("plotAnchorZ", cabin.plotAnchor().getZ());
                }
            }
            if (!floors.isEmpty()) entry.hadFloors = true;
            entry.snapshot = new Snapshot(state, floors, nearest, cabY, speed, offset, targetY, moving);
        } catch (RuntimeException e) {
            if (entry.lastError == null || !entry.lastError.equals(e.toString()) || tick - entry.lastErrorTick >= 100) {
                entry.lastError = e.toString();
                entry.lastErrorTick = tick;
                LOGGER.warn("LiftLink could not read the elevator at {}", contact.getBlockPos(), e);
            }
            entry.snapshot = failure(contact, "error", e);
        }
    }
    private static double updateObservedSpeed(Entry entry, Double cabY, boolean liveCabY) {
        if (!liveCabY || cabY == null) {
            entry.lastCabY = Double.NaN;
            entry.observedSpeed = 0.0;
            return 0.0;
        }
        long now = tick;
        if (!Double.isNaN(entry.lastCabY) && now > entry.lastCabTick) {
            double perTick = (cabY - entry.lastCabY) / (double) (now - entry.lastCabTick);
            entry.observedSpeed = Math.abs(perTick) < 2.0 ? -perTick : 0.0;
        }
        entry.lastCabY = cabY;
        entry.lastCabTick = now;
        return entry.observedSpeed;
    }
    private static Map<String, Object> contactFloorRow(ElevatorContactBlockEntity floor, Integer targetY,
                                                       @Nullable ElevatorContactBlockEntity current) {
        Map<String, Object> row = new HashMap<>();
        row.put("y", floor.getBlockPos().getY());
        row.put("shortName", floor.shortName);
        row.put("longName", floor.longName);
        row.put("name", ElevatorHelpers.bestFloorName(floor));
        row.put("currentFloorName", ElevatorHelpers.nonBlank(floor.lastReportedCurrentFloor));
        row.put("isTarget", targetY != null && targetY.intValue() == floor.getBlockPos().getY());
        row.put("isCurrent", current != null && current.getBlockPos().equals(floor.getBlockPos()));
        return row;
    }
    private static Map<String, Object> pulleyFloorRow(ElevatorHelpers.CompatFloor floor, Integer targetY,
                                                      boolean nearest) {
        Map<String, Object> row = new HashMap<>();
        row.put("y", floor.y());
        row.put("shortName", floor.shortName());
        row.put("longName", floor.longName());
        row.put("name", firstNonBlank(floor.shortName(), floor.longName()));
        row.put("currentFloorName", null);
        row.put("isTarget", targetY != null && targetY.intValue() == floor.y());
        row.put("isCurrent", nearest);
        row.put("source", "sublevel_pulley");
        return row;
    }
    @Nullable
    private static ElevatorHelpers.CompatFloor nearest(List<ElevatorHelpers.CompatFloor> floors, Double cabY) {
        if (cabY == null) {
            return null;
        }
        ElevatorHelpers.CompatFloor best = null;
        double bestDistance = Double.MAX_VALUE;
        for (ElevatorHelpers.CompatFloor floor : floors) {
            double distance = Math.abs(floor.y() - cabY);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = floor;
            }
        }
        return best;
    }
    private static String firstNonBlank(String first, String second) {
        String value = ElevatorHelpers.nonBlank(first);
        return value != null ? value : ElevatorHelpers.nonBlank(second);
    }
    private static ElevatorContactBlockEntity currentFloor(List<ElevatorContactBlockEntity> contacts) {
        for (ElevatorContactBlockEntity contact : contacts) {
            String currentName = ElevatorHelpers.nonBlank(contact.lastReportedCurrentFloor);
            if (currentName == null) {
                continue;
            }
            if (currentName.equalsIgnoreCase(ElevatorHelpers.nonBlank(contact.shortName))
                    || currentName.equalsIgnoreCase(ElevatorHelpers.nonBlank(contact.longName))) {
                return contact;
            }
        }
        return null;
    }
    private static Snapshot empty(ElevatorContactBlockEntity contact) {
        BlockPos pos = contact.getBlockPos();
        Map<String, Object> state = new HashMap<>();
        state.put("modName", "CC:LiftLink");
        state.put("role", "contact");
        state.put("blockX", pos.getX());
        state.put("blockY", pos.getY());
        state.put("blockZ", pos.getZ());
        return new Snapshot(state, List.of(), null, null, 0.0, null, null, false);
    }
    private static Snapshot failure(ElevatorContactBlockEntity contact, String status, @Nullable Throwable error) {
        BlockPos pos = contact.getBlockPos();
        Map<String, Object> state = new HashMap<>();
        state.put("modName", "CC:LiftLink");
        state.put("role", "contact");
        state.put("status", status);
        state.put("blockX", pos.getX());
        state.put("blockY", pos.getY());
        state.put("blockZ", pos.getZ());
        if (error != null) {
            state.put("error", error.toString());
        }
        return new Snapshot(state, List.of(), null, null, 0.0, null, null, false);
    }
}
