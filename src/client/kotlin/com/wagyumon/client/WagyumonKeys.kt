package com.wagyumon.client

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.minecraft.client.KeyMapping
import org.lwjgl.glfw.GLFW

/** Reuse the existing server commands, including their permissions and module checks. */
object WagyumonKeys {
    /** 도감 키(Y): 와규몬 도감(그리드 + 상세)을 연다. Cobblemon 도감 아이템은 그대로 Cobblemon 화면. */
    fun register() {
        val townMap = KeyBindingHelper.registerKeyBinding(KeyMapping("key.wagyumon.town_map", GLFW.GLFW_KEY_U, "key.categories.wagyumon"))
        val stats = KeyBindingHelper.registerKeyBinding(KeyMapping("key.wagyumon.player_stats", GLFW.GLFW_KEY_I, "key.categories.wagyumon"))
        val pokedex = KeyBindingHelper.registerKeyBinding(KeyMapping("key.wagyumon.pokedex", GLFW.GLFW_KEY_Y, "key.categories.wagyumon"))
        val quests = KeyBindingHelper.registerKeyBinding(KeyMapping("key.wagyumon.quest_log", GLFW.GLFW_KEY_J, "key.categories.wagyumon"))
        val card = KeyBindingHelper.registerKeyBinding(KeyMapping("key.wagyumon.trainer_card", GLFW.GLFW_KEY_K, "key.categories.wagyumon"))
        var cooldown = 0
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            var openMap = false
            var openStats = false
            var openDex = false
            var openQuests = false
            var openCard = false
            // Drain clicks even while typing so they cannot open a screen after chat closes.
            while (townMap.consumeClick()) openMap = true
            while (stats.consumeClick()) openStats = true
            while (pokedex.consumeClick()) openDex = true
            while (quests.consumeClick()) openQuests = true
            while (card.consumeClick()) openCard = true
            if (cooldown > 0) cooldown--
            if (client.player != null && client.level != null && client.screen == null && cooldown == 0) {
                if (openDex && !openMap && !openStats) { com.wagyumon.client.pokedex.DexGridScreen.open(); cooldown = 10; return@register }
                val command = if (openMap) "wagyumon townmap" else if (openStats) "wagyumon stats" else if (openQuests) "wagyumon quest" else if (openCard) "wagyumon card" else null
                if (command != null) { client.connection?.sendCommand(command); cooldown = 10 }
            }
        }
    }
}
