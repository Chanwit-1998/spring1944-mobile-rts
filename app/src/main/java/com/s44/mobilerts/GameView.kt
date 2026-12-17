package com.s44.mobilerts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class GameView(
    context: Context,
    private val engine: GameEngine,
    private val onImportClicked: () -> Unit
) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private var gameThread: Thread? = null
    @Volatile private var running = false

    private var camX = 180f
    private var camY = 260f
    private var zoom = 1.0f

    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragCurrX = 0f
    private var dragCurrY = 0f
    private var isDragging = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isPanning = false

    private val iconCache = mutableMapOf<String, Bitmap?>()
    private val sidePicCache = mutableMapOf<String, Bitmap?>()
    private val factionBtn = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
    }

    private val importBtn = RectF()
    private val restartBtn = RectF()
    private val buyButtons = mutableListOf<Pair<RectF, UnitDef>>()

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom = (zoom * detector.scaleFactor).coerceIn(0.6f, 1.8f)
            return true
        }
    })

    init {
        holder.addCallback(this)
        isFocusable = true
    }

    fun clearIconCache() {
        iconCache.clear()
    }

    private fun getSidePic(faction: String): Bitmap? {
        if (!sidePicCache.containsKey(faction)) {
            sidePicCache[faction] = S44Importer.loadSidePic(context, faction)
        }
        return sidePicCache[faction]
    }

    private fun getIcon(def: UnitDef): Bitmap? {
        if (!iconCache.containsKey(def.id)) {
            iconCache[def.id] = S44Importer.loadIcon(context, def.iconFile)
        }
        return iconCache[def.id]
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        gameThread = Thread(this).also { it.start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try {
            gameThread?.join(600)
        } catch (_: InterruptedException) {}
    }

    override fun run() {
        var lastNs = System.nanoTime()
        while (running) {
            val nowNs = System.nanoTime()
            val dt = (nowNs - lastNs) / 1_000_000_000f
            lastNs = nowNs

            synchronized(engine) { engine.update(dt) }

            val canvas = holder.lockCanvas()
            if (canvas != null) {
                try {
                    synchronized(engine) {
                        drawGame(canvas)
                    }
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }

            val sleepMs = max(1L, 16L - ((System.nanoTime() - nowNs) / 1_000_000L))
            try { Thread.sleep(sleepMs) } catch (_: InterruptedException) {}
        }
    }

    private fun screenToWorldX(sx: Float): Float = sx / zoom + camX
    private fun screenToWorldY(sy: Float): Float = sy / zoom + camY

    private fun drawGame(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        canvas.drawColor(Color.rgb(45, 58, 36))

        canvas.save()
        canvas.scale(zoom, zoom)
        canvas.translate(-camX, -camY)

        // Battlefield grid & tactical roads
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(58, 72, 46)
        canvas.drawRect(0f, 0f, engine.worldWidth, engine.worldHeight, paint)

        paint.color = Color.rgb(98, 86, 62)
        paint.strokeWidth = 56f
        canvas.drawLine(0f, 660f, engine.worldWidth, 660f, paint)
        canvas.drawLine(1100f, 0f, 1100f, engine.worldHeight, paint)

        paint.color = Color.argb(35, 255, 255, 255)
        paint.strokeWidth = 1f
        for (gx in 0..engine.worldWidth.toInt() step 140) {
            canvas.drawLine(gx.toFloat(), 0f, gx.toFloat(), engine.worldHeight, paint)
        }
        for (gy in 0..engine.worldHeight.toInt() step 140) {
            canvas.drawLine(0f, gy.toFloat(), engine.worldWidth, gy.toFloat(), paint)
        }

        // Terrain props
        for (prop in engine.props) {
            paint.style = Paint.Style.FILL
            when (prop.type) {
                1 -> {
                    paint.color = Color.rgb(48, 42, 32)
                    canvas.drawCircle(prop.x, prop.y, prop.radius * 0.85f, paint)
                }
                2 -> {
                    paint.color = Color.rgb(44, 62, 34)
                    canvas.drawCircle(prop.x, prop.y, prop.radius * 0.72f, paint)
                }
                else -> {
                    paint.color = Color.rgb(34, 52, 26)
                    canvas.drawCircle(prop.x, prop.y, prop.radius, paint)
                    paint.color = Color.rgb(52, 76, 38)
                    canvas.drawCircle(prop.x - 4f, prop.y - 4f, prop.radius * 0.65f, paint)
                }
            }
        }

        // Capture flags
        for (f in engine.flags) {
            val baseCol = when (f.owner) {
                Team.PLAYER -> Color.argb(55, 80, 170, 255)
                Team.ENEMY -> Color.argb(55, 255, 90, 80)
                null -> Color.argb(40, 230, 220, 150)
            }
            paint.style = Paint.Style.FILL
            paint.color = baseCol
            canvas.drawCircle(f.x, f.y, f.radius, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = when (f.owner) {
                Team.PLAYER -> Color.rgb(110, 195, 255)
                Team.ENEMY -> Color.rgb(255, 110, 100)
                null -> Color.rgb(235, 225, 160)
            }
            canvas.drawCircle(f.x, f.y, f.radius, paint)

            // Pole + label
            paint.style = Paint.Style.FILL
            canvas.drawRect(f.x - 2f, f.y - 32f, f.x + 2f, f.y + 4f, paint)
            canvas.drawRect(f.x + 2f, f.y - 32f, f.x + 26f, f.y - 16f, paint)
            textPaint.textSize = 20f
            canvas.drawText(f.id, f.x - 32f, f.y + 26f, textPaint)
        }

        // Units
        for (u in engine.units) {
            drawUnit(canvas, u)
        }

        // Projectiles
        for (p in engine.projectiles) {
            paint.style = Paint.Style.FILL
            paint.color = if (p.isShell) Color.rgb(255, 220, 100) else Color.rgb(255, 248, 190)
            canvas.drawCircle(p.x, p.y, if (p.isShell) 5f else 2.6f, paint)
        }

        // Particles
        for (pt in engine.particles) {
            val alpha = ((pt.life / pt.maxLife).coerceIn(0f, 1f) * 255).toInt()
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(alpha, Color.red(pt.color), Color.green(pt.color), Color.blue(pt.color))
            canvas.drawCircle(pt.x, pt.y, pt.size, paint)
        }

        canvas.restore()

        // Drag selection box
        if (isDragging) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = Color.rgb(120, 255, 140)
            val rect = RectF(min(dragStartX, dragCurrX), min(dragStartY, dragCurrY), max(dragStartX, dragCurrX), max(dragStartY, dragCurrY))
            canvas.drawRect(rect, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(40, 120, 255, 140)
            canvas.drawRect(rect, paint)
        }

        drawHud(canvas, w, h)
    }

    private fun drawUnit(canvas: Canvas, u: UnitEntity) {
        val teamColor = if (u.team == Team.PLAYER) Color.rgb(102, 168, 92) else Color.rgb(148, 148, 142)
        val trimColor = if (u.team == Team.PLAYER) Color.rgb(130, 210, 255) else Color.rgb(255, 115, 105)

        if (u.selected) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.color = Color.rgb(120, 255, 140)
            val r = if (u.def.category == UnitCategory.INFANTRY) 15f else 28f
            canvas.drawCircle(u.x, u.y, r, paint)
        }

        val icon = getIcon(u.def)
        if (icon != null && u.def.category != UnitCategory.INFANTRY) {
            val dst = RectF(u.x - 20f, u.y - 20f, u.x + 20f, u.y + 20f)
            canvas.drawBitmap(icon, null, dst, null)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f
            paint.color = trimColor
            canvas.drawRect(dst, paint)
        } else {
            canvas.save()
            canvas.translate(u.x, u.y)
            canvas.rotate(Math.toDegrees(u.angle.toDouble()).toFloat())
            paint.style = Paint.Style.FILL
            if (u.def.category == UnitCategory.INFANTRY || u.def.category == UnitCategory.AT_INF) {
                paint.color = teamColor
                canvas.drawCircle(0f, 0f, 9f, paint)
                paint.color = trimColor
                canvas.drawCircle(0f, 0f, 4f, paint)
            } else {
                val len = if (u.def.category == UnitCategory.LIGHT) 18f else 22f
                val wid = if (u.def.category == UnitCategory.LIGHT) 12f else 15f
                paint.color = Color.rgb(36, 36, 34)
                canvas.drawRect(-len, -wid - 2f, len, wid + 2f, paint)
                paint.color = teamColor
                canvas.drawRect(-len + 2f, -wid + 1f, len - 2f, wid - 1f, paint)
            }
            canvas.restore()

            // Turret & gun barrel
            if (u.def.category != UnitCategory.INFANTRY) {
                canvas.save()
                canvas.translate(u.x, u.y)
                canvas.rotate(Math.toDegrees(u.turretAngle.toDouble()).toFloat())
                paint.color = trimColor
                canvas.drawCircle(0f, 0f, if (u.def.category == UnitCategory.AT_INF) 3f else 7f, paint)
                paint.strokeWidth = if (u.def.category == UnitCategory.AT_GUN || u.def.category == UnitCategory.TANK) 4f else 2.5f
                paint.color = Color.rgb(235, 228, 195)
                canvas.drawLine(0f, 0f, if (u.def.category == UnitCategory.AT_GUN) 28f else 22f, 0f, paint)
                canvas.restore()
            }
        }

        // HP bar
        val hpRatio = (u.hp / u.def.maxHp).coerceIn(0f, 1f)
        val bw = if (u.def.category == UnitCategory.INFANTRY) 20f else 36f
        val by = u.y - (if (u.def.category == UnitCategory.INFANTRY) 18f else 29f)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(180, 0, 0, 0)
        canvas.drawRect(u.x - bw / 2f, by, u.x + bw / 2f, by + 4f, paint)
        paint.color = if (u.team == Team.PLAYER) Color.rgb(100, 235, 110) else Color.rgb(255, 100, 90)
        canvas.drawRect(u.x - bw / 2f, by, u.x - bw / 2f + bw * hpRatio, by + 4f, paint)
    }

    private fun drawHud(canvas: Canvas, w: Float, h: Float) {
        // Top bar
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(190, 20, 24, 18)
        canvas.drawRect(0f, 0f, w, 72f, paint)

        textPaint.textSize = 26f
        textPaint.color = Color.rgb(240, 224, 160)
        canvas.drawText("REQ: ${engine.playerRequisition.toInt()}", 24f, 44f, textPaint)
        getSidePic(engine.playerFaction)?.let {
            canvas.drawBitmap(it, null, RectF(185f, 20f, 219f, 52f), null)
        }
        textPaint.color = Color.rgb(115, 200, 255)
        canvas.drawText("${engine.playerFaction}: ${engine.playerScore.toInt()}/500", 226f, 44f, textPaint)

        getSidePic(engine.enemyFaction)?.let {
            canvas.drawBitmap(it, null, RectF(392f, 20f, 426f, 52f), null)
        }
        textPaint.color = Color.rgb(255, 120, 110)
        canvas.drawText("${engine.enemyFaction}: ${engine.enemyScore.toInt()}/500", 434f, 44f, textPaint)

        // Switch faction button
        factionBtn.set(w - 520f, 12f, w - 375f, 60f)
        paint.color = Color.rgb(58, 76, 92)
        canvas.drawRoundRect(factionBtn, 10f, 10f, paint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 18f
        canvas.drawText("Faction: ${engine.playerFaction}", factionBtn.left + 20f, factionBtn.top + 31f, textPaint)

        // Import S44 ZIP/SDZ button
        importBtn.set(w - 360f, 12f, w - 165f, 60f)
        paint.color = Color.rgb(66, 98, 56)
        canvas.drawRoundRect(importBtn, 10f, 10f, paint)
        textPaint.color = Color.WHITE
        textPaint.textSize = 18f
        canvas.drawText("Import S44 ZIP", importBtn.left + 26f, importBtn.top + 31f, textPaint)

        // Restart button
        restartBtn.set(w - 150f, 12f, w - 20f, 60f)
        paint.color = Color.rgb(110, 74, 48)
        canvas.drawRoundRect(restartBtn, 10f, 10f, paint)
        canvas.drawText("Restart", restartBtn.left + 30f, restartBtn.top + 31f, textPaint)

        // Bottom reinforcement bar
        val barH = 88f
        paint.color = Color.argb(190, 20, 24, 18)
        canvas.drawRect(0f, h - barH, w, h, paint)

        buyButtons.clear()
        val palette = engine.getPlayerBuildPalette()
        val btnW = 190f
        var bx = 20f
        for (def in palette) {
            val rect = RectF(bx, h - barH + 10f, bx + 220f, h - 10f)
            buyButtons.add(rect to def)
            paint.color = if (engine.playerRequisition >= def.cost) Color.rgb(52, 68, 44) else Color.rgb(42, 42, 40)
            canvas.drawRoundRect(rect, 10f, 10f, paint)
            val icon = getIcon(def)
            val textX = if (icon != null) {
                canvas.drawBitmap(icon, null, RectF(rect.left + 8f, rect.top + 8f, rect.left + 60f, rect.bottom - 8f), null)
                rect.left + 68f
            } else {
                rect.left + 12f
            }
            textPaint.color = Color.WHITE
            textPaint.textSize = 16f
            canvas.drawText(def.name.take(14), textX, rect.top + 26f, textPaint)
            textPaint.color = Color.rgb(240, 224, 140)
            textPaint.textSize = 15f
            val extra = if (def.armor > 0) " • ${def.armor}mm" else ""
            canvas.drawText("${def.cost} REQ$extra", textX, rect.top + 50f, textPaint)
            bx += 232f
        }

        // End screen overlay
        if (engine.gameState != "PLAYING") {
            paint.color = Color.argb(175, 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, paint)
            textPaint.textSize = 56f
            textPaint.color = if (engine.gameState == "VICTORY") Color.rgb(120, 245, 130) else Color.rgb(255, 110, 100)
            canvas.drawText(engine.gameState, w / 2f - 130f, h / 2f, textPaint)
            textPaint.textSize = 24f
            textPaint.color = Color.WHITE
            canvas.drawText("Tap Restart to play again", w / 2f - 135f, h / 2f + 48f, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        val x = event.x
        val y = event.y

        if (event.pointerCount > 1) {
            isDragging = false
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (factionBtn.contains(x, y)) {
                    synchronized(engine) { engine.cyclePlayerFaction() }
                    return true
                }
                if (importBtn.contains(x, y)) {
                    onImportClicked()
                    return true
                }
                if (restartBtn.contains(x, y)) {
                    synchronized(engine) { engine.resetBattle() }
                    return true
                }
                for ((rect, def) in buyButtons) {
                    if (rect.contains(x, y)) {
                        synchronized(engine) { engine.buyPlayerUnit(def) }
                        return true
                    }
                }
                dragStartX = x
                dragStartY = y
                dragCurrX = x
                dragCurrY = y
                lastTouchX = x
                lastTouchY = y
                isDragging = false
                isPanning = false
            }

            MotionEvent.ACTION_MOVE -> {
                val dist = hypot(x - dragStartX, y - dragStartY)
                val hasSelected = engine.units.any { it.selected }
                if (dist > 24f) {
                    if (hasSelected && !isDragging) {
                        isPanning = true
                    } else {
                        isDragging = true
                    }
                }
                if (isPanning) {
                    camX = (camX - (x - lastTouchX) / zoom).coerceIn(0f, max(0f, engine.worldWidth - width / zoom))
                    camY = (camY - (y - lastTouchY) / zoom).coerceIn(0f, max(0f, engine.worldHeight - height / zoom))
                }
                dragCurrX = x
                dragCurrY = y
                lastTouchX = x
                lastTouchY = y
            }

            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    val left = screenToWorldX(min(dragStartX, dragCurrX))
                    val right = screenToWorldX(max(dragStartX, dragCurrX))
                    val top = screenToWorldY(min(dragStartY, dragCurrY))
                    val bottom = screenToWorldY(max(dragStartY, dragCurrY))
                    for (u in engine.units) {
                        u.selected = u.team == Team.PLAYER && u.x in left..right && u.y in top..bottom
                    }
                } else if (!isPanning) {
                    val wx = screenToWorldX(x)
                    val wy = screenToWorldY(y)
                    val clickedPlayer = engine.units.firstOrNull { it.team == Team.PLAYER && hypot(it.x - wx, it.y - wy) < 32f }
                    val clickedEnemy = engine.units.firstOrNull { it.team == Team.ENEMY && hypot(it.x - wx, it.y - wy) < 34f }
                    val selected = engine.units.filter { it.selected }

                    when {
                        clickedPlayer != null -> {
                            engine.units.forEach { it.selected = false }
                            clickedPlayer.selected = true
                        }
                        clickedEnemy != null && selected.isNotEmpty() -> {
                            selected.forEach {
                                it.targetUnitId = clickedEnemy.uid
                                it.targetX = clickedEnemy.x
                                it.targetY = clickedEnemy.y
                            }
                        }
                        selected.isNotEmpty() -> {
                            selected.forEachIndexed { idx, u ->
                                val ang = (idx * 2.0 * Math.PI / max(1, selected.size)).toFloat()
                                val rad = if (selected.size == 1) 0f else 36f
                                u.targetUnitId = null
                                u.targetX = (wx + cos(ang) * rad).coerceIn(30f, engine.worldWidth - 30f)
                                u.targetY = (wy + sin(ang) * rad).coerceIn(30f, engine.worldHeight - 30f)
                                u.isMoving = true
                            }
                        }
                    }
                }
                isDragging = false
                isPanning = false
            }
        }
        return true
    }
}
