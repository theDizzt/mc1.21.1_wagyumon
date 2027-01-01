package com.wagyumon.feature.furniture;

import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A single persistent, non-colliding entity per cable or suspension span. */
public final class BridgeCable extends Entity {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("wagyumon", "bridge_rope");
    public static final EntityType<BridgeCable> TYPE = EntityType.Builder.<BridgeCable>of(BridgeCable::new, MobCategory.MISC)
            .sized(.1f, .1f).clientTrackingRange(8).fireImmune().noSummon().build(ID.toString());
    private static final EntityDataAccessor<CompoundTag> DATA = SynchedEntityData.defineId(BridgeCable.class, EntityDataSerializers.COMPOUND_TAG);
    static final Item ROPE = new Item(new Item.Properties());
    private record Anchor(ResourceLocation dimension, BlockPos pos, Direction face, Vec3 point, int rails) {}
    private static final Map<Player, Anchor> starts = new WeakHashMap<>();

    private BridgeCable(EntityType<BridgeCable> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static void register() {
        LongCables.register();
        Registry.register(BuiltInRegistries.ENTITY_TYPE, ID, TYPE);
        Registry.register(BuiltInRegistries.ITEM, ID, ROPE);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(items -> items.accept(ROPE));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            var stack = player.getItemInHand(hand);
            if (!stack.is(ROPE) || player.isSpectator()) return InteractionResult.PASS;
            if (level.isClientSide) return InteractionResult.SUCCESS;
            var pos = hit.getBlockPos().immutable();
            if (!player.mayBuild() || !level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.getDirection(), stack))
                return InteractionResult.FAIL;
            var server = (net.minecraft.server.level.ServerLevel)level;
            var spans = LongCables.get(server);
            var first = starts.remove(player);
            var dimension = level.dimension().location();
            if (player.isShiftKeyDown()) {
                if (first != null) return tell(player, "로프 연결을 취소했습니다.");
                var span = spans.find(pos, null);
                if (span != null) {
                    var other = LongCables.pos(span, LongCables.pos(span,"A").equals(pos) ? "B" : "A");
                    if (!level.mayInteract(player, other)) return InteractionResult.FAIL;
                    spans.remove(server, span, pos, player.isCreative());
                    level.playSound(null,pos,SoundEvents.LEASH_KNOT_BREAK,SoundSource.BLOCKS,1f,1f);
                    return tell(player, "로프를 풀었습니다.");
                }
                var links = level.getEntitiesOfClass(BridgeCable.class, new AABB(pos).inflate(34),
                        link -> link.anchor("A").equals(pos) || link.anchor("B").equals(pos));
                for (var link : links) {
                    var other = link.anchor("A").equals(pos) ? link.anchor("B") : link.anchor("A");
                    if (!level.mayInteract(player, other)) continue;
                    link.detach(player.isCreative());
                    return tell(player, "로프를 풀었습니다.");
                }
                return tell(player, "이곳에 묶인 로프가 없습니다.");
            }
            var block = level.getBlockState(pos);
            var point = block.is(BlockTags.FENCES) ? Vec3.atBottomCenterOf(pos).add(0, .82, 0) : hit.getLocation();
            if (first == null || !first.dimension.equals(dimension)) {
                starts.put(player, new Anchor(dimension, pos, hit.getDirection(), point, railMask(block)));
                return tell(player, "로프 시작점 · 연결할 블록을 우클릭하세요.");
            }
            var a = first.pos;
            if (a.equals(pos)) return tell(player, "로프 연결을 취소했습니다.");
            if (!level.mayInteract(player, a) || !player.mayUseItemAt(a, first.face, stack)
                    || (level.hasChunkAt(a) && level.getBlockState(a).isAir()))
                return tell(player, "로프 시작점을 확인하세요.");
            var saved = spans.find(pos,a);
            if (saved != null) {
                var data = saved.copy();
                int mode = cycle(data);
                spans.put(data);
                return tensionMessage(player, mode);
            }
            var existing = level.getEntitiesOfClass(BridgeCable.class, new AABB(pos).inflate(34), link ->
                    (link.anchor("A").equals(a) && link.anchor("B").equals(pos)) ||
                    (link.anchor("B").equals(a) && link.anchor("A").equals(pos)));
            if (!existing.isEmpty()) {
                var link = existing.getFirst();
                var data = link.entityData.get(DATA).copy();
                int mode = cycle(data);
                link.entityData.set(DATA, data);
                return tensionMessage(player,mode);
            }
            var tag = new CompoundTag();
            tag.putLong("A", a.asLong());
            tag.putLong("B", pos.asLong());
            tag.putBoolean("Paid", !player.isCreative());
            boolean local = a.distSqr(pos) <= 32 * 32 && level.hasChunkAt(a);
            int rails = local ? span(level, a, pos) : longSpan(level, a, pos, first.rails);
            tag.putInt("Rails", rails);
            putPoint(tag, "From", first.point);
            putPoint(tag, "To", point);
            if (local) {
                var cable = fromData(level,tag);
                cable.setPos(Vec3.atCenterOf(a).lerp(Vec3.atCenterOf(pos), .5));
                if (!level.addFreshEntity(cable)) return InteractionResult.FAIL;
            } else {
                tag.putString("Dimension", dimension.toString());
                spans.put(tag);
            }
            stack.consume(1, player);
            level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 1f, 1f);
            return tell(player, rails == 0 ? "로프를 연결했습니다." : "현수교 케이블과 지지줄을 설치했습니다.");
        });
    }

    public static BridgeCable fromData(Level level, CompoundTag tag) {
        var cable = new BridgeCable(TYPE,level);
        cable.entityData.set(DATA, tag);
        return cable;
    }
    private static int cycle(CompoundTag data) {
        int mode = (data.getInt("Tension") + 1) % 3;
        data.putInt("Tension", mode);
        return mode;
    }
    private static InteractionResult tensionMessage(Player player, int mode) {
        return tell(player, "로프 장력 · " + switch (mode) {
            case 1 -> "팽팽하게";
            case 2 -> "느슨하게";
            default -> "보통";
        });
    }
    private static int railMask(net.minecraft.world.level.block.state.BlockState s) {
        if (!(s.getBlock() instanceof RopeBridge)) return 0;
        int mask = (s.getValue(RopeBridge.NEG) ? 1 : 0) | (s.getValue(RopeBridge.POS) ? 2 : 0);
        return s.getValue(RopeBridge.AXIS) == Direction.Axis.X ? mask : mask << 2;
    }
    static int railsAt(Level level, BlockPos p, BlockPos a, BlockPos b) {
        return (railMask(level.getBlockState(p)) >> (a.getX() == b.getX() ? 2 : 0)) & 3;
    }
    private static int longSpan(Level level, BlockPos a, BlockPos b, int mask) {
        if (a.getY() != b.getY() || (a.getX() != b.getX() && a.getZ() != b.getZ())) return 0;
        int rails = level.hasChunkAt(a) ? railsAt(level,a,a,b) : (mask >> (a.getX() == b.getX() ? 2 : 0)) & 3;
        rails &= railsAt(level,b,a,b);
        if (rails == 0) return 0;
        for (var p : BlockPos.betweenClosed(a,b)) {
            if (!level.hasChunkAt(p)) break;
            rails &= railsAt(level,p,a,b);
            if (rails == 0) break;
        }
        return rails;
    }

    private static InteractionResult tell(Player player, String text) {
        player.displayClientMessage(Component.literal(text), true);
        return InteractionResult.SUCCESS;
    }

    // Only rails on the outside of a continuous straight deck receive hangers.
    private static int span(Level level, BlockPos a, BlockPos b) {
        if (a.getY() != b.getY() || (a.getX() != b.getX() && a.getZ() != b.getZ())) return 0;
        var axis = a.getX() == b.getX() ? Direction.Axis.Z : Direction.Axis.X;
        int rails = 3;
        for (var pos : BlockPos.betweenClosed(a, b)) {
            if (!level.hasChunkAt(pos)) return 0;
            var s = level.getBlockState(pos);
            if (!(s.getBlock() instanceof RopeBridge) || s.getValue(RopeBridge.AXIS) != axis) return 0;
            if (!s.getValue(RopeBridge.NEG)) rails &= ~1;
            if (!s.getValue(RopeBridge.POS)) rails &= ~2;
        }
        return rails;
    }

    private static void putPoint(CompoundTag tag, String key, Vec3 point) {
        tag.putDouble(key + "X", point.x);
        tag.putDouble(key + "Y", point.y);
        tag.putDouble(key + "Z", point.z);
    }
    public View view() { return new View(entityData.get(DATA)); }
    public BlockPos anchor(String key) { return LongCables.pos(entityData.get(DATA),key); }
    public int rails() { return entityData.get(DATA).getInt("Rails"); }
    public record View(CompoundTag tag) {
        public Vec3 point(String key) {
            return new Vec3(tag.getDouble(key + "X"), tag.getDouble(key + "Y"), tag.getDouble(key + "Z"));
        }
        public BlockPos anchor(String key) { return LongCables.pos(tag,key); }
        public int rails() { return tag.getInt("Rails"); }
        public double sagFactor() {
            return switch (tag.getInt("Tension")) {
                case 1 -> .12;
                case 2 -> 1.6;
                default -> 1;
            };
        }
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(DATA, new CompoundTag()); }
    @Override protected void readAdditionalSaveData(CompoundTag tag) { entityData.set(DATA, tag.getCompound("Cable")); }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.put("Cable", entityData.get(DATA).copy()); }

    private void detach(boolean creative) {
        if (!creative && entityData.get(DATA).getBoolean("Paid")) spawnAtLocation(ROPE);
        playSound(SoundEvents.LEASH_KNOT_BREAK, 1f, 1f);
        discard();
    }
    @Override public void tick() {
        super.tick();
        if (level().isClientSide || tickCount % 20 != 0) return;
        var a = anchor("A");
        var b = anchor("B");
        if (a.equals(b)) { discard(); return; }
        if (!level().hasChunkAt(a) || !level().hasChunkAt(b)) return;
        if (level().getBlockState(a).isAir() || level().getBlockState(b).isAir()) detach(false);
        else if (rails() != 0) {
            for (var pos : BlockPos.betweenClosed(a, b)) if (!level().hasChunkAt(pos)) return;
            if (span(level(), a, b) != rails()) detach(false);
        }
    }
}
