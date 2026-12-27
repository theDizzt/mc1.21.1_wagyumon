package com.wagyumon.feature.tm

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Read the battle registry, not the editable TM description or damage category. */
internal object TmTraits {
    private val flags = linkedMapOf(
        "powder" to "가루", "sound" to "소리", "punch" to "펀치", "bite" to "물기",
        "slicing" to "베기", "bullet" to "구슬·폭탄", "pulse" to "파동", "wind" to "바람",
        "dance" to "춤", "gravity" to "상승"
    )
    // Showdown's Damp checks these IDs, not the recoil or selfdestruct fields.
    private val explosive = setOf("explosion", "selfdestruct", "mistyexplosion", "mindblown")
    @Volatile private var registry = emptyMap<String, String>()

    fun refresh(moves: JsonArray) {
        registry = moves.associate { entry ->
            val move = entry.asJsonObject
            val id = move["id"].asString
            id to tags(id, move)
        }
    }

    internal fun tags(id: String, move: JsonObject): String {
        val raw = move["flags"]?.takeIf { it.isJsonObject }?.asJsonObject
        fun has(key: String) = raw?.get(key)?.takeIf { it.isJsonPrimitive }?.asString.let {
            it == "1" || it == "true"
        }
        val traits = buildList {
            if (raw != null) add(if (has("contact")) "접촉" else "비접촉")
            if (id in explosive) add("폭발")
            for ((key, name) in flags) if (has(key)) add(name)
            // Minimize's boostedMoves callback is omitted from registry JSON.
            if (id in pressure) add("압박")
        }
        val effects = performance(id, move, ::has)
        return listOf("성능" to effects, "성질" to traits).filter { it.second.isNotEmpty() }
            .joinToString("\n") { (label, tags) -> label + tags.joinToString("") { " #$it" } }
    }

    private val pressure = setOf("stomp", "steamroller", "bodyslam", "flyingpress", "dragonrush",
        "heatcrash", "heavyslam", "maliciousmoonsault")
    private fun JsonObject.value(key: String) = get(key)?.takeIf { it.isJsonPrimitive }?.asString
    private fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.present(key: String) = get(key)?.let { !it.isJsonNull && value(key) != "false" } == true

    private fun performance(id: String, m: JsonObject, flag: (String) -> Boolean) = buildList<String> {
        val target = m.value("target")
        val attack = m.value("category") != "Status"
        val priority = m.value("priority")?.toIntOrNull() ?: 0
        if (priority > 0) add("선공(+$priority)")
        if (priority < 0) add("후공($priority)")
        if (id == "focuspunch") add("정신집중")
        if (attack) when (target) {
            "allAdjacentFoes" -> add("광역기(상대)")
            "allAdjacent" -> add("광역기(전원)")
        }
        if (m.present("ohko")) add("일격기")
        else if (m.present("damage") || id in setOf("superfang", "naturesmadness", "ruination",
                "endeavor", "psywave", "counter", "mirrorcoat", "metalburst", "comeuppance", "finalgambit", "guardianofalola"))
            add("고정피해")
        if (m.value("stallingMove") == "true" || id in setOf("wideguard", "quickguard", "matblock", "craftyshield")) add("방어기")
        if (m.value("volatileStatus") == "partiallytrapped") add("구속기")
        if (m.present("recoil") || m.present("mindBlownRecoil") || id in setOf("steelbeam", "chloroblast", "mindblown")) add("반동")
        if (flag("recharge")) add("반동휴식")
        if (m.obj("self")?.value("volatileStatus") == "lockedmove") add("난동기")
        if (m.present("selfdestruct") || id in setOf("healingwish", "lunardance", "memento", "finalgambit")) add("자기희생")
        if (m.value("willCrit") == "true") add("확정급소")
        else if ((m.value("critRatio")?.toIntOrNull() ?: 1) > 1) add("급소율↑")
        if (m.present("multihit") || id == "beatup") add("연속기")
        if (flag("charge")) add(if (id in setOf("fly", "bounce", "dig", "dive", "phantomforce", "shadowforce", "skydrop"))
            "충전(회피)" else "충전(제자리)")
        if (m.value("accuracy") == "true" && target in setOf("normal", "any", "allAdjacent", "allAdjacentFoes", "randomNormal", "adjacentFoe"))
            add("필중")

        fun rank(boost: JsonObject?, own: Boolean) {
            val values = boost?.entrySet()?.mapNotNull { it.value.takeIf { v -> v.isJsonPrimitive }?.asString?.toIntOrNull() } ?: return
            val who = if (own) "자신" else "대상"
            if (values.any { it > 0 }) add("${who}랭크↑")
            if (values.any { it < 0 }) add(if (own && attack) "반동랭크↓" else "${who}랭크↓")
        }
        fun changes(effect: JsonObject) {
            rank(effect.obj("boosts"), target == "self")
            rank(effect.obj("self")?.obj("boosts"), true)
        }
        changes(m)
        m["secondaries"]?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { if (it.isJsonObject) changes(it.asJsonObject) }
        m.obj("secondary")?.let { changes(it) }
        rank(m.obj("selfBoost")?.obj("boosts"), true)
        if (m.present("weather")) add("날씨변화")
        if (m.present("terrain")) add("필드변화")
        if (m.present("pseudoWeather")) add("특수환경")
        when (id) {
            "struggle" -> add("무타입")
            "freezedry" -> add("물에효과굉장")
            "tarshot" -> add("불꽃약점추가")
            "flyingpress" -> add("복합타입")
            "soak", "magicpowder", "conversion", "conversion2", "reflecttype", "camouflage",
            "forestscurse", "trickortreat", "burnup", "doubleshock", "roost" -> add("타입변경")
        }
        if (flag("heal") || m.present("heal") || m.present("drain")) add("회복")
        if (m.present("drain")) add("흡수")
        if (m.value("sideCondition") in setOf("spikes", "toxicspikes", "stealthrock", "stickyweb") ||
            id in setOf("stoneaxe", "ceaselessedge", "gmaxsteelsurge")) add("장판기")
        if (m.present("selfSwitch")) add("자신교체")
        if (m.present("forceSwitch")) add("강제교체")
        if (id in setOf("ingrain", "noretreat", "jawlock", "fairylock")) add("자신교체불가")
        if ("구속기" in this || id in setOf("block", "meanlook", "spiderweb", "jawlock", "fairylock",
                "octolock", "anchorshot", "spiritshackle", "thousandwaves", "snaptrap")) add("상대교체불가")
    }.distinct()

    fun all(): Map<String, String> = registry

    fun forMachines(machines: List<TmDefinition>): Map<String, String> {
        val source = registry
        return buildMap {
            for (machine in machines) source[machine.move]?.takeIf { it.isNotBlank() }?.let { put(machine.move, it) }
        }
    }
}
