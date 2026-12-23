package com.droiddeck.launcher.input

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

enum class VirtualMenuStyle(val key: String) {
    RADIAL("radial"),
    GRID("grid");

    companion object {
        fun fromKey(key: String?): VirtualMenuStyle = entries.firstOrNull { it.key == key } ?: RADIAL
    }
}

enum class VirtualMenuTrigger(val key: String) {
    HOLD_SLIDE_RELEASE("hold-slide-release"),
    TAP_TOGGLE("tap-toggle");

    companion object {
        fun fromKey(key: String?): VirtualMenuTrigger = entries.firstOrNull { it.key == key } ?: HOLD_SLIDE_RELEASE
    }
}

enum class VirtualMenuPosition(val key: String) {
    AT_BUTTON("at-button"),
    SCREEN_CENTER("screen-center");

    companion object {
        fun fromKey(key: String?): VirtualMenuPosition = entries.firstOrNull { it.key == key } ?: AT_BUTTON
    }
}

sealed interface VirtualMenuAction {
    data object None : VirtualMenuAction
    data class Keys(val codes: List<Int>, val holdMs: Int = DEFAULT_PULSE_MS) : VirtualMenuAction
    data class MouseButton(val code: Int, val holdMs: Int = DEFAULT_PULSE_MS) : VirtualMenuAction
    data class GamepadButton(val control: InputControl, val holdMs: Int = DEFAULT_PULSE_MS) : VirtualMenuAction
    data class Command(val command: InputCommand) : VirtualMenuAction

    companion object {
        const val DEFAULT_PULSE_MS = 50
        const val MIN_PULSE_MS = 20
        const val MAX_PULSE_MS = 300
    }
}

fun VirtualMenuAction.valid(): Boolean = when (this) {
    VirtualMenuAction.None -> true
    is VirtualMenuAction.Keys -> codes.isNotEmpty() && codes.size <= 8 &&
        codes.distinct().size == codes.size &&
        codes.all { it in 1..255 } &&
        holdMs in VirtualMenuAction.MIN_PULSE_MS..VirtualMenuAction.MAX_PULSE_MS
    is VirtualMenuAction.MouseButton -> code in 272..276 &&
        holdMs in VirtualMenuAction.MIN_PULSE_MS..VirtualMenuAction.MAX_PULSE_MS
    is VirtualMenuAction.GamepadButton -> control.dimensions == 1 && !control.isTrackpad &&
        holdMs in VirtualMenuAction.MIN_PULSE_MS..VirtualMenuAction.MAX_PULSE_MS
    is VirtualMenuAction.Command -> true
}

data class VirtualMenuItem(
    val id: String = newInputId(),
    val label: String = "",
    val icon: Int = 0,
    val action: VirtualMenuAction = VirtualMenuAction.None,
)

data class SavedVirtualMenu(
    val id: String = newInputId(),
    val name: String,
    val style: VirtualMenuStyle = VirtualMenuStyle.RADIAL,
    val columns: Int = 3,
    val items: List<VirtualMenuItem> = emptyList(),
)

enum class VirtualMenuTemplate {
    RADIAL_NUMBERS_6,
    GRID_NUMBERS_9,
    RADIAL_FUNCTION_6,
    GRID_PC_SHORTCUTS,
}

object VirtualMenus {
    const val MAX_MENUS = 64
    const val MAX_ITEMS = 16
    const val MIN_COLUMNS = 2
    const val MAX_COLUMNS = 4
    const val DEFAULT_DEADZONE_PERCENT = 22
    const val DEFAULT_OPACITY_PERCENT = 88

    private const val PREFS_NAME = "virtual-menus"
    private const val KEY_MENUS = "menus"
    private const val VERSION = 1
    private const val MAX_JSON_BYTES = 512_000

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun read(context: Context): List<SavedVirtualMenu> {
        val raw = prefs(context).getString(KEY_MENUS, null) ?: return emptyList()
        return decodeAll(raw).orEmpty()
    }

    fun get(context: Context, id: String): SavedVirtualMenu? {
        if (id.isBlank()) return null
        return read(context).firstOrNull { it.id == id }
    }

