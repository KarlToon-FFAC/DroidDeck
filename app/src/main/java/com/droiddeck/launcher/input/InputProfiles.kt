package com.droiddeck.launcher.input

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object InputProfiles {
    const val AUTO = "auto"
    private const val VERSION = 1

    private fun prefs(context: Context) = context.getSharedPreferences("input-profiles", Context.MODE_PRIVATE)

    fun selection(context: Context): String = InputLibraries.read(context).selected

    fun select(context: Context, id: String) {
        InputLibraries.update(context) { library ->
            require(id == AUTO || library.profiles.any { it.id == id })
            library.copy(selected = id, selections = emptyMap())
        }
    }

    fun active(context: Context, desktop: Boolean): InputProfile {
        val library = InputLibraries.read(context)
        return library.compileActive(desktop)
    }

    fun read(context: Context, id: String): InputProfile {
        return InputLibraries.read(context).compile(id)
    }

    internal fun readLegacy(context: Context, id: String): InputProfile {
        migrate(context)
        var result = InputProfile.defaults(id)
        val stored = prefs(context).getString("profile.$id", null) ?: return result
        val document = runCatching { JSONObject(stored) }.getOrNull() ?: return result
        if (document.optInt("version") != VERSION) return result
        val bindings = document.optJSONArray("bindings") ?: return result
        for (i in 0 until minOf(bindings.length(), 256)) {
            val entry = bindings.optJSONObject(i) ?: continue
            val role = runCatching { InputRole.valueOf(entry.getString("role")) }.getOrNull() ?: continue
            val control = InputControl.fromId(entry.optString("control")) ?: continue
            val action = decode(entry.optJSONObject("action") ?: continue) ?: continue
            if (action.validFor(control)) result = result.withBinding(role, control, action)
        }
        val keys = document.optJSONArray("keys")
        if (keys != null) result = result.copy(keys = (0 until minOf(keys.length(), 64)).mapNotNull { i ->
            runCatching {
                val item = keys.getJSONObject(i)
                val action = decode(item.getJSONObject("action")) ?: return@mapNotNull null
                if (!action.validFor(InputControl.A) || action is InputAction.Native && action.target != null) return@mapNotNull null
                val key = PhysicalInputKey(item.getString("device"), item.getString("name"), item.getInt("keyCode"), item.getInt("scanCode"))
                if (key.device.isBlank() || key.keyCode < 0 || key.scanCode < 0) return@mapNotNull null
                PhysicalInputBinding(key, action)
            }.getOrNull()
        }.distinctBy { Triple(it.key.device, it.key.keyCode, it.key.scanCode) })
        return result
    }

    fun save(context: Context, profile: InputProfile) {
        InputLibraries.update(context) { library ->
            val definition = library.profile(profile.id)
            var updated = library
            for (role in InputRole.entries) {
                val preset = updated.preset(definition.binding(role))
                updated = updated.withPreset(preset.copy(controls = profile.bindings[role].orEmpty(),
                    elements = profile.elements[role].orEmpty(), keys = if (role == InputRole.PHYSICAL) profile.keys else emptyList(),
                    clicks = profile.clicks[role].orEmpty()))
            }
            updated
        }
    }

    private fun saveLegacy(context: Context, profile: InputProfile) {
        val bindings = JSONArray()
        for ((role, controls) in profile.bindings) for ((control, action) in controls) {
            require(action.validFor(control))
            bindings.put(JSONObject().put("role", role.name).put("control", control.id).put("action", encode(action)))
        }
        val keys = JSONArray()
        for (binding in profile.keys) keys.put(JSONObject().put("device", binding.key.device).put("name", binding.key.name)
            .put("keyCode", binding.key.keyCode).put("scanCode", binding.key.scanCode).put("action", encode(binding.action)))
        prefs(context).edit().putString("profile.${profile.id}", JSONObject()
            .put("version", VERSION).put("id", profile.id).put("bindings", bindings).put("keys", keys).toString()).apply()
    }

    fun reset(context: Context, id: String) = InputLibraries.update(context) { it.resetProfile(id) }.let { }

    fun resetAll(context: Context) {
        prefs(context).edit().clear().putBoolean("migrated", true).apply()
        InputSurfaceLayout.resetAll(context)
        VirtualMenus.resetAll(context)
    }

    private fun migrate(context: Context) {
        val p = prefs(context)
        if (p.getBoolean("migrated", false)) return
        var game = InputProfile.defaults(InputProfile.GAME)
        val old = ControllerPrefs.read(context)
        for ((id, target) in old.mapping) {
            val source = InputControl.fromId(id) ?: continue
            val action = if (target == ControllerPrefs.OFF) InputAction.Disabled
            else InputAction.Native(InputControl.fromId(target) ?: continue)
            if (target != id) game = game.withBinding(InputRole.PRIMARY, source, action)
        }
        if (old.selectSteam) game = game.withBinding(InputRole.PHYSICAL, InputControl.SELECT, InputAction.Native(InputControl.GUIDE))
        if (!p.contains("profile.${InputProfile.GAME}")) saveLegacy(context, game)
        if (old.selectSteam && !p.contains("profile.${InputProfile.DESKTOP}")) {
            saveLegacy(context, InputProfile.defaults(InputProfile.DESKTOP)
                .withBinding(InputRole.PHYSICAL, InputControl.SELECT, InputAction.Native(InputControl.GUIDE)))
        }
        p.edit().putBoolean("migrated", true).apply()
    }

    internal fun encode(action: InputAction): JSONObject = JSONObject().apply {
        when (action) {
            is InputAction.Native -> { put("type", "native"); action.target?.let { put("target", it.id) } }
            InputAction.Disabled -> put("type", "disabled")
            is InputAction.Keys -> { put("type", "keys"); put("codes", JSONArray(action.codes)) }
            is InputAction.MouseButton -> { put("type", "button"); put("code", action.code) }
            is InputAction.Command -> { put("type", "command"); put("command", action.command.name) }
            is InputAction.Directions -> { put("type", "directions"); put("codes", JSONArray(listOf(action.up, action.right, action.down, action.left))); action.diagonals?.let { put("diagonals", JSONArray(it)) } }
            is InputAction.Pointer -> { put("type", "pointer"); put("speed", action.speed.toDouble()) }
            is InputAction.Scroll -> { put("type", "scroll"); put("speed", action.speed.toDouble()); put("horizontal", action.horizontal) }
            is InputAction.TouchHoldLeft -> {
                put("type", "touch-hold-left")
                put("trigger", action.trigger.key)
                put("dragMode", action.dragMode.key)
                put("sensitivity", action.sensitivity.toDouble())
                put("moveBeforePress", action.moveBeforePress)
                put("dragDeadzoneDp", action.dragDeadzoneDp)
                put("highlightActive", action.highlightActive)
            }
            is InputAction.GestureDragOverride -> {
                put("type", "gesture-drag-override")
                put("target", action.target.key)
                put("trigger", action.trigger.key)
                put("movement", action.movement.key)
                put("applyToLongPress", action.applyToLongPress)
                put("highlightActive", action.highlightActive)
            }
            is InputAction.SlideStick -> {
                put("type", "slide-stick")
                put("target", action.target.key)
                put("holdAction", JSONObject().apply {
                    when (val ha = action.holdAction) {
                        SlideStickHoldAction.None -> put("type", "none")
                        is SlideStickHoldAction.Native -> {
                            put("type", "native")
                            ha.target?.let { put("target", it.id) }
                        }
                        is SlideStickHoldAction.Keys -> {
                            put("type", "keys")
                            put("codes", JSONArray(ha.codes))
                        }
                        is SlideStickHoldAction.MouseButton -> {
                            put("type", "button")
                            put("code", ha.code)
                        }
                    }
                })
                put("releaseHoldMs", action.releaseHoldMs)
                put("deadZonePercent", action.deadZonePercent)
                put("radiusScale", action.radiusScale.toDouble())
                put("showIndicator", action.showIndicator)
                put("trigger", action.trigger.key)
            }
            is InputAction.VirtualMenu -> {
                put("type", "virtual-menu")
                put("menuId", action.menuId)
                put("trigger", action.trigger.key)
                put("position", action.position.key)
                put("sizeScale", action.sizeScale.toDouble())
                put("deadZonePercent", action.deadZonePercent)
                put("opacityPercent", action.opacityPercent)
                put("closeOnTrigger", action.closeOnTrigger)
                put("highlightActive", action.highlightActive)
            }
        }
    }

    internal fun decode(json: JSONObject): InputAction? = runCatching {
        when (json.getString("type")) {
            "native" -> InputAction.Native(if (json.has("target")) InputControl.fromId(json.getString("target")) ?: return null else null)
            "disabled" -> InputAction.Disabled
            "keys" -> InputAction.Keys(json.getJSONArray("codes").let { a -> (0 until a.length()).map { a.getInt(it) } })
            "button" -> InputAction.MouseButton(json.getInt("code"))
            "command" -> InputAction.Command(InputCommand.valueOf(json.getString("command")))
            "directions" -> json.getJSONArray("codes").let { InputAction.Directions(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3), json.optJSONArray("diagonals")?.let { d -> (0 until d.length()).map { d.getInt(it) } }) }
            "pointer" -> InputAction.Pointer(json.getDouble("speed").toFloat())
            "scroll" -> InputAction.Scroll(json.getDouble("speed").toFloat(), json.optBoolean("horizontal", false))
            "touch-hold-left" -> InputAction.TouchHoldLeft(
                trigger = TouchHoldTrigger.fromKey(json.optString("trigger", "")),
                dragMode = TouchHoldDragMode.fromKey(json.optString("dragMode", "")),
                sensitivity = json.optDouble("sensitivity", 1.0).toFloat(),
                moveBeforePress = json.optBoolean("moveBeforePress", true),
                dragDeadzoneDp = json.optInt("dragDeadzoneDp", 0),
                highlightActive = json.optBoolean("highlightActive", true),
            )
            "gesture-drag-override" -> InputAction.GestureDragOverride(
                target = GestureDragTarget.fromKey(json.optString("target", "")),
                trigger = GestureDragTrigger.fromKey(json.optString("trigger", "")),
                movement = GestureDragMovement.fromKey(json.optString("movement", "")),
                applyToLongPress = json.optBoolean("applyToLongPress", true),
                highlightActive = json.optBoolean("highlightActive", true),
            )
            "slide-stick" -> {
                val target = SlideStickTarget.fromKey(json.optString("target", ""))
                if (target == SlideStickTarget.NONE) return null
                val holdAction = if (!json.has("holdAction") || json.isNull("holdAction")) {
                    SlideStickHoldAction.Native()
                } else {
                    val holdJson = json.getJSONObject("holdAction")
                    when (holdJson.getString("type")) {
                        "none" -> SlideStickHoldAction.None
                        "native" -> SlideStickHoldAction.Native(
                            if (holdJson.has("target") && !holdJson.isNull("target")) InputControl.fromId(holdJson.getString("target")) ?: return null else null,
                        )
                        "keys" -> {
                            val codes = holdJson.getJSONArray("codes").let { a -> (0 until a.length()).map { a.getInt(it) } }
                            if (codes.isEmpty()) return null
                            SlideStickHoldAction.Keys(codes)
                        }
                        "button" -> SlideStickHoldAction.MouseButton(holdJson.getInt("code"))
                        else -> return null
                    }
                }
                InputAction.SlideStick(
                    target = target,
                    holdAction = holdAction,
                    releaseHoldMs = json.optInt("releaseHoldMs", SLIDE_STICK_RELEASE_HOLD_MS.toInt()),
                    deadZonePercent = json.optInt("deadZonePercent", 11),
                    radiusScale = json.optDouble("radiusScale", 1.0).toFloat(),
                    showIndicator = json.optBoolean("showIndicator", true),
                    trigger = SlideStickTrigger.fromKey(json.optString("trigger", "")),
                )
            }
            "virtual-menu" -> InputAction.VirtualMenu(
                menuId = if (json.isNull("menuId")) "" else json.optString("menuId", ""),
                trigger = VirtualMenuTrigger.fromKey(if (json.isNull("trigger")) null else json.optString("trigger", "")),
                position = VirtualMenuPosition.fromKey(if (json.isNull("position")) null else json.optString("position", "")),
                sizeScale = json.optDouble("sizeScale", 1.0).toFloat(),
                deadZonePercent = json.optInt("deadZonePercent", VirtualMenus.DEFAULT_DEADZONE_PERCENT),
                opacityPercent = json.optInt("opacityPercent", VirtualMenus.DEFAULT_OPACITY_PERCENT),
                closeOnTrigger = json.optBoolean("closeOnTrigger", true),
                highlightActive = json.optBoolean("highlightActive", true),
            )
            else -> null
        }
    }.getOrNull()
}
