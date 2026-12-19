package com.tom.createelevatorcc;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ControlledContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorColumn.ColumnCoords;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlock;
import com.simibubi.create.content.contraptions.elevator.ElevatorContactBlockEntity;
import com.simibubi.create.content.contraptions.elevator.ElevatorContraption;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
public final class ElevatorHelpers {
    public static final String SUB_ELEVATORS_MOD_ID = "subelevators";
    public record CabinInfo(@Nullable Double cabY, @Nullable Integer targetY, @Nullable Integer minY,
                            @Nullable Integer maxY, @Nullable UUID cabinId, @Nullable BlockPos plotAnchor,
                            boolean driving, List<CompatFloor> floors) {
    }
    public record CompatFloor(int y, String shortName, String longName) {
    }
    private static final Field CONTROLLER_POS_FIELD;
    static {
        Field field = null;
        try {
            field = ControlledContraptionEntity.class.getDeclaredField("controllerPos");
            field.setAccessible(true);
        } catch (ReflectiveOperationException ignored) {
        }
        CONTROLLER_POS_FIELD = field;
    }
    private ElevatorHelpers() {
    }
    public static boolean hasSubElevators() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(SUB_ELEVATORS_MOD_ID);
    }
    @Nullable
    public static CabinInfo subElevatorCabinInfo(Level level, @Nullable ElevatorPulleyBlockEntity pulley) {
        if (pulley == null || !hasSubElevators()) return null;
        try {
            return SubElevatorsCompat.cabinInfo(level, pulley);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
    @Nullable
    public static Boolean subElevatorCallToY(Level level, ElevatorColumn column,
                                             @Nullable ElevatorPulleyBlockEntity pulley, int y) {
        if (!hasSubElevators()) return null;
        try {
            return SubElevatorsCompat.callToY(level, column, pulley, y);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
    @Nullable
    public static ElevatorPulleyBlockEntity subElevatorMainPulley(Level level, @Nullable ElevatorPulleyBlockEntity pulley) {
        if (pulley == null || !hasSubElevators()) return null;
        try {
            return SubElevatorsCompat.mainPulley(level, pulley);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
    public static void subElevatorMirrorTarget(Level level, BlockPos origin, int y) {
        if (!hasSubElevators()) return;
        try {
            ElevatorPulleyBlockEntity pulley = resolvePulley(level, origin);
            SubElevatorsCompat.mirrorTarget(level, pulley, y);
        } catch (LinkageError | RuntimeException ignored) {
        }
    }
    @Nullable
    public static Map<String, Object> subElevatorDiagnostics(Level level, @Nullable ElevatorPulleyBlockEntity pulley) {
        if (pulley == null || !hasSubElevators()) return null;
        try {
            return SubElevatorsCompat.diagnostics(level, pulley);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
    public static Map<String, Object> diagnostics(Level level, BlockPos pos) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("mod", "CC:LiftLink");
        map.put("pos", pos.toShortString());
        map.put("gameTime", level.getGameTime());
        ColumnCoords contactCoords = ElevatorContactBlock.getColumnCoords(level, pos);
        if (contactCoords != null) {
            map.put("contactColumnX", contactCoords.x());
            map.put("contactColumnZ", contactCoords.z());
            map.put("contactColumnSide", contactCoords.side().getName());
        }
        ElevatorColumn column = resolveColumn(level, pos);
        map.put("columnResolved", column != null);
        if (column != null) {
            map.put("columnActive", column.isActive());
            map.put("columnTargetAvailable", column.isTargetAvailable());
            map.put("columnTargetY", column.isTargetAvailable() ? column.getTargetedYLevel() : null);
            List<Integer> contactYs = new ArrayList<>();
            for (ElevatorContactBlockEntity contact : getSortedContacts(level, column)) {
                contactYs.add(contact.getBlockPos().getY());
            }
            map.put("contactYs", contactYs);
        }
        ElevatorPulleyBlockEntity pulley = resolvePulley(level, pos);
        map.put("pulleyPos", pulley != null ? pulley.getBlockPos().toShortString() : null);
        map.put("pulleyClass", pulley != null ? pulley.getClass().getName() : null);
        map.put("pulleyOffset", pulley != null ? (double) pulley.offset : null);
        map.put("hasContraption", hasAttachedContraption(pulley));
        map.put("subElevatorsLoaded", hasSubElevators());
        Map<String, Object> sub = subElevatorDiagnostics(level, pulley);
        if (sub != null) map.putAll(sub);
        return map;
    }
    public static boolean hasAttachedContraption(@Nullable ElevatorPulleyBlockEntity pulley) {
        return pulley != null && pulley.getAttachedContraption() != null;
    }
    public static ElevatorColumn resolveColumn(Level level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ElevatorPulleyBlockEntity pulley) {
            ElevatorColumn fromContraption = resolveColumnFromPulley(level, pulley);
            if (fromContraption != null) return fromContraption;
            Map<ColumnCoords, ElevatorColumn> loaded = ElevatorColumn.LOADED_COLUMNS.get(level);
            if (loaded != null) {
                for (Map.Entry<ColumnCoords, ElevatorColumn> entry : loaded.entrySet()) {
                    ColumnCoords coords = entry.getKey();
                    if (coords.x() == pos.getX() && coords.z() == pos.getZ()) {
                        ElevatorColumn column = entry.getValue();
                        column.gatherAll();
                        if (!column.getContacts().isEmpty()) return column;
                    }
                }
            }
            return null;
        }
        ColumnCoords coords = null;
        if (be instanceof ElevatorContactBlockEntity contact && contact.columnCoords != null) coords = contact.columnCoords;
        if (coords == null) coords = ElevatorContactBlock.getColumnCoords(level, pos);
        if (coords == null) return null;
        ElevatorColumn column = ElevatorColumn.getOrCreate(level, coords);
        if (column.getContacts().isEmpty()) {
            column.gatherAll();
            scanContacts(level, column, coords);
        }
        if (be instanceof ElevatorContactBlockEntity contact) contact.columnCoords = coords;
        return column;
    }
    private static void scanContacts(Level level, ElevatorColumn column, ColumnCoords coords) {
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        for (int y = minY; y < maxY; y++) {
            BlockEntity be = level.getBlockEntity(new BlockPos(coords.x(), y, coords.z()));
            if (be instanceof ElevatorContactBlockEntity) {
                column.add(be.getBlockPos());
            }
        }
    }
    private static ElevatorColumn resolveColumnFromPulley(Level level, ElevatorPulleyBlockEntity pulley) {
        AbstractContraptionEntity attached = pulley.getAttachedContraption();
        if (!(attached instanceof ControlledContraptionEntity controlled)) return null;
        Contraption contraption = controlled.getContraption();
        if (!(contraption instanceof ElevatorContraption elevatorContraption)) return null;
        ColumnCoords coords = elevatorContraption.getGlobalColumn();
        if (coords == null) return null;
        ElevatorColumn column = ElevatorColumn.getOrCreate(level, coords);
        if (column.getContacts().isEmpty()) {
            column.gatherAll();
            scanContacts(level, column, coords);
        }
        return column;
    }
    private static ColumnCoords resolveCoords(Level level, BlockPos pos, ElevatorColumn column) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ElevatorContactBlockEntity contact && contact.columnCoords != null) return contact.columnCoords;
        ColumnCoords coords = ElevatorContactBlock.getColumnCoords(level, pos);
        if (coords != null) return coords;
        if (column != null && !column.getContacts().isEmpty()) {
            BlockPos first = column.getContacts().iterator().next();
            BlockEntity firstBe = level.getBlockEntity(first);
            if (firstBe instanceof ElevatorContactBlockEntity contact && contact.columnCoords != null) return contact.columnCoords;
            return ElevatorContactBlock.getColumnCoords(level, first);
        }
        return null;
    }
    private static BlockPos getControllerPos(ControlledContraptionEntity controlled) {
        if (CONTROLLER_POS_FIELD == null) return null;
        try {
            Object value = CONTROLLER_POS_FIELD.get(controlled);
            return value instanceof BlockPos pos ? pos : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
    private static ElevatorPulleyBlockEntity resolvePulleyFromEntities(Level level, ColumnCoords coords) {
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        AABB box = new AABB(coords.x() - 4, minY, coords.z() - 4, coords.x() + 5, maxY, coords.z() + 5);
        for (ControlledContraptionEntity controlled : level.getEntitiesOfClass(ControlledContraptionEntity.class, box)) {
            Contraption contraption = controlled.getContraption();
            if (!(contraption instanceof ElevatorContraption elevatorContraption)) continue;
            ColumnCoords global = elevatorContraption.getGlobalColumn();
            if (global == null || global.x() != coords.x() || global.z() != coords.z()) continue;
            BlockPos controllerPos = getControllerPos(controlled);
            if (controllerPos == null) continue;
            BlockEntity be = level.getBlockEntity(controllerPos);
            if (be instanceof ElevatorPulleyBlockEntity pulley) return pulley;
        }
        return null;
    }
    private static ElevatorPulleyBlockEntity scanForPulley(Level level, ColumnCoords coords, int chunkRadius) {
        ElevatorPulleyBlockEntity known = null;
        ElevatorPulleyBlockEntity unknown = null;
        ChunkPos center = new ChunkPos(coords.x() >> 4, coords.z() >> 4);
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = center.x + dx;
                int cz = center.z + dz;
                if (!level.getChunkSource().hasChunk(cx, cz)) continue;
                ChunkAccess chunk = level.getChunk(cx, cz);
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    if (!(level.getBlockEntity(pos) instanceof ElevatorPulleyBlockEntity pulley)) continue;
                    Boolean match = pulleyDrivesColumn(pulley, coords);
                    if (match == Boolean.TRUE) {
                        if (known == null) known = pulley;
                    } else if (match == null && unknown == null
                            && Math.abs(pos.getX() - coords.x()) <= 2 && Math.abs(pos.getZ() - coords.z()) <= 2) {
                        unknown = pulley;
                    }
                }
            }
        }
        return known != null ? known : unknown;
    }
    private static Boolean pulleyDrivesColumn(ElevatorPulleyBlockEntity pulley, ColumnCoords coords) {
        if (hasSubElevators()) {
            try {
                Boolean sub = SubElevatorsCompat.drivesColumn(pulley, coords);
                if (sub != null) return sub;
            } catch (LinkageError | RuntimeException ignored) {
            }
        }
        AbstractContraptionEntity attached = pulley.getAttachedContraption();
        if (attached instanceof ControlledContraptionEntity controlled
                && controlled.getContraption() instanceof ElevatorContraption ec) {
            ColumnCoords global = ec.getGlobalColumn();
            if (global != null) return global.x() == coords.x() && global.z() == coords.z();
        }
        return null;
    }
    private record PulleyKey(net.minecraft.resources.ResourceKey<Level> dimension, int x, int z) {
    }
    private static final class PulleyEntry {
        BlockPos pos;
        long retryAt;
    }
    private static final Map<PulleyKey, PulleyEntry> PULLEY_CACHE = new HashMap<>();
    private static final long PULLEY_RETRY_TICKS = 20;
    public static ElevatorPulleyBlockEntity resolvePulley(Level level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof ElevatorPulleyBlockEntity pulley) return pulley;
        ElevatorColumn column = resolveColumn(level, pos);
        if (column == null) return null;
        ColumnCoords coords = resolveCoords(level, pos, column);
        if (coords == null) return null;
        PulleyKey key = new PulleyKey(level.dimension(), coords.x(), coords.z());
        long now = ElevatorCache.now();
        PulleyEntry entry = PULLEY_CACHE.get(key);
        if (entry != null && entry.pos != null) {
            if (level.getBlockEntity(entry.pos) instanceof ElevatorPulleyBlockEntity cached) {
                ElevatorPulleyBlockEntity main = subElevatorMainPulley(level, cached);
                ElevatorPulleyBlockEntity use = main != null ? main : cached;
                if (pulleyDrivesColumn(use, coords) != Boolean.FALSE) {
                    entry.pos = use.getBlockPos();
                    return use;
                }
            }
            entry.pos = null;
        }
        if (entry != null && now < entry.retryAt) return null;
        ElevatorPulleyBlockEntity pulley = resolvePulleyFromEntities(level, coords);
        if (pulley == null) pulley = scanForPulley(level, coords, 2);
        if (pulley != null) {
            ElevatorPulleyBlockEntity main = subElevatorMainPulley(level, pulley);
            if (main != null) pulley = main;
        }
        if (entry == null) {
            entry = new PulleyEntry();
            PULLEY_CACHE.put(key, entry);
        }
        if (pulley != null) {
            entry.pos = pulley.getBlockPos();
            entry.retryAt = 0;
        } else {
            entry.retryAt = now + PULLEY_RETRY_TICKS;
        }
        return pulley;
    }
    public static List<ElevatorContactBlockEntity> getSortedContacts(Level level, ElevatorColumn column) {
        List<ElevatorContactBlockEntity> result = new ArrayList<>();
        for (BlockPos contactPos : column.getContacts()) {
            BlockEntity be = level.getBlockEntity(contactPos);
            if (be instanceof ElevatorContactBlockEntity contact) result.add(contact);
        }
        result.sort(Comparator.comparingInt(c -> c.getBlockPos().getY()));
        return result;
    }
    public static ElevatorContactBlockEntity findContactByY(Level level, ElevatorColumn column, int y) {
        for (ElevatorContactBlockEntity contact : getSortedContacts(level, column)) if (contact.getBlockPos().getY() == y) return contact;
        return null;
    }
    public static ElevatorContactBlockEntity findContactByName(Level level, ElevatorColumn column, String name) {
        String wanted = name.trim();
        for (ElevatorContactBlockEntity contact : getSortedContacts(level, column)) {
            if (wanted.equalsIgnoreCase(contact.shortName) || wanted.equalsIgnoreCase(contact.longName)) return contact;
        }
        return null;
    }
    public static ElevatorContactBlockEntity findCurrentFloorContact(Level level, ElevatorColumn column) {
        for (ElevatorContactBlockEntity contact : getSortedContacts(level, column)) {
            String currentName = nonBlank(contact.lastReportedCurrentFloor);
            if (currentName == null) continue;
            if (currentName.equalsIgnoreCase(nonBlank(contact.shortName)) || currentName.equalsIgnoreCase(nonBlank(contact.longName))) return contact;
        }
        return null;
    }
    public static ElevatorContactBlockEntity findBestContactForCabY(Level level, ElevatorColumn column, Double cabY) {
        return findBestContact(getSortedContacts(level, column), cabY);
    }
    public static ElevatorContactBlockEntity findBestContact(List<ElevatorContactBlockEntity> contacts, Double cabY) {
        if (cabY == null) return null;
        ElevatorContactBlockEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (ElevatorContactBlockEntity contact : contacts) {
            double distance = Math.abs(contact.getBlockPos().getY() - cabY);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = contact;
            }
        }
        return best;
    }
    public static boolean callTo(Level level, ElevatorColumn column, ElevatorContactBlockEntity target) {
        if (target == null) return false;
        BlockState state = target.getBlockState();
        if (!(state.getBlock() instanceof ElevatorContactBlock block)) return false;
        block.callToContactAndUpdate(column, state, level, target.getBlockPos(), false);
        return true;
    }
    public static boolean callToArbitraryY(Level level, ElevatorColumn column, BlockPos originPos, int y) {
        ElevatorPulleyBlockEntity pulley = resolvePulley(level, originPos);
        if (pulley == null) return false;
        AbstractContraptionEntity attached = pulley.getAttachedContraption();
        if (!(attached instanceof ControlledContraptionEntity controlled)) return false;
        if (!(controlled.getContraption() instanceof ElevatorContraption contraption)) return false;
        if (contraption.isTargetUnreachable(y)) return false;
        column.target(y);
        column.markDirty();
        return true;
    }
    public static Integer getCurrentTargetY(Level level, ElevatorPulleyBlockEntity pulley) {
        if (pulley == null) return null;
        AbstractContraptionEntity attached = pulley.getAttachedContraption();
        if (!(attached instanceof ControlledContraptionEntity controlled)) return null;
        if (!(controlled.getContraption() instanceof ElevatorContraption contraption)) return null;
        return contraption.getCurrentTargetY(level);
    }
    public static Double getCurrentOffset(ElevatorPulleyBlockEntity pulley) {
        return pulley == null ? null : (double) pulley.offset;
    }
    public static Double getCurrentCabY(Level level, ElevatorPulleyBlockEntity pulley) {
        if (pulley == null) return null;
        AbstractContraptionEntity attached = pulley.getAttachedContraption();
        if (!(attached instanceof ControlledContraptionEntity controlled)) return null;
        if (!(controlled.getContraption() instanceof ElevatorContraption contraption)) return null;
        double offset = pulley.offset;
        return pulley.getBlockPos().getY() + contraption.getContactYOffset() - 1.0 - offset;
    }
    public static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
    public static String bestFloorName(ElevatorContactBlockEntity contact) {
        return Objects.requireNonNullElse(nonBlank(contact.shortName), nonBlank(contact.longName));
    }
}
