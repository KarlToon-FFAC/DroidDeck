package com.droiddeck.launcher.input

enum class InputRole { PHYSICAL, PRIMARY, SECONDARY }

enum class InputControl(val id: String, val label: String, val dimensions: Int = 1) {
    A("a", "A"), B("b", "B"), X("x", "X"), Y("y", "Y"),
    LB("lb", "L1"), RB("rb", "R1"), SELECT("select", "View / Select"), START("start", "Menu / Start"),
    L3("l3", "L3"), R3("r3", "R3"), GUIDE("guide", "Steam / Guide"), QAM("qam", "Quick access"),
    UP("up", "D-pad up"), RIGHT("right", "D-pad right"), DOWN("down", "D-pad down"), LEFT("left", "D-pad left"),
    LT("lt", "L2"), RT("rt", "R2"), LS("ls", "Left stick", 2), RS("rs", "Right stick", 2),
    L4("l4", "L4"), R4("r4", "R4"), L5("l5", "L5"), R5("r5", "R5"),
    LEFT_PAD("left-pad", "Left trackpad", 2), RIGHT_PAD("right-pad", "Right trackpad", 2),
    LEFT_CLICK("left-click", "Left trackpad click"), RIGHT_CLICK("right-click", "Right trackpad click");

    val isPad: Boolean get() = ordinal <= RS.ordinal
    val isTrackpad: Boolean get() = this == LEFT_PAD || this == RIGHT_PAD

    companion object {
        val padControls = entries.filter { it.isPad }.toTypedArray()
        fun fromId(id: String) = entries.firstOrNull { it.id == id }
    }
}

enum class InputCommand { MENU, KEYBOARD, STEAM, QUICK_ACCESS, GAME_ZOOM_IN, GAME_ZOOM_OUT }

enum class TouchHoldTrigger(val key: String) {
    TOGGLE_TOUCH("toggle-touch"),
    HOLD_DRAG("hold-drag"),
    TOGGLE_LOCK("toggle-lock");

    companion object {
        fun fromKey(key: String?): TouchHoldTrigger = entries.firstOrNull { it.key == key } ?: TOGGLE_TOUCH
    }
}

enum class TouchHoldDragMode(val key: String) {
    AUTO("auto"),
    RELATIVE("relative"),
    DIRECT("direct");

