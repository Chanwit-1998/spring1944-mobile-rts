package com.s44.mobilerts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Extracts Spring: 1944 units, icons, and sounds directly from
 * spring1944-*.zip or s44-*.sdz on the user's device.
 */
object S44Importer {

    private const val IMPORT_DIR = "s44_imported"

    fun getImportDir(context: Context): File = File(context.filesDir, IMPORT_DIR)

    fun importArchive(context: Context, uri: Uri): ImportResult {
        val outDir = getImportDir(context)
        val iconsDir = File(outDir, "icons")
        val soundsDir = File(outDir, "sounds")
        outDir.mkdirs()
        iconsDir.mkdirs()
        soundsDir.mkdirs()

        val units = mutableListOf<UnitDef>()
        var iconCount = 0
        var soundCount = 0
        val maxIcons = 200
        val maxSounds = 30

        context.contentResolver.openInputStream(uri)?.use { rawIn ->
            ZipInputStream(rawIn).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    val lower = name.lowercase(Locale.US)

                    if (!entry.isDirectory) {
                        when {
                            lower.startsWith("units/") && lower.endsWith(".lua") -> {
                                val text = readEntryBytes(zis).toString(Charsets.UTF_8)
                                S44LuaParser.parseUnitLua(name, text)?.let { units.add(it) }
                            }
                            lower.startsWith("unitpics/") && lower.endsWith(".png") && iconCount < maxIcons -> {
                                val baseName = name.substringAfterLast('/').lowercase(Locale.US)
                                val bytes = readEntryBytes(zis)
                                File(iconsDir, baseName).writeBytes(bytes)
                                iconCount++
                            }
                            lower.startsWith("sounds/") &&
                                (lower.endsWith(".wav") || lower.endsWith(".ogg")) &&
                                soundCount < maxSounds -> {
                                val baseName = name.substringAfterLast('/').lowercase(Locale.US)
                                if (baseName.contains("fire") || baseName.contains("shot") ||
                                    baseName.contains("gun") || baseName.contains("boom") ||
                                    baseName.contains("explo") || baseName.contains("cannon") ||
                                    baseName.contains("rifle") || baseName.contains("tank")
                                ) {
                                    val bytes = readEntryBytes(zis)
                                    if (bytes.size in 2_000..1_200_000) {
                                        File(soundsDir, baseName).writeBytes(bytes)
                                        soundCount++
                                    }
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: return ImportResult(0, 0, 0, "Cannot open selected archive.")

        // Keep top balanced subset per faction or all parsed units
        val root = JSONObject()
        root.put("source", "user-imported-s44")
        val arr = JSONArray()
        for (u in units) {
            val o = JSONObject()
            o.put("id", u.id)
            o.put("name", u.name)
            o.put("faction", u.faction)
            o.put("category", u.category.name)
            o.put("maxHp", u.maxHp.toDouble())
            o.put("speed", u.speed.toDouble())
            o.put("range", u.range.toDouble())
            o.put("damage", u.damage.toDouble())
            o.put("cooldown", u.cooldown.toDouble())
            o.put("cost", u.cost)
            o.put("sight", u.sight.toDouble())
            o.put("iconFile", u.iconFile ?: "")
            arr.put(o)
        }
        root.put("units", arr)
        File(outDir, "units.json").writeText(root.toString(2), Charsets.UTF_8)

        val msg = "Imported ${units.size} units, $iconCount icons, $soundCount sounds."
        return ImportResult(units.size, iconCount, soundCount, msg)
    }

    fun loadUnitDefs(context: Context): List<UnitDef> {
        val importedFile = File(getImportDir(context), "units.json")
        val jsonText = if (importedFile.exists()) {
            importedFile.readText(Charsets.UTF_8)
        } else {
            context.assets.open("s44/units.json").bufferedReader().use { it.readText() }
        }
        return parseUnitsJson(jsonText)
    }

    fun loadIcon(context: Context, iconFile: String?): Bitmap? {
        if (iconFile.isNullOrBlank()) return null
        val file = File(getImportDir(context), iconFile)
        if (file.exists()) {
            return BitmapFactory.decodeFile(file.absolutePath)
        }
        return try {
            context.assets.open("s44/$iconFile").use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun loadSidePic(context: Context, faction: String): Bitmap? {
        val code = faction.lowercase(Locale.US)
        return try {
            context.assets.open("s44/sidepics/$code.png").use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun listSoundFiles(context: Context): List<File> {
        val dir = File(getImportDir(context), "sounds")
        return if (dir.exists()) dir.listFiles()?.filter { it.isFile } ?: emptyList() else emptyList()
    }

    private fun readEntryBytes(zis: ZipInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var read = zis.read(buf)
        while (read > 0) {
            out.write(buf, 0, read)
            read = zis.read(buf)
        }
        return out.toByteArray()
    }

    private fun parseUnitsJson(jsonText: String): List<UnitDef> {
        val result = mutableListOf<UnitDef>()
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("units") ?: return result
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val catName = o.optString("category", "INFANTRY")
            val cat = runCatching { UnitCategory.valueOf(catName) }.getOrDefault(UnitCategory.INFANTRY)
            result.add(
                UnitDef(
                    id = o.optString("id", "unit_$i"),
                    name = o.optString("name", "Unit $i"),
                    faction = o.optString("faction", "US"),
                    category = cat,
                    maxHp = o.optDouble("maxHp", 100.0).toFloat(),
                    speed = o.optDouble("speed", 1.1).toFloat(),
                    range = o.optDouble("range", 180.0).toFloat(),
                    damage = o.optDouble("damage", 20.0).toFloat(),
                    cooldown = o.optDouble("cooldown", 1.2).toFloat(),
                    cost = o.optInt("cost", 80),
                    sight = o.optDouble("sight", 280.0).toFloat(),
                    iconFile = o.optString("iconFile").ifBlank { null },
                    armor = o.optInt("armor", 0)
                )
            )
        }
        return result
    }
}
