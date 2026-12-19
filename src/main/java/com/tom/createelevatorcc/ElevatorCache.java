package com.tom.createelevatorcc;

import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlockEntity;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class ElevatorCache {
    public record Snapshot(Map<String, Object> state, List<Map<String, Object>> floors,
                           Map<String, Object> nearest, Double cabY, Double speed,
                           Double offset, Integer targetY, boolean moving) {
    }

    private static final class Entry {
        volatile Snapshot snapshot;
        volatile long lastAccess;
        volatile boolean hadFloors;
        final AtomicInteger attached = new AtomicInteger();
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
                } catch (LuaException | RuntimeException ignored) {
                }
                snapshot = entry.snapshot;
                if (snapshot != null && !snapshot.floors().isEmpty()) break;
            }
        }
        return snapshot != null ? snapshot : empty(contact);
    }

    private static Entry entry(ElevatorContactBlockEntity contact) {
        synchronized (ENTRIES) {
            return ENTRIES.computeIfAbsent(contact, k -> new Entry());
        }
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
                entry.snapshot = empty(contact);
                return;
            }
            ElevatorPulleyBlockEntity pulley = ElevatorHelpers.resolvePulley(level, contact.getBlockPos());
            List<ElevatorContactBlockEntity> contacts = ElevatorHelpers.getSortedContacts(level, column);
            ElevatorContactBlockEntity current = currentFloor(contacts);
            Integer columnTargetY = column.isTargetAvailable() ? column.getTargetedYLevel() : null;
            Integer currentTargetY = ElevatorHelpers.getCurrentTargetY(level, pulley);
            Integer targetY = currentTargetY != null ? currentTargetY : columnTargetY;
            Double speed = pulley != null ? (double) pulley.getMovementSpeed() : 0.0;
            Double offset = ElevatorHelpers.getCurrentOffset(pulley);
            Double cabY = ElevatorHelpers.getCurrentCabY(level, pulley);
            if (cabY == null && current != null) cabY = (double) current.getBlockPos().getY();
            boolean moving = pulley != null ? Math.abs(speed) > 0.0001
                    : targetY != null && current != null && targetY.intValue() != current.getBlockPos().getY();

            BlockPos pos = contact.getBlockPos();
            Map<String, Object> state = new HashMap<>();
            state.put("modName", "CC:LiftLink");
            state.put("role", "contact");
            state.put("active", column.isActive());
            state.put("targetAvailable", column.isTargetAvailable());
            state.put("targetY", targetY);
            state.put("currentTargetY", currentTargetY);
            state.put("speed", speed);
            state.put("offset", offset);
            state.put("cabY", cabY);
            state.put("moving", moving);
            state.put("floorCount", contacts.size());
            state.put("blockX", pos.getX());
            state.put("blockY", pos.getY());
            state.put("blockZ", pos.getZ());
            state.put("hasPulley", pulley != null);
            state.put("trackingMode", pulley != null ? "live_pulley" : "single_contact");
            state.put("currentFloorName", current != null ? ElevatorHelpers.bestFloorName(current) : null);
            state.put("currentFloorY", current != null ? current.getBlockPos().getY() : null);

            List<Map<String, Object>> floors = new ArrayList<>();
            for (ElevatorContactBlockEntity floor : contacts) {
                Map<String, Object> row = new HashMap<>();
                row.put("y", floor.getBlockPos().getY());
                row.put("shortName", floor.shortName);
                row.put("longName", floor.longName);
                row.put("name", ElevatorHelpers.bestFloorName(floor));
                row.put("currentFloorName", ElevatorHelpers.nonBlank(floor.lastReportedCurrentFloor));
                row.put("isTarget", targetY != null && targetY.intValue() == floor.getBlockPos().getY());
                row.put("isCurrent", current != null && current.getBlockPos().equals(floor.getBlockPos()));
                floors.add(row);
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
            }

            if (!floors.isEmpty()) entry.hadFloors = true;
            entry.snapshot = new Snapshot(state, floors, nearest, cabY, speed, offset, targetY, moving);
        } catch (RuntimeException e) {
            entry.snapshot = empty(contact);
        }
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
}
