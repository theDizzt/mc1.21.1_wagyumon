package com.wagyumon.compat.cobblemon

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore
import com.cobblemon.mod.common.api.storage.pc.PCStore
import com.cobblemon.mod.common.pokemon.Pokemon
import net.minecraft.server.level.ServerPlayer

/**
 * Cobblemon API 접근을 한 곳으로 모은 헬퍼.
 * Cobblemon 버전이 바뀌어 API 가 변경되면 이 파일 위주로 수정하면 된다.
 */
object CobblemonBridge {
    fun party(player: ServerPlayer): PlayerPartyStore = Cobblemon.storage.getParty(player)

    fun pc(player: ServerPlayer): PCStore = Cobblemon.storage.getPC(player)

    /**
     * Cobblemon 속성 문자열로 포켓몬을 생성한다.
     * 예: "pikachu level=10 shiny=yes", "eevee lvl=5 nature=modest"
     */
    fun createPokemon(properties: String): Pokemon = PokemonProperties.parse(properties).create()

    /**
     * 플레이어에게 포켓몬을 지급한다. 파티가 가득 차면 PC 로 보낸다.
     * @return 지급 성공 여부
     */
    fun givePokemon(player: ServerPlayer, pokemon: Pokemon): Boolean {
        if (party(player).add(pokemon)) return true
        return pc(player).add(pokemon)
    }

    fun healParty(player: ServerPlayer) = party(player).heal()

    /** 전설/환상/울트라비스트 여부 (Cobblemon 종 라벨 기준) */
    fun isLegendaryLike(pokemon: Pokemon): Boolean =
        pokemon.isLegendary() || pokemon.isMythical() || pokemon.isUltraBeast()

    fun displayName(pokemon: Pokemon): String = pokemon.getDisplayName().string
}