    fun upsert(context: Context, menu: SavedVirtualMenu): List<SavedVirtualMenu> {
        val valid = validateMenu(menu)
        val updated = synchronized(this) {
            val current = read(context).toMutableList()
            val index = current.indexOfFirst { it.id == valid.id }
            if (index >= 0) {
                current[index] = valid
            } else {
                require(current.size < MAX_MENUS) { "At most $MAX_MENUS virtual menus are allowed." }
                current.add(valid)
            }
            val encoded = encodeAll(current)
            require(encoded.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) {
                "Virtual menus exceed the maximum saved size."
            }
            prefs(context).edit().putString(KEY_MENUS, encoded).apply()
            current.toList()
        }
        notifyListeners()
        return updated
    }

    fun duplicate(context: Context, id: String, copyName: String): SavedVirtualMenu? {
        val source = get(context, id) ?: return null
        val copy = validateMenu(
            source.copy(
                id = newInputId(),
                name = copyName,
                items = source.items.map { it.copy(id = newInputId()) },
            ),
        )
        upsert(context, copy)
        return copy
    }

    fun remove(context: Context, id: String): List<SavedVirtualMenu> {
        val result = synchronized(this) {
            val current = read(context)
            val filtered = current.filterNot { it.id == id }
            if (filtered.size == current.size) return current
            prefs(context).edit().putString(KEY_MENUS, encodeAll(filtered)).apply()
            filtered
        }
        notifyListeners()
        return result
    }

    fun resetAll(context: Context) {
        synchronized(this) {
            prefs(context).edit().clear().apply()
        }
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun menuUsesPointer(context: Context, menuId: String): Boolean =
        get(context, menuId)?.items?.any { it.action is VirtualMenuAction.MouseButton } == true

    fun createBlank(name: String, style: VirtualMenuStyle): SavedVirtualMenu = SavedVirtualMenu(
        name = name,
        style = style,
        columns = 3,
        items = List(6) { VirtualMenuItem() },
    )

    fun createFromTemplate(template: VirtualMenuTemplate, name: String): SavedVirtualMenu = when (template) {
        VirtualMenuTemplate.RADIAL_NUMBERS_6 -> SavedVirtualMenu(
            name = name,
            style = VirtualMenuStyle.RADIAL,
            columns = 3,
            items = (0 until 6).map { i ->
                VirtualMenuItem(label = "${i + 1}", action = VirtualMenuAction.Keys(listOf(2 + i)))
            },
        )
        VirtualMenuTemplate.GRID_NUMBERS_9 -> SavedVirtualMenu(
            name = name,
            style = VirtualMenuStyle.GRID,
            columns = 3,
            items = (0 until 9).map { i ->
                VirtualMenuItem(label = "${i + 1}", action = VirtualMenuAction.Keys(listOf(2 + i)))
            },
        )
        VirtualMenuTemplate.RADIAL_FUNCTION_6 -> SavedVirtualMenu(
            name = name,
            style = VirtualMenuStyle.RADIAL,
            columns = 3,
            items = (0 until 6).map { i ->
                VirtualMenuItem(label = "F${i + 1}", action = VirtualMenuAction.Keys(listOf(59 + i)))
            },
        )
        VirtualMenuTemplate.GRID_PC_SHORTCUTS -> SavedVirtualMenu(
            name = name,
            style = VirtualMenuStyle.GRID,
            columns = 3,
            items = listOf(
                "Esc" to 1,
                "Tab" to 15,
                "I" to 23,
                "M" to 50,
                "E" to 18,
                "R" to 19,
            ).map { (label, code) ->
                VirtualMenuItem(label = label, action = VirtualMenuAction.Keys(listOf(code)))
            },
        )
    }

    fun validateMenu(menu: SavedVirtualMenu): SavedVirtualMenu {
        require(menu.id.isNotBlank() && menu.id.length <= 128)
        val trimmedName = menu.name.trim()
        require(trimmedName.isNotEmpty() && trimmedName.length <= 80)
        require(menu.columns in MIN_COLUMNS..MAX_COLUMNS)
        require(menu.items.size in 1..MAX_ITEMS)
        val seenIds = HashSet<String>(menu.items.size)
        val normalizedItems = menu.items.map { item ->
            require(item.id.isNotBlank() && item.id.length <= 128 && seenIds.add(item.id))
            val trimmedLabel = item.label.trim()
            require(trimmedLabel.length <= 32)
            require(item.icon == 0 || InputButtonIcons.has(item.icon))
            require(item.action.valid())
            item.copy(label = trimmedLabel)
        }
        return menu.copy(name = trimmedName, items = normalizedItems)
    }

    internal fun encodeAll(menus: List<SavedVirtualMenu>): String {
        require(menus.size <= MAX_MENUS)
        val seenMenuIds = HashSet<String>(menus.size)
        val array = JSONArray()
        for (menu in menus) {
            val valid = validateMenu(menu)
            require(seenMenuIds.add(valid.id))
            val items = JSONArray()
            for (item in valid.items) {
                items.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("label", item.label)
                        .put("icon", item.icon)
                        .put("action", encodeAction(item.action)),
                )
            }
            array.put(
                JSONObject()
                    .put("id", valid.id)
                    .put("name", valid.name)
                    .put("style", valid.style.key)
                    .put("columns", valid.columns)
                    .put("items", items),
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("menus", array)
            .toString()
    }

    internal fun decodeAll(raw: String): List<SavedVirtualMenu>? {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_JSON_BYTES) return null
        return runCatching {
            val doc = JSONObject(raw)
            if (doc.optInt("version", -1) != VERSION) return null
            val array = doc.getJSONArray("menus")
            require(array.length() <= MAX_MENUS)
            val seenMenuIds = HashSet<String>(array.length())
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                val itemsArray = obj.getJSONArray("items")
                val items = (0 until itemsArray.length()).map { j ->
                    val itemObj = itemsArray.getJSONObject(j)
                    val action = if (!itemObj.has("action") || itemObj.isNull("action")) {
                        VirtualMenuAction.None
                    } else {
                        decodeAction(itemObj.getJSONObject("action")) ?: return null
                    }
                    VirtualMenuItem(
                        id = itemObj.getString("id"),
                        label = if (itemObj.isNull("label")) "" else itemObj.optString("label", ""),
                        icon = itemObj.optInt("icon", 0),
                        action = action,
                    )
                }
                val valid = validateMenu(
                    SavedVirtualMenu(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        style = VirtualMenuStyle.fromKey(if (obj.isNull("style")) null else obj.optString("style", "")),
                        columns = obj.optInt("columns", 3),
                        items = items,
                    ),
                )
                require(seenMenuIds.add(valid.id))
                valid
            }
        }.getOrNull()
    }

