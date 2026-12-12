package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.UUID

/** S2C: NPC entity [entityId] is drawn as [kind] (pokemon / mob) [model]; kind "" = back to the normal NPC model. */
data class TrainerModelPayload(val entityId: Int, val kind: String, val model: String, val aspects: String, val pose: String = "stand") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TrainerModelPayload>("trainer_model")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TrainerModelPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TrainerModelPayload(buf.readVarInt(), buf.readUtf(16), buf.readUtf(128), buf.readUtf(160), buf.readUtf(16))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TrainerModelPayload) {
                buf.writeVarInt(value.entityId); buf.writeUtf(value.kind, 16); buf.writeUtf(value.model, 128); buf.writeUtf(value.aspects, 160); buf.writeUtf(value.pose, 16)
            }
        }
    }
}

/**
 * [01] Pokémon / mob bodies for trainer NPCs (symbol encounters, animal NPCs). The server entity stays a Cobblemon NPC
 * (dialogue, battles, routes unchanged); only clients draw another model in its place. Players tracking the NPC get the
 * model when they start tracking it and whenever it changes.
 */
object TrainerModels {
    private data class Model(val kind: String, val id: String, val aspects: String, val pose: String) {
        fun payload(entityId: Int) = TrainerModelPayload(entityId, kind, id, aspects, pose)
    }
    private val current = HashMap<UUID, Model>()

    fun register() {
        WagyumonNetwork.s2c(TrainerModelPayload.TYPE, TrainerModelPayload.CODEC)
        EntityTrackingEvents.START_TRACKING.register { entity, player ->
            if (entity is NPCEntity) current[entity.uuid]?.let { WagyumonNetwork.send(player, it.payload(entity.id)) }
        }
    }

    /** Whether the Pokémon species / entity type of [look] exists on this server. */
    fun exists(look: TrainerAppearance): Boolean {
        val id = ResourceLocation.tryParse(look.modelId()) ?: return false
        return when (look.modelKind) {
            "pokemon" -> PokemonSpecies.getByIdentifier(id) != null
            "mob" -> BuiltInRegistries.ENTITY_TYPE.containsKey(id) && look.modelId() !in TrainerAppearance.BLOCKED_MOBS
            else -> true
        }
    }

    /** (width, height) of the model at scale 1, for an automatic hitbox; null for the player model or unknown IDs. */
    fun hitbox(look: TrainerAppearance): Pair<Float, Float>? {
        val id = ResourceLocation.tryParse(look.modelId()) ?: return null
        val size = when (look.modelKind) {
            "pokemon" -> PokemonSpecies.getByIdentifier(id)?.getForm(look.aspects())?.let { it.hitbox.scale(it.baseScale) }
            "mob" -> if (look.modelId() in TrainerAppearance.BLOCKED_MOBS) null else BuiltInRegistries.ENTITY_TYPE.getOptional(id).map { it.dimensions }.orElse(null)
            else -> null
        } ?: return null
        return size.width().coerceIn(0.2f, TrainerAppearance.MAX_HITBOX.toFloat()) to size.height().coerceIn(0.2f, TrainerAppearance.MAX_HITBOX.toFloat())
    }

    /** Remember the model of [npc] and push a change to the players tracking it. */
    fun apply(npc: NPCEntity, look: TrainerAppearance) {
        val next = look.takeIf { it.modelKind != "player" && exists(it) }?.let { Model(it.modelKind, it.modelId(), it.aspects().joinToString(","), it.pose) }
        if (next == current[npc.uuid]) return
        if (next == null) current.remove(npc.uuid) else current[npc.uuid] = next
        val payload = next?.payload(npc.id) ?: TrainerModelPayload(npc.id, "", "", "")
        PlayerLookup.tracking(npc).forEach { WagyumonNetwork.send(it, payload) }
    }
    fun forget(uuid: UUID) { current.remove(uuid) }
}
