package com.s44.mobilerts

import android.graphics.Color
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class GameEngine(
    private var catalog: List<UnitDef>,
    private val soundManager: SoundManager
) {
    val worldWidth = 2200f
    val worldHeight = 1320f

    val units = mutableListOf<UnitEntity>()
    val flags = mutableListOf<CaptureFlag>()
    val projectiles = mutableListOf<Projectile>()
    val particles = mutableListOf<Particle>()
    val props = mutableListOf<TerrainProp>()

    var playerRequisition = 350f
    var enemyRequisition = 320f
    var playerScore = 0f
    var enemyScore = 0f
    var gameState = "PLAYING" // PLAYING, VICTORY, DEFEAT
    var dataSourceLabel = "S44 GitHub (30 units)"
    var playerFaction = "US"
    var enemyFaction = "GER"
    private val factionCycle = listOf("US", "RUS", "GBR", "GER")

    private var nextUid = 1
    private var aiTimer = 0f
    private val maxUnitsPerTeam = 32

    init {
        resetBattle()
    }

    fun updateCatalog(newCatalog: List<UnitDef>, label: String) {
        if (newCatalog.isNotEmpty()) {
            catalog = newCatalog
            dataSourceLabel = label
            resetBattle()
        }
    }

    fun cyclePlayerFaction() {
        val idx = factionCycle.indexOf(playerFaction)
        playerFaction = factionCycle[(idx + 1) % factionCycle.size]
        enemyFaction = if (playerFaction == "GER") "US" else "GER"
        resetBattle()
    }

    fun getPlayerBuildPalette(): List<UnitDef> {
        val fac = catalog.filter { it.faction == playerFaction }
        val pool = if (fac.size >= 4) fac else catalog
        val pick = mutableListOf<UnitDef>()
        for (cat in listOf(UnitCategory.INFANTRY, UnitCategory.AT_INF, UnitCategory.LIGHT, UnitCategory.TANK, UnitCategory.AT_GUN)) {
            pool.firstOrNull { it.category == cat && it !in pick }?.let { pick.add(it) }
        }
        return if (pick.isNotEmpty()) pick.take(5) else catalog.take(5)
    }

    private fun getEnemyPool(): List<UnitDef> {
        val eFac = catalog.filter { it.faction == enemyFaction }
        return if (eFac.size >= 3) eFac else catalog
    }

    fun resetBattle() {
        units.clear()
        flags.clear()
        projectiles.clear()
        particles.clear()
        props.clear()
        nextUid = 1
        playerRequisition = 380f
        enemyRequisition = 320f
        playerScore = 0f
        enemyScore = 0f
        aiTimer = 1.5f
        gameState = "PLAYING"

        // Strategic WW2 capture objectives
        flags.add(CaptureFlag("ALPHA", 760f, 360f))
        flags.add(CaptureFlag("BRAVO", 1100f, 660f))
        flags.add(CaptureFlag("CHARLIE", 1440f, 960f))
        flags.add(CaptureFlag("DELTA", 1420f, 360f))
        flags.add(CaptureFlag("ECHO", 780f, 960f))

        // Procedural hedgerows, trees, craters
        val rng = Random(1944)
        for (i in 0 until 75) {
            val px = rng.nextFloat() * (worldWidth - 200f) + 100f
            val py = rng.nextFloat() * (worldHeight - 200f) + 100f
            val nearFlag = flags.any { hypot(it.x - px, it.y - py) < 120f }
            if (!nearFlag) {
                val type = when {
                    i % 7 == 0 -> 1 // crater
                    i % 3 == 0 -> 2 // bush
                    else -> 0 // tree
                }
                props.add(TerrainProp(px, py, 20f + rng.nextFloat() * 18f, type))
            }
        }

        // Spawn initial squads
        val pPalette = getPlayerBuildPalette()
        val ePool = getEnemyPool()

        pPalette.forEachIndexed { idx, def ->
            val count = if (def.category == UnitCategory.INFANTRY) 3 else 1
            repeat(count) { c ->
                spawnUnit(def, Team.PLAYER, 220f + c * 42f, 440f + idx * 85f)
            }
        }

        val enemyShowcase = ePool.take(5)
        enemyShowcase.forEachIndexed { idx, def ->
            val count = if (def.category == UnitCategory.INFANTRY) 3 else 1
            repeat(count) { c ->
                spawnUnit(def, Team.ENEMY, worldWidth - 240f - c * 42f, 420f + idx * 85f)
            }
        }
    }

    fun spawnUnit(def: UnitDef, team: Team, x: Float, y: Float): UnitEntity? {
        val count = units.count { it.team == team }
        if (count >= maxUnitsPerTeam) return null
        val u = UnitEntity(
            uid = nextUid++,
            def = def,
            team = team,
            x = x.coerceIn(40f, worldWidth - 40f),
            y = y.coerceIn(40f, worldHeight - 40f)
        )
        units.add(u)
        return u
    }

    fun buyPlayerUnit(def: UnitDef): Boolean {
        if (gameState != "PLAYING") return false
        if (playerRequisition < def.cost) return false
        val spawnX = 160f + Random.nextFloat() * 120f
        val spawnY = 520f + Random.nextFloat() * 280f
        val created = spawnUnit(def, Team.PLAYER, spawnX, spawnY) ?: return false
        playerRequisition -= def.cost
        created.targetX = 620f + Random.nextFloat() * 120f
        created.targetY = spawnY + (Random.nextFloat() - 0.5f) * 140f
        created.isMoving = true
        return true
    }

    fun update(dtRaw: Float) {
        if (gameState != "PLAYING") return
        val dt = dtRaw.coerceIn(0f, 0.05f)

        // Passive income + flag bonus
        val pFlags = flags.count { it.owner == Team.PLAYER }
        val eFlags = flags.count { it.owner == Team.ENEMY }
        playerRequisition += (14f + pFlags * 9f) * dt
        enemyRequisition += (12f + eFlags * 9f) * dt
        playerScore += pFlags * dt * 2.2f
        enemyScore += eFlags * dt * 2.2f

        if (playerScore >= 500f) gameState = "VICTORY"
        if (enemyScore >= 500f) gameState = "DEFEAT"

        updateFlags(dt)
        updateUnits(dt)
        updateProjectiles(dt)
        updateParticles(dt)
        updateEnemyAI(dt)
    }

    private fun updateFlags(dt: Float) {
        for (f in flags) {
            val pNear = units.count { it.team == Team.PLAYER && hypot(it.x - f.x, it.y - f.y) <= f.radius }
            val eNear = units.count { it.team == Team.ENEMY && hypot(it.x - f.x, it.y - f.y) <= f.radius }
            val net = pNear - eNear
            if (net != 0) {
                f.progress = (f.progress + net * 24f * dt).coerceIn(-100f, 100f)
                if (f.progress >= 100f) f.owner = Team.PLAYER
                if (f.progress <= -100f) f.owner = Team.ENEMY
            }
        }
    }

    private fun updateUnits(dt: Float) {
        for (u in units) {
            if (u.cooldownTimer > 0f) u.cooldownTimer -= dt

            // Target selection
            var enemy = u.targetUnitId?.let { id -> units.firstOrNull { it.uid == id && it.team != u.team } }
            if (enemy == null || hypot(enemy.x - u.x, enemy.y - u.y) > u.def.range * 1.15f) {
                enemy = units
                    .filter { it.team != u.team }
                    .minByOrNull { hypot(it.x - u.x, it.y - u.y) }
                    ?.takeIf { hypot(it.x - u.x, it.y - u.y) <= u.def.range }
            }

            if (enemy != null) {
                val dx = enemy.x - u.x
                val dy = enemy.y - u.y
                u.turretAngle = atan2(dy, dx)
                if (u.cooldownTimer <= 0f) {
                    fireWeapon(u, enemy)
                    u.cooldownTimer = u.def.cooldown
                }
            }

            // Movement
            val dist = hypot(u.targetX - u.x, u.targetY - u.y)
            if (dist > 8f) {
                u.isMoving = true
                val ang = atan2(u.targetY - u.y, u.targetX - u.x)
                u.angle = ang
                if (enemy == null) u.turretAngle = ang
                val step = u.def.speed * 58f * dt
                u.x += cos(ang) * min(step, dist)
                u.y += sin(ang) * min(step, dist)
            } else {
                u.isMoving = false
            }

            // Soft separation to keep squads readable
            for (other in units) {
                if (other.uid == u.uid) continue
                val ox = u.x - other.x
                val oy = u.y - other.y
                val d = hypot(ox, oy)
                val minSep = if (u.def.category == UnitCategory.INFANTRY) 18f else 34f
                if (d in 0.01f..minSep) {
                    val push = (minSep - d) * 0.45f * dt * 8f
                    u.x += (ox / d) * push
                    u.y += (oy / d) * push
                }
            }

            u.x = u.x.coerceIn(30f, worldWidth - 30f)
            u.y = u.y.coerceIn(30f, worldHeight - 30f)
        }
    }

    private fun fireWeapon(shooter: UnitEntity, target: UnitEntity) {
        val dx = target.x - shooter.x
        val dy = target.y - shooter.y
        val d = max(1f, hypot(dx, dy))
        val isShell = shooter.def.category != UnitCategory.INFANTRY && shooter.def.category != UnitCategory.LIGHT
        val speed = if (isShell) 430f else 620f
        val muzzle = if (isShell) 26f else 12f
        val sx = shooter.x + (dx / d) * muzzle
        val sy = shooter.y + (dy / d) * muzzle

        projectiles.add(
            Projectile(
                x = sx,
                y = sy,
                vx = (dx / d) * speed,
                vy = (dy / d) * speed,
                team = shooter.team,
                damage = shooter.def.damage,
                isShell = isShell,
                life = (d / speed) + 0.15f,
                targetId = target.uid
            )
        )

        // Muzzle flash particle
        particles.add(
            Particle(
                x = sx,
                y = sy,
                vx = (dx / d) * 35f,
                vy = (dy / d) * 35f,
                size = if (isShell) 13f else 6f,
                color = Color.rgb(255, 220, 110),
                life = 0.14f,
                maxLife = 0.14f
            )
        )

        if (shooter.team == Team.PLAYER || isShell) {
            soundManager.playShot(isShell)
        }
    }

    private fun updateProjectiles(dt: Float) {
        val it = projectiles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.life -= dt

            val hit = units.firstOrNull { u ->
                u.team != p.team && hypot(u.x - p.x, u.y - p.y) < (if (u.def.category == UnitCategory.INFANTRY) 13f else 22f)
            }

            if (hit != null || p.life <= 0f) {
                if (hit != null) {
                    hit.hp -= p.damage
                    spawnExplosion(p.x, p.y, if (p.isShell) 10 else 4, p.isShell)
                    if (hit.hp <= 0f) {
                        spawnExplosion(hit.x, hit.y, if (hit.def.category == UnitCategory.INFANTRY) 8 else 18, true)
                        if (hit.def.category != UnitCategory.INFANTRY) {
                            soundManager.playExplosion()
                        }
                        if (hit.team == Team.ENEMY) playerScore += 18f else enemyScore += 12f
                        units.remove(hit)
                    }
                }
                it.remove()
            }
        }
    }

    private fun spawnExplosion(x: Float, y: Float, count: Int, fiery: Boolean) {
        repeat(count) {
            val ang = Random.nextFloat() * Math.PI.toFloat() * 2f
            val spd = 20f + Random.nextFloat() * (if (fiery) 110f else 55f)
            val life = 0.25f + Random.nextFloat() * 0.45f
            val color = when {
                !fiery -> Color.rgb(190, 175, 130)
                it % 3 == 0 -> Color.rgb(255, 180, 50)
                it % 3 == 1 -> Color.rgb(220, 75, 30)
                else -> Color.rgb(75, 72, 68)
            }
            particles.add(
                Particle(x, y, cos(ang) * spd, sin(ang) * spd, if (fiery) 7f + Random.nextFloat() * 8f else 4f, color, life, life)
            )
        }
    }

    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val pt = it.next()
            pt.x += pt.vx * dt
            pt.y += pt.vy * dt
            pt.vx *= 0.94f
            pt.vy *= 0.94f
            pt.life -= dt
            if (pt.life <= 0f) it.remove()
        }
    }

    private fun updateEnemyAI(dt: Float) {
        aiTimer -= dt
        if (aiTimer > 0f) return
        aiTimer = 2.4f

        val pool = getEnemyPool()
        if (pool.isNotEmpty() && enemyRequisition >= 80f) {
            val pick = pool.filter { it.cost <= enemyRequisition }.randomOrNull()
            if (pick != null) {
                spawnUnit(
                    pick,
                    Team.ENEMY,
                    worldWidth - 150f - Random.nextFloat() * 120f,
                    480f + Random.nextFloat() * 340f
                )?.let { enemyRequisition -= pick.cost }
            }
        }

        // Send idle enemy units toward uncaptured flags
        val targetFlag = flags.filter { it.owner != Team.ENEMY }.randomOrNull() ?: flags.random()
        for (u in units) {
            if (u.team == Team.ENEMY && !u.isMoving) {
                u.targetX = targetFlag.x + (Random.nextFloat() - 0.5f) * 90f
                u.targetY = targetFlag.y + (Random.nextFloat() - 0.5f) * 90f
                u.isMoving = true
            }
        }
    }
}