    private fun encodeAction(action: VirtualMenuAction): JSONObject = JSONObject().apply {
        when (action) {
            VirtualMenuAction.None -> put("type", "none")
            is VirtualMenuAction.Keys -> {
                put("type", "keys")
                put("codes", JSONArray(action.codes))
                put("holdMs", action.holdMs)
            }
            is VirtualMenuAction.MouseButton -> {
                put("type", "button")
                put("code", action.code)
                put("holdMs", action.holdMs)
            }
            is VirtualMenuAction.GamepadButton -> {
                put("type", "gamepad")
                put("control", action.control.id)
                put("holdMs", action.holdMs)
            }
            is VirtualMenuAction.Command -> {
                put("type", "command")
                put("command", action.command.name)
            }
        }
    }

    private fun decodeAction(json: JSONObject): VirtualMenuAction? = runCatching {
        when (json.getString("type")) {
            "none" -> VirtualMenuAction.None
            "keys" -> VirtualMenuAction.Keys(
                codes = json.getJSONArray("codes").let { a -> (0 until a.length()).map { a.getInt(it) } },
                holdMs = json.optInt("holdMs", VirtualMenuAction.DEFAULT_PULSE_MS),
            )
            "button" -> VirtualMenuAction.MouseButton(
                code = json.getInt("code"),
                holdMs = json.optInt("holdMs", VirtualMenuAction.DEFAULT_PULSE_MS),
            )
            "gamepad" -> {
                val control = InputControl.fromId(json.getString("control")) ?: return null
                VirtualMenuAction.GamepadButton(
                    control = control,
                    holdMs = json.optInt("holdMs", VirtualMenuAction.DEFAULT_PULSE_MS),
                )
            }
            "command" -> VirtualMenuAction.Command(InputCommand.valueOf(json.getString("command")))
            else -> null
        }
    }.getOrNull()

    private fun notifyListeners() {
        for (listener in listeners) listener()
    }
}
