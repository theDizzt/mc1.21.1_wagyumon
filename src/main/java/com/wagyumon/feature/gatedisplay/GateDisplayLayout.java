package com.wagyumon.feature.gatedisplay;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Unrolls connected display panels into one flat strip, like a ribbon laid along their faces.
 *
 * <p>Each panel shows the 1×1 face on its FACING side. Seen from the front, the strip continues to the panel's right
 * (R = facing turned counter-clockwise) in one of these ways, each also allowed one block up or down (stairs):
 * <ul>
 *   <li>straight: the block to the right, same facing — next column</li>
 *   <li>inner corner: right and one forward, facing back towards it — next column</li>
 *   <li>outer corner around this block: the block behind, facing R. This block's right side face is drawn as an extra
 *       "bridge" column, so the text wraps around the corner — two columns on</li>
 *   <li>outer corner around the next block: the block to the right, facing R. Its side face towards us is the bridge</li>
 * </ul>
 * Panels stacked straight up or down with the same facing share a column and add rows. Columns are u = 0..width-1 from
 * left to right; within a column the rows start at its lowest panel, so a stepped display carries the text up and down.
 * The text lane is as tall as the shortest column ({@link #rows}).
 */
public final class GateDisplayLayout {
    public static final int MAX_BLOCKS = 1024;
    private static final int[] DY = {0, 1, -1};
    private static volatile int version;

    /** Called whenever a panel is added or removed, so cached layouts are rebuilt. */
    public static void changed() { version++; }
    public static int version() { return version; }

    /** One 1×1 face of the strip, drawn by the block entity at [owner] on its [direction] side. */
    public record Face(BlockPos owner, Direction direction, int u, int y, boolean bridge) {}
    private record Link(BlockPos pos, int step, BlockPos bridgeOwner, Direction bridgeDirection) {}
    private record BridgeKey(BlockPos owner, Direction direction) {}

    public final List<Face> faces;
    public final int width, rows;
    /** The panel whose settings the display shows: leftmost column, top row. */
    public final BlockPos leader;
    private final int[] base;
    private final Map<BlockPos, List<Face>> byOwner;

    private GateDisplayLayout(List<Face> faces, int width, int rows, int[] base, BlockPos leader) {
        this.faces = faces; this.width = width; this.rows = rows; this.base = base; this.leader = leader;
        Map<BlockPos, List<Face>> map = new HashMap<>();
        for (Face face : faces) map.computeIfAbsent(face.owner(), k -> new ArrayList<>(2)).add(face);
        this.byOwner = map;
    }

    /** Faces drawn by the panel at [pos] (its screen, plus a corner bridge when it has one). */
    public List<Face> facesOf(BlockPos pos) { return byOwner.getOrDefault(pos, List.of()); }
    /** Every panel of the display. */
    public Set<BlockPos> owners() { return byOwner.keySet(); }
    /** Row of the face within its column, 0 = bottom. Rows at or above {@link #rows} are outside the text lane. */
    public int row(Face face) { return face.y() - base[face.u()]; }

    public static Direction facing(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(GateDisplays.BLOCK) ? state.getValue(GateDisplayBlock.FACING) : null;
    }
    /** A bridge face is only drawn where nothing solid covers that side. */
    private static boolean open(BlockGetter level, BlockPos pos) { return !level.getBlockState(pos).canOcclude(); }

    /** The panel that continues the strip to the right of [p] (facing [f]), or null. */
    private static Link right(BlockGetter level, BlockPos p, Direction f) {
        Direction r = f.getCounterClockWise();
        for (int dy : DY) {
            BlockPos q = p.relative(r).above(dy);
            if (facing(level, q) == f) return new Link(q, 1, null, null);
        }
        for (int dy : DY) {
            BlockPos q = p.relative(r).relative(f).above(dy);
            if (facing(level, q) == f.getClockWise()) return new Link(q, 1, null, null);
        }
        for (int dy : DY) {
            BlockPos q = p.relative(f.getOpposite()).above(dy);
            if (facing(level, q) == r && open(level, p.relative(r))) return new Link(q, 2, p, r);
        }
        for (int dy : DY) {
            BlockPos q = p.relative(r).above(dy);
            if (facing(level, q) == r && open(level, q.relative(f))) return new Link(q, 2, q, f);
        }
        return null;
    }

    /** The display that the panel at [start] belongs to (at most {@link #MAX_BLOCKS} panels). */
    public static GateDisplayLayout of(BlockGetter level, BlockPos start) {
        Map<BlockPos, Integer> columns = new LinkedHashMap<>();
        Map<BridgeKey, Face> bridges = new LinkedHashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        if (facing(level, start) != null) { columns.put(start.immutable(), 0); queue.add(start.immutable()); }
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            int u = columns.get(p);
            Direction f = facing(level, p);
            if (f == null) continue;
            Link next = right(level, p, f);
            if (next != null) {
                visit(columns, queue, next.pos(), u + next.step());
                bridge(bridges, next, u);
            }
            // Panels whose right-hand neighbour is p sit to its left.
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dy == 0 && dz == 0) continue;
                BlockPos c = p.offset(dx, dy, dz);
                Direction cf = facing(level, c);
                if (cf == null) continue;
                Link link = right(level, c, cf);
                if (link == null || !link.pos().equals(p)) continue;
                visit(columns, queue, c, u - link.step());
                bridge(bridges, link, columns.get(c));
            }
            for (BlockPos v : new BlockPos[]{p.above(), p.below()}) {
                if (facing(level, v) == f) visit(columns, queue, v, u);
            }
        }

        List<Face> raw = new ArrayList<>();
        for (Map.Entry<BlockPos, Integer> e : columns.entrySet())
            raw.add(new Face(e.getKey(), facing(level, e.getKey()), e.getValue(), e.getKey().getY(), false));
        raw.addAll(bridges.values());
        if (raw.isEmpty()) return new GateDisplayLayout(List.of(), 0, 0, new int[0], start.immutable());

        int min = raw.stream().mapToInt(Face::u).min().orElse(0);
        int width = raw.stream().mapToInt(Face::u).max().orElse(0) - min + 1;
        List<Face> faces = new ArrayList<>(raw.size());
        for (Face face : raw) faces.add(new Face(face.owner(), face.direction(), face.u() - min, face.y(), face.bridge()));

        // Each column's rows start at its lowest face; the lane is as tall as the shortest unbroken column.
        int[] base = new int[width];
        Arrays.fill(base, Integer.MAX_VALUE);
        Map<Integer, Set<Integer>> ys = new HashMap<>();
        for (Face face : faces) {
            base[face.u()] = Math.min(base[face.u()], face.y());
            ys.computeIfAbsent(face.u(), k -> new HashSet<>()).add(face.y());
        }
        int rows = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Set<Integer>> e : ys.entrySet()) {
            int count = 0;
            while (e.getValue().contains(base[e.getKey()] + count)) count++;
            rows = Math.min(rows, count);
        }
        BlockPos leader = faces.stream().filter(face -> !face.bridge())
                .min(Comparator.<Face>comparingInt(Face::u).thenComparing(Comparator.<Face>comparingInt(Face::y).reversed()))
                .map(Face::owner).orElse(start.immutable());
        return new GateDisplayLayout(List.copyOf(faces), width, Math.max(1, rows), base, leader);
    }

    private static void visit(Map<BlockPos, Integer> columns, ArrayDeque<BlockPos> queue, BlockPos pos, int u) {
        if (columns.size() >= MAX_BLOCKS || columns.containsKey(pos)) return;
        BlockPos key = pos.immutable();
        columns.put(key, u);
        queue.add(key);
    }

    /** Records the corner bridge of [link], one column right of the panel at column [leftU]. */
    private static void bridge(Map<BridgeKey, Face> bridges, Link link, Integer leftU) {
        if (link.bridgeOwner() == null || leftU == null) return;
        BlockPos owner = link.bridgeOwner().immutable();
        bridges.putIfAbsent(new BridgeKey(owner, link.bridgeDirection()),
                new Face(owner, link.bridgeDirection(), leftU + 1, owner.getY(), true));
    }
}
