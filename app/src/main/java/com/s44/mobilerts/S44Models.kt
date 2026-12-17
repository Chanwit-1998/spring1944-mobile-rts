package com.s44.mobilerts

enum class Team {
    PLAYER, ENEMY
}

enum class UnitCategory {
    INFANTRY, AT_INF, LIGHT, TANK, AT_GUN
}

data class UnitDef(
    val id: String,
    val name: String,
    val faction: String,
    val category: UnitCategory,
    val maxHp: Float,
    val speed: Float,
    val range: Float,
    val damage: Float,
    val cooldown: Float,
    val cost: Int,
    val sight: Float,
    val iconFile: String? = null,
    val armor: Int = 0
)

data class UnitEntity(
    val uid: Int,
    val def: UnitDef,
    val team: Team,
    var x: Float,
    var y: Float,
    var targetX: Float = x,
    var targetY: Float = y,
    var targetUnitId: Int? = null,
    var hp: Float = def.maxHp,
    var angle: Float = if (team == Team.PLAYER) 0f else Math.PI.toFloat(),
    var turretAngle: Float = if (team == Team.PLAYER) 0f else Math.PI.toFloat(),
    var cooldownTimer: Float = 0f,
    var selected: Boolean = false,
    var isMoving: Boolean = false
)

data class CaptureFlag(
    val id: String,
    val x: Float,
    val y: Float,
    val radius: Float = 72f,
    var progress: Float = 0f, // -100 = ENEMY, +100 = PLAYER
    var owner: Team? = null
)

data class Projectile(
    var x: Float,
    var y: Float,
    val vx: Float,
    val vy: Float,
    val team: Team,
    val damage: Float,
    val isShell: Boolean,
    var life: Float,
    val targetId: Int?
)

data class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var size: Float,
    var color: Int,
    var life: Float,
    val maxLife: Float
)

data class TerrainProp(
    val x: Float,
    val y: Float,
    val radius: Float,
    val type: Int // 0 = tree, 1 = crater, 2 = bush
)

data class ImportResult(
    val unitCount: Int,
    val iconCount: Int,
    val soundCount: Int,
    val message: String
)
