package com.wagyumon.feature.moves

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.mixin.BattleRegistryAccessor
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents

data class MoveEditorRequest(val action: String, val id: String, val revision: Long, val spec: MoveSpec) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<MoveEditorRequest>("move_editor_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MoveEditorRequest> {
            override fun encode(b: RegistryFriendlyByteBuf, p: MoveEditorRequest) {
                b.writeUtf(p.action, 16); b.writeUtf(p.id, 64); b.writeLong(p.revision)
                b.writeDouble(p.spec.power); b.writeDouble(p.spec.accuracy); b.writeVarInt(p.spec.pp)
            }
            override fun decode(b: RegistryFriendlyByteBuf) = MoveEditorRequest(b.readUtf(16), b.readUtf(64), b.readLong(), MoveSpec(b.readDouble(), b.readDouble(), b.readVarInt()))
        }
    }
}
data class MoveEditorResponse(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<MoveEditorResponse>("move_editor_response")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MoveEditorResponse> {
            override fun encode(b: RegistryFriendlyByteBuf, p: MoveEditorResponse) { b.writeUtf(p.json, 262144) }
            override fun decode(b: RegistryFriendlyByteBuf) = MoveEditorResponse(b.readUtf(262144))
        }
    }
}

object MoveEditor {
    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { MoveOverrides.clear() }
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register { server, _, success ->
            if (success) server.execute {
                server.playerList.players.forEach { com.cobblemon.mod.common.api.moves.Moves.sync(it) }
            }
        }
        com.cobblemon.mod.common.api.events.CobblemonEvents.BATTLE_STARTED_PRE.subscribe(com.cobblemon.mod.common.api.Priority.HIGHEST) { event ->
            if (MoveOverrides.applying) {
                event.reason = Component.literal("기술 데이터를 반영하고 있습니다. 잠시 후 다시 배틀을 시작하세요.")
                event.cancel()
            }
        }
        WagyumonNetwork.s2c(MoveEditorResponse.TYPE, MoveEditorResponse.CODEC)
        WagyumonNetwork.c2s(MoveEditorRequest.TYPE, MoveEditorRequest.CODEC) { p, player ->
            if (!Permissions.isAdmin(player.createCommandSourceStack())) return@c2s
            var ownsApply = false
            try {
                when (p.action) {
                    "get" -> send(player, p.id)
                    "save", "reset" -> {
                        MoveOverrides.save(p.id, if (p.action == "reset") null else p.spec, p.revision, "${player.gameProfile.name} (${player.uuid})")
                        send(player, p.id, "저장했습니다. [반영]을 눌러 실제 배틀에 적용하세요.")
                    }
                    "apply" -> {
                        require(!MoveOverrides.applying) { "이미 반영 중입니다." }
                        require(MoveOverrides.canApply()) { "배틀 엔진의 기술 데이터가 준비되지 않았거나 지원하지 않는 엔진입니다." }
                        require(p.revision == MoveOverrides.revision) { "새로고침 후 반영하세요." }
                        require(BattleRegistryAccessor.`wagyumon$battles`().isEmpty()) { "진행 중인 배틀이 있습니다. 모든 배틀 종료 후 반영하세요." }
                        MoveOverrides.applying = true
                        ownsApply = true
                        send(player, p.id, "데이터를 반영하고 있습니다...")
                        player.server.reloadResources(player.server.packRepository.selectedIds).whenComplete { _, failure ->
                            player.server.execute {
                                MoveOverrides.applying = false
                                val ok = failure == null && MoveOverrides.error.isEmpty()
                                player.server.playerList.getPlayer(player.uuid)?.let {
                                    send(it, p.id, if (ok) "배틀 엔진과 기술 데이터에 반영했습니다." else "반영 실패: ${failure?.message ?: MoveOverrides.error}", ok)
                                }
                            }
                        }
                    }
                    else -> error("잘못된 요청입니다.")
                }
            } catch (e: Exception) {
                if (ownsApply) MoveOverrides.applying = false
                send(player, p.id, e.message ?: "처리하지 못했습니다.", false)
            }
        }
    }
    private fun send(p: ServerPlayer, id: String, message: String = "", ok: Boolean = true) {
        WagyumonNetwork.send(p, MoveEditorResponse(MoveOverrides.detail(id, message, ok)))
    }
    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("moves").requires(Permissions::isAdmin).executes { ctx ->
            val player = ctx.source.playerOrException
            if (WagyumonNetwork.send(player, MoveEditorResponse(MoveOverrides.detail("", open = true)))) 1
            else { ctx.source.sendFailure(Component.literal("기술 편집 GUI를 지원하는 클라이언트가 필요합니다.")); 0 }
        })
    }
}