    companion object {
        fun fromKey(key: String?): TouchHoldDragMode = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class GestureDragTarget(val key: String) {
    MIDDLE("middle"),
    RIGHT("right"),
    LEFT("left");

    companion object {
        fun fromKey(key: String?): GestureDragTarget = entries.firstOrNull { it.key == key } ?: MIDDLE
    }
}

enum class GestureDragTrigger(val key: String) {
    HOLD("hold"),
    TOGGLE("toggle"),
    ONE_SHOT("one-shot");

    companion object {
        fun fromKey(key: String?): GestureDragTrigger = entries.firstOrNull { it.key == key } ?: HOLD
    }
}

enum class GestureDragMovement(val key: String) {
    FOLLOW("follow"),
    DIRECT("direct"),
    RELATIVE("relative");

    companion object {
        fun fromKey(key: String?): GestureDragMovement = entries.firstOrNull { it.key == key } ?: FOLLOW
    }
}

sealed interface SlideStickHoldAction {
    data object None : SlideStickHoldAction
    data class Native(val target: InputControl? = null) : SlideStickHoldAction
    data class Keys(val codes: List<Int>) : SlideStickHoldAction
    data class MouseButton(val code: Int) : SlideStickHoldAction
}

sealed interface InputAction {
    data class Native(val target: InputControl? = null) : InputAction
    data object Disabled : InputAction
    data class Keys(val codes: List<Int>) : InputAction
    data class MouseButton(val code: Int) : InputAction
    data class Command(val command: InputCommand) : InputAction
    data class Directions(val up: Int, val right: Int, val down: Int, val left: Int, val diagonals: List<Int>? = null) : InputAction
    data class Pointer(val speed: Float = 900f) : InputAction
    data class Scroll(val speed: Float = 10f, val horizontal: Boolean = false) : InputAction
    data class TouchHoldLeft(
        val trigger: TouchHoldTrigger = TouchHoldTrigger.TOGGLE_TOUCH,
        val dragMode: TouchHoldDragMode = TouchHoldDragMode.AUTO,
        val sensitivity: Float = 1.0f,
        val moveBeforePress: Boolean = true,
        val dragDeadzoneDp: Int = 0,
        val highlightActive: Boolean = true,
    ) : InputAction
    data class GestureDragOverride(
        val target: GestureDragTarget = GestureDragTarget.MIDDLE,
        val trigger: GestureDragTrigger = GestureDragTrigger.HOLD,
        val movement: GestureDragMovement = GestureDragMovement.FOLLOW,
        val applyToLongPress: Boolean = true,
        val highlightActive: Boolean = true,
    ) : InputAction
    data class SlideStick(
        val target: SlideStickTarget = SlideStickTarget.LEFT,
        val holdAction: SlideStickHoldAction = SlideStickHoldAction.Native(),
        val releaseHoldMs: Int = SLIDE_STICK_RELEASE_HOLD_MS.toInt(),
        val deadZonePercent: Int = 11,
        val radiusScale: Float = 1.0f,
        val showIndicator: Boolean = true,
        val trigger: SlideStickTrigger = SlideStickTrigger.ON_RELEASE,
    ) : InputAction
    data class VirtualMenu(
        val menuId: String = "",
        val trigger: VirtualMenuTrigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE,
        val position: VirtualMenuPosition = VirtualMenuPosition.AT_BUTTON,
        val sizeScale: Float = 1.0f,
        val deadZonePercent: Int = VirtualMenus.DEFAULT_DEADZONE_PERCENT,
        val opacityPercent: Int = VirtualMenus.DEFAULT_OPACITY_PERCENT,
        val closeOnTrigger: Boolean = true,
        val highlightActive: Boolean = true,
    ) : InputAction
}

val InputAction.isSpecial: Boolean
    get() = this is InputAction.TouchHoldLeft || this is InputAction.SlideStick ||
        this is InputAction.GestureDragOverride || this is InputAction.VirtualMenu

data class InputProfile(
    val id: String,
    val bindings: Map<InputRole, Map<InputControl, InputAction>> = emptyMap(),
    val keys: List<PhysicalInputBinding> = emptyList(),
    val elements: Map<InputRole, Map<String, InputAction>> = emptyMap(),
    val clicks: Map<InputRole, Map<String, InputAction>> = emptyMap(),
) {
    fun action(role: InputRole, control: InputControl): InputAction =
        bindings[role]?.get(control) ?: InputAction.Native()

    fun withBinding(role: InputRole, control: InputControl, action: InputAction) =
        copy(bindings = bindings + (role to (bindings[role].orEmpty() + (control to action))))

    /** The host maps a controller's own buttons, so a remote controller applies the on-screen bindings alone. */
    fun onScreenOnly(): InputProfile {
        fun <T> Map<InputRole, T>.onScreen() = filterKeys { it == InputRole.PRIMARY }
        return InputProfile(id, bindings.onScreen(), elements = elements.onScreen(), clicks = clicks.onScreen())
    }

    fun elementAction(role: InputRole, id: String, control: InputControl): InputAction =
        elements[role]?.get(id) ?: if (id == "legacy:${control.id}") action(role, control) else InputAction.Disabled

    fun elementClickAction(role: InputRole, element: InputSurfaceElement): InputAction = clicks[role]?.get(element.id)
        ?: defaultElementClick(element, elementAction(role, element.id, element.control)) { action(role, it) }

    fun showsLeftMouseButton(role: InputRole, shown: List<InputSurfaceElement>, stock: InputProfile): Boolean = shown.any { element ->
        val action = elementAction(role, element.id, element.control).takeIf {
            elements[role]?.get(element.id) != stock.elements[role]?.get(element.id) || it != stock.elementAction(role, element.id, element.control)
        }
        val click = elementClickAction(role, element).takeIf {
            clicks[role]?.get(element.id) != stock.clicks[role]?.get(element.id) || it != stock.elementClickAction(role, element)
        }
        listOfNotNull(action, click).any {
            (it is InputAction.MouseButton && it.code == PointerGestures.BTN_LEFT) ||
                (it as? InputAction.SlideStick)?.holdAction == SlideStickHoldAction.MouseButton(PointerGestures.BTN_LEFT)
        }
    }

    companion object {
        const val GAME = "game"
        const val DESKTOP = "desktop"

        fun defaults(id: String): InputProfile {
            if (id != DESKTOP) return InputProfile(GAME)
            val desktop = mapOf(
                InputControl.LS to InputAction.Pointer(), InputControl.RS to InputAction.Scroll(),
                InputControl.A to InputAction.MouseButton(272), InputControl.B to InputAction.MouseButton(273),
                InputControl.X to InputAction.Keys(listOf(28)), InputControl.Y to InputAction.Keys(listOf(1)),
                InputControl.UP to InputAction.Keys(listOf(103)), InputControl.RIGHT to InputAction.Keys(listOf(106)),
                InputControl.DOWN to InputAction.Keys(listOf(108)), InputControl.LEFT to InputAction.Keys(listOf(105)),
                InputControl.LT to InputAction.MouseButton(273), InputControl.RT to InputAction.MouseButton(272),
                InputControl.LB to InputAction.Keys(listOf(29)), InputControl.RB to InputAction.Keys(listOf(56)),
                InputControl.SELECT to InputAction.Command(InputCommand.KEYBOARD),
                InputControl.START to InputAction.Command(InputCommand.MENU),
                InputControl.LEFT_PAD to InputAction.Scroll(), InputControl.RIGHT_PAD to InputAction.Pointer(),
                InputControl.LEFT_CLICK to InputAction.MouseButton(273), InputControl.RIGHT_CLICK to InputAction.MouseButton(272),
            )
            return InputProfile(DESKTOP, InputRole.entries.associateWith { desktop })
        }
    }
}

internal fun defaultElementClick(element: InputSurfaceElement, action: InputAction, legacy: (InputControl) -> InputAction): InputAction {
    fun click(control: InputControl) = when (control) {
        InputControl.LS -> InputControl.L3; InputControl.RS -> InputControl.R3
        InputControl.LEFT_PAD -> InputControl.LEFT_CLICK; InputControl.RIGHT_PAD -> InputControl.RIGHT_CLICK
        else -> null
    }
    if (!element.hasClick) return InputAction.Disabled
    if (element.id == "legacy:${element.control.id}") {
        val target = click(element.control) ?: return InputAction.Disabled
        return legacy(target).let { if (it is InputAction.Native && it.target == null) InputAction.Native(target) else it }
    }
    return (action as? InputAction.Native)?.let { click(it.target ?: element.control) }?.let { InputAction.Native(it) } ?: InputAction.Disabled
}

internal fun InputAction.validForClick(): Boolean = when (this) {
    is InputAction.Native -> target != null && target.dimensions == 1 && target != InputControl.LT && target != InputControl.RT
    is InputAction.SlideStick -> false
    is InputAction.TouchHoldLeft -> trigger != TouchHoldTrigger.HOLD_DRAG && validFor(InputControl.A)
    is InputAction.GestureDragOverride -> trigger != GestureDragTrigger.HOLD && validFor(InputControl.A)
    is InputAction.VirtualMenu -> trigger == VirtualMenuTrigger.TAP_TOGGLE && validFor(InputControl.A)
    else -> validFor(InputControl.A)
}

internal fun SlideStickHoldAction.validFor(control: InputControl): Boolean = when (this) {
    SlideStickHoldAction.None -> true
    is SlideStickHoldAction.Native -> target == null || (control.isPad == target.isPad && target.dimensions == 1 && !target.isTrackpad)
    is SlideStickHoldAction.Keys -> codes.isNotEmpty() && codes.size <= 8 && codes.distinct().size == codes.size && codes.all { it in 1..255 }
    is SlideStickHoldAction.MouseButton -> code in 272..276
}

internal fun InputAction.validFor(control: InputControl): Boolean = when (this) {
    is InputAction.Native -> target == null || (control.isPad == target.isPad && control.dimensions == target.dimensions &&
        (!control.isTrackpad && !target.isTrackpad || control.isTrackpad && target.isTrackpad))
    is InputAction.Keys -> codes.isNotEmpty() && codes.size <= 8 && codes.distinct().size == codes.size && codes.all { it in 1..255 }
    is InputAction.MouseButton -> code in 272..276
    is InputAction.Directions -> control.dimensions == 2 && listOf(up, right, down, left).all { it in 0..255 } && (diagonals == null || diagonals.size == 4 && diagonals.all { it in 0..255 })
    is InputAction.Pointer -> control.dimensions == 2 && speed.isFinite() && speed in 100f..3000f
    is InputAction.Scroll -> control.dimensions == 2 && speed.isFinite() && speed in 1f..60f
    is InputAction.TouchHoldLeft -> control.dimensions == 1 && sensitivity.isFinite() && sensitivity in 0.3f..3.0f && dragDeadzoneDp in 0..16
    is InputAction.GestureDragOverride -> control.dimensions == 1
    is InputAction.SlideStick -> control.dimensions == 1 && target != SlideStickTarget.NONE && releaseHoldMs in 0..250 &&
        deadZonePercent in 0..35 && radiusScale.isFinite() && radiusScale in 0.6f..2.0f && holdAction.validFor(control)
    is InputAction.VirtualMenu -> control.dimensions == 1 && menuId.length <= 128 &&
        sizeScale.isFinite() && sizeScale in 0.7f..1.6f &&
        deadZonePercent in 10..40 && opacityPercent in 40..100
    else -> true
}
