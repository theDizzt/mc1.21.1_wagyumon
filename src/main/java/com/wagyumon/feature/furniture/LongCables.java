package com.wagyumon.feature.furniture;

import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

// Spans may cross unloaded chunks. Keep one record per dimension and sync by
// distance to the segment, independent of entity tracking at the midpoint.
public final class LongCables extends SavedData {
    public record Update(CompoundTag data) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("wagyumon","bridge_spans"));
        @Override public Type<Update> type() { return TYPE; }
    }
    private final Map<UUID, CompoundTag> links = new LinkedHashMap<>();
    private static final Map<ServerPlayer, Map<UUID, CompoundTag>> sent = new WeakHashMap<>();
    private static final Factory<LongCables> FACTORY = new Factory<>(LongCables::new, (tag, registries) -> {
        var data = new LongCables();
        for (var entry : tag.getList("Links", Tag.TAG_COMPOUND)) {
            var link = (CompoundTag)entry;
            data.links.put(link.getUUID("Id"),link);
        }
        return data;
    }, null);
    static LongCables get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "wagyumon_bridge_spans");
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        links.values().forEach(link -> list.add(link.copy()));
        tag.put("Links",list);
        return tag;
    }
    static void register() {
        PayloadTypeRegistry.playS2C().register(Update.TYPE, ByteBufCodecs.COMPOUND_TAG.map(Update::new, Update::data));
        ServerTickEvents.END_WORLD_TICK.register(level -> {
            if (level.getGameTime() % 10 == 0) get(level).refresh(level);
        });
    }
    static BlockPos pos(CompoundTag link, String key) { return BlockPos.of(link.getLong(key)); }
    CompoundTag find(BlockPos p, BlockPos other) {
        for (var link : links.values()) {
            var a = pos(link,"A");
            var b = pos(link,"B");
            if ((a.equals(p) && (other == null || b.equals(other))) ||
                (b.equals(p) && (other == null || a.equals(other)))) return link;
        }
        return null;
    }
    void put(CompoundTag link) {
        if (!link.hasUUID("Id")) link.putUUID("Id", UUID.randomUUID());
        links.put(link.getUUID("Id"), link);
        setDirty();
    }
    void remove(ServerLevel level, CompoundTag link, BlockPos at, boolean creative) {
        links.remove(link.getUUID("Id"));
        setDirty();
        if (!creative && link.getBoolean("Paid"))
            net.minecraft.world.level.block.Block.popResource(level, at.above(), new net.minecraft.world.item.ItemStack(BridgeCable.ROPE));
    }
    public static double fraction(Vec3 a, Vec3 b, Vec3 eye) {
        var delta = b.subtract(a);
        return Math.clamp(eye.subtract(a).dot(delta) / Math.max(1e-9, delta.lengthSqr()), 0d, 1d);
    }
    // Recheck the deck as players approach it, never loading chunks just to validate a span.
    private static BlockPos brokenDeck(ServerLevel level, BlockPos a, BlockPos b, int rails) {
        var start = Vec3.atCenterOf(a);
        var end = Vec3.atCenterOf(b);
        int length = a.distManhattan(b);
        int dx = Integer.compare(b.getX(),a.getX());
        int dz = Integer.compare(b.getZ(),a.getZ());
        for (var player : level.players()) {
            double t = fraction(start,end,player.position());
            if (player.distanceToSqr(start.lerp(end,t)) > 192 * 192) continue;
            int center = (int)(t * length);
            for (int i = Math.max(1,center-32); i <= Math.min(length-1,center+32); i++) {
                var p = a.offset(i*dx,0,i*dz);
                if (level.hasChunkAt(p) && (BridgeCable.railsAt(level,p,a,b) & rails) != rails) return p;
            }
        }
        return null;
    }
    private void refresh(ServerLevel level) {
        for (var link : List.copyOf(links.values())) {
            var a = pos(link,"A");
            var b = pos(link,"B");
            if (link.getInt("Rails") != 0) {
                var broken = brokenDeck(level,a,b,link.getInt("Rails"));
                if (broken != null) {
                    remove(level,link,broken,false);
                    continue;
                }
            }
            for (var p : List.of(a,b)) {
                if (level.hasChunkAt(p) && (level.getBlockState(p).isAir() ||
                        (link.getInt("Rails") != 0 && (BridgeCable.railsAt(level,p,a,b) & link.getInt("Rails")) != link.getInt("Rails")))) {
                    remove(level,link,p,false);
                    break;
                }
            }
        }
        for (var player : level.players()) {
            if (!ServerPlayNetworking.canSend(player, Update.TYPE)) continue;
            var known = sent.computeIfAbsent(player, ignored -> new HashMap<>());
            var nearby = new HashMap<UUID,CompoundTag>();
            for (var link : links.values()) {
                var a = Vec3.atCenterOf(pos(link,"A"));
                var b = Vec3.atCenterOf(pos(link,"B"));
                double t = fraction(a,b,player.position());
                if (player.distanceToSqr(a.lerp(b,t)) > 192 * 192) continue;
                nearby.put(link.getUUID("Id"),link);
            }
            known.keySet().removeIf(id -> {
                if (nearby.containsKey(id)) return false;
                var tag = new CompoundTag();
                tag.putUUID("Id",id);
                ServerPlayNetworking.send(player, new Update(tag));
                return true;
            });
            nearby.forEach((id,link) -> {
                if (known.put(id,link) != link) ServerPlayNetworking.send(player,new Update(link));
            });
        }
    }
}
