package com.s44.mobilerts

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight parser for Spring: 1944 units/<id>.lua files.
 * Extracts real unit name, faction, HP, speed, cost, sight, and category.
 */
object S44LuaParser {

    private val nameRegex = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val maxDmgRegex = Regex("""maxDamage\s*=\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val speedRegex = Regex("""maxVelocity\s*=\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val costRegex = Regex("""buildCostMetal\s*=\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val sightRegex = Regex("""sightDistance\s*=\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
    private val sideRegex = Regex("""side\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val categoryRegex = Regex("""category\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val footRegex = Regex("""footprintX\s*=\s*([0-9]+)""", RegexOption.IGNORE_CASE)

    fun parseUnitLua(fileName: String, content: String): UnitDef? {
        val rawId = fileName.substringAfterLast('/').substringBeforeLast('.').lowercase(Locale.US)
        if (rawId.isBlank() || rawId.startsWith("corpse") || rawId.startsWith("feature")) return null

        val name = nameRegex.find(content)?.groupValues?.get(1)?.trim() ?: return null
        val maxHpRaw = maxDmgRegex.find(content)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        if (maxHpRaw <= 0f) return null

        val rawLower = rawId.lowercase(Locale.US)
        val catStr = categoryRegex.find(content)?.groupValues?.get(1)?.uppercase(Locale.US) ?: ""
        val sideStr = sideRegex.find(content)?.groupValues?.get(1)?.uppercase(Locale.US) ?: ""
        val footprint = footRegex.find(content)?.groupValues?.get(1)?.toIntOrNull() ?: 2

        val faction = when {
            sideStr.contains("US") || rawLower.startsWith("us") -> "US"
            sideStr.contains("GER") || rawLower.startsWith("ger") -> "GER"
            sideStr.contains("RUS") || rawLower.startsWith("rus") -> "RUS"
            sideStr.contains("GBR") || rawLower.startsWith("gbr") -> "GBR"
            sideStr.contains("ITA") || rawLower.startsWith("ita") -> "ITA"
            sideStr.contains("JPN") || rawLower.startsWith("jpn") -> "JPN"
            sideStr.contains("SWE") || rawLower.startsWith("swe") -> "SWE"
            sideStr.contains("HUN") || rawLower.startsWith("hun") -> "HUN"
            else -> "OTHER"
        }

        // Skip pure buildings, aircraft, ships, or ammo boxes for ground skirmish
        if (catStr.contains("AIR") || catStr.contains("SHIP") || catStr.contains("FLAG") ||
            rawLower.contains("yard") || rawLower.contains("barracks") || rawLower.contains("hq") ||
            rawLower.contains("bunker") || rawLower.contains("supply") || rawLower.contains("storage")
        ) {
            return null
        }

        val isInf = catStr.contains("INFANTRY") || footprint <= 1 ||
            rawLower.contains("rifle") || rawLower.contains("smg") || rawLower.contains("mg") ||
            rawLower.contains("sniper") || rawLower.contains("bazooka") || rawLower.contains("panzerschreck") ||
            rawLower.contains("piat") || rawLower.contains("grenadier")

        val category = when {
            isInf && (rawLower.contains("bazooka") || rawLower.contains("schreck") || rawLower.contains("piat") || rawLower.contains("at")) ->
                UnitCategory.AT_INF
            isInf -> UnitCategory.INFANTRY
            rawLower.contains("stug") || rawLower.contains("jagd") || rawLower.contains("m10") ||
                rawLower.contains("su85") || rawLower.contains("su100") || rawLower.contains("pak") ||
                rawLower.contains("firefly") || rawLower.contains("archer") -> UnitCategory.AT_GUN
            rawLower.contains("halftrack") || rawLower.contains("scout") || rawLower.contains("jeep") ||
                rawLower.contains("kubel") || rawLower.contains("armoured") || rawLower.contains("armored") ||
                rawLower.contains("truck") -> UnitCategory.LIGHT
            else -> UnitCategory.TANK
        }

        val rawSpeed = speedRegex.find(content)?.groupValues?.get(1)?.toFloatOrNull() ?: 1.2f
        val rawCost = costRegex.find(content)?.groupValues?.get(1)?.toFloatOrNull() ?: 120f
        val rawSight = sightRegex.find(content)?.groupValues?.get(1)?.toFloatOrNull() ?: 450f

        val clampedHp = when (category) {
            UnitCategory.INFANTRY, UnitCategory.AT_INF -> max(70f, min(160f, maxHpRaw * 0.65f))
            UnitCategory.LIGHT -> max(160f, min(320f, maxHpRaw * 0.25f))
            UnitCategory.AT_GUN -> max(240f, min(480f, maxHpRaw * 0.22f))
            UnitCategory.TANK -> max(320f, min(720f, maxHpRaw * 0.20f))
        }

        val speed = max(0.85f, min(2.2f, rawSpeed * 0.85f))
        val cost = max(35, min(380, (rawCost / 6f).toInt()))
        val sight = max(230f, min(420f, rawSight * 0.52f))

        val (range, damage, cooldown) = when (category) {
            UnitCategory.INFANTRY -> Triple(165f, 14f, 0.9f)
            UnitCategory.AT_INF -> Triple(195f, 60f, 2.8f)
            UnitCategory.LIGHT -> Triple(205f, 18f, 0.48f)
            UnitCategory.AT_GUN -> Triple(305f, 88f, 2.75f)
            UnitCategory.TANK -> Triple(265f, 66f, 2.35f)
        }

        return UnitDef(
            id = rawId,
            name = name,
            faction = faction,
            category = category,
            maxHp = clampedHp,
            speed = speed,
            range = range,
            damage = damage,
            cooldown = cooldown,
            cost = cost,
            sight = sight,
            iconFile = "icons/$rawId.png"
        )
    }
}
