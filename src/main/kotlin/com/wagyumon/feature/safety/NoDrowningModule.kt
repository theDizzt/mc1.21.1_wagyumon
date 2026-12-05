package com.wagyumon.feature.safety

import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageTypes

/** 플레이어와 플레이어 파티에서 내보낸 포켓몬의 익사 피해를 서버에서 차단한다. */
object NoDrowningModule : WagyumonModule {
    override val id = "no_drowning"

    override fun onInitialize() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register { entity, source, _ ->
            val protectedEntity = entity is ServerPlayer ||
                (entity is PokemonEntity && entity.pokemon.storeCoordinates.get()?.store is PlayerPartyStore)
            !protectedEntity || !source.`is`(DamageTypes.DROWN) || !ModuleManager.isEnabled(this)
        }
    }
}
