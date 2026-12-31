package com.droiddeck.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.*

/** The action being edited, with what each kind of action was set to so switching kinds and back loses nothing. */
internal class InputActionDraft(initial: InputAction) {
    var action by mutableStateOf(initial)
    private val drafts = mutableMapOf<String, InputAction>()
    var specialType by mutableStateOf(typeOf(initial).takeIf { it == "touch-hold-left" || it == "slide-stick" || it == "gesture-drag-override" || it == "virtual-menu" } ?: "touch-hold-left")
        private set
    var localType by mutableStateOf(typeOf(initial).takeUnless { it == "native" || it == "disabled" || it == "touch-hold-left" || it == "slide-stick" || it == "gesture-drag-override" || it == "virtual-menu" } ?: "keys")
        private set

    fun switch(type: String, initial: () -> InputAction) {
        drafts[typeOf(action)] = action
        action = drafts[type] ?: initial()
        if (type == "touch-hold-left" || type == "slide-stick" || type == "gesture-drag-override" || type == "virtual-menu") specialType = type
        else if (type != "native" && type != "disabled") localType = type
    }

    companion object {
        fun typeOf(action: InputAction): String = when (action) {
            is InputAction.Native -> "native"; InputAction.Disabled -> "disabled"
            is InputAction.MouseButton -> "mouse"; is InputAction.Command -> "command"
            is InputAction.Pointer -> "pointer"; is InputAction.Scroll -> "scroll"
            is InputAction.Directions -> "directions"; is InputAction.TouchHoldLeft -> "touch-hold-left"
            is InputAction.SlideStick -> "slide-stick"; is InputAction.GestureDragOverride -> "gesture-drag-override"
            is InputAction.VirtualMenu -> "virtual-menu"
            is InputAction.Keys -> "keys"
        }
    }
}

internal fun InputAction.validAs(control: InputControl, element: InputSurfaceElement?, click: Boolean) =
    if (click) validForClick() else if (element != null) validFor(element) else validFor(control)

@Composable
internal fun InputActionEditor(
    control: InputControl, current: InputAction, title: String, onBack: () -> Unit, onSave: (InputAction) -> Unit,
    element: InputSurfaceElement? = null, nativeTargets: Boolean = true, detail: String? = null,
    properties: (@Composable ColumnScope.(InputAction) -> Unit)? = null,
    click: Boolean = false,
) {
    val host = rememberMenuHost()
    val draft = remember(current, title) { InputActionDraft(current) }
    BackHandler(onBack = onBack)
    SettingsPage(host, title, onBack, eyebrow = stringResource(R.string.input_properties), lede = detail,
        action = { PrimaryButton(stringResource(R.string.gesture_save_changes), enabled = draft.action.validAs(control, element, click),
            modifier = Modifier.testTag("input-action-save")) { onSave(draft.action) } }) {
        properties?.invoke(this, draft.action)
        Spacer(Modifier.height(12.dp))
        InputActionFields(host, control, draft, element, nativeTargets, click)
    }
}

/** Where an action goes (the controller, DroidDeck's own input, special, or nowhere) and its settings. Edits [draft] in place. */
@Composable
internal fun InputActionFields(
    host: MenuHost, control: InputControl, draft: InputActionDraft,
    element: InputSurfaceElement? = null, nativeTargets: Boolean = true, click: Boolean = false,
    kit: PadKit? = null,
) {
    val context = LocalContext.current
    var keys by remember { mutableStateOf(false) }
    var direction by remember { mutableStateOf<Int?>(null) }
    val specialAvailable = control.dimensions == 1
    var specialDetails by remember(element?.id, control, click) { mutableStateOf(false) }
    LaunchedEffect(draft.action.isSpecial) { if (!draft.action.isSpecial) specialDetails = false }
    fun switchToSpecial(type: String) {
        val slideStickAllowed = specialSlideStickAllowed(element, click)
        val targetType = type.takeIf {
            (it != "slide-stick" || slideStickAllowed) &&
                (it != "virtual-menu" || element != null)
        } ?: "touch-hold-left"
        draft.switch(targetType) {
            when (targetType) {
                "slide-stick" -> InputAction.SlideStick()
                "gesture-drag-override" -> InputAction.GestureDragOverride(
                    trigger = if (slideStickAllowed) GestureDragTrigger.HOLD else GestureDragTrigger.TOGGLE,
                )
                "virtual-menu" -> InputAction.VirtualMenu(
                    menuId = VirtualMenus.read(context).firstOrNull()?.id.orEmpty(),
                    trigger = if (slideStickAllowed) VirtualMenuTrigger.HOLD_SLIDE_RELEASE else VirtualMenuTrigger.TAP_TOGGLE,
                )
                else -> InputAction.TouchHoldLeft()
            }
        }
    }
    val nativeOptions = remember(control, element, nativeTargets, click) {
        (listOf(InputAction.Native()) + if (nativeTargets) InputControl.entries.map { InputAction.Native(it) } else emptyList())
            .filter { it.validAs(control, element, click) }
    }
    if (specialAvailable) {
        val route = when {
            draft.action is InputAction.Native -> 0
            draft.action.isSpecial -> 2
            draft.action == InputAction.Disabled -> 3
            else -> 1
        }
        SheetChips(
            listOf(
                stringResource(R.string.flow_route_pad),
                stringResource(R.string.flow_route_keys),
                stringResource(R.string.flow_route_special),
                stringResource(R.string.flow_route_none),
            ),
            route,
            width = 56.dp,
            useDropdown = { false },
        ) {
            when (it) {
                0 -> draft.switch("native") { nativeOptions.firstOrNull() ?: InputAction.Disabled }
                1 -> draft.switch(draft.localType) { InputAction.Keys(listOf(28)) }
                2 -> switchToSpecial(draft.specialType)
                3 -> draft.switch("disabled") { InputAction.Disabled }
            }
        }
    } else {
        val route = when (draft.action) { is InputAction.Native -> 0; InputAction.Disabled -> 2; else -> 1 }
        SheetChips(listOf(stringResource(R.string.flow_route_pad), stringResource(R.string.flow_route_keys), stringResource(R.string.flow_route_none)), route, width = 64.dp) {
            when (it) {
                0 -> draft.switch("native") { nativeOptions.firstOrNull() ?: InputAction.Disabled }
                2 -> draft.switch("disabled") { InputAction.Disabled }
                else -> draft.switch(draft.localType) { InputAction.Keys(listOf(28)) }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    when {
        draft.action is InputAction.Native -> SettingsGroup(stringResource(R.string.flow_route_pad)) {
            ChoiceRow(host, "native-target", stringResource(R.string.flow_acts_as), stringResource(R.string.input_controller_route_hint),
                nativeOptions.map { option ->
                    val label = option.target?.let { kit?.label(it) ?: it.label }
                        ?: if (nativeTargets) stringResource(R.string.flow_as_itself,
                            if (element?.dpadPiece == true) stringResource(R.string.input_element_dpad) else kit?.label(control) ?: control.label)
                        else stringResource(R.string.input_normal_binding)
                    option to label
                },
                draft.action as InputAction.Native) { draft.action = it }
        }
        draft.action.isSpecial -> if (specialDetails) {
            SpecialActionDetailPane(host, draft.action, { draft.action = it }) {
                host.open = null
                specialDetails = false
            }
        } else {
            SpecialActionFields(
                host, control, element, click, draft.action,
                onActionChange = { draft.action = it },
                onSwitchSpecial = ::switchToSpecial,
                onOpenDetails = {
                    host.open = null
                    specialDetails = true
                },
            )
        }
        draft.action == InputAction.Disabled -> Text(stringResource(R.string.input_disabled_hint), Modifier.padding(16.dp))
        else -> {
            val types = listOf("keys" to stringResource(R.string.input_keys), "mouse" to stringResource(R.string.input_mouse_click),
                "command" to stringResource(R.string.input_command)) + if (control.dimensions == 2) listOf(
                "pointer" to stringResource(R.string.input_pointer), "scroll" to stringResource(R.string.input_scroll),
                "directions" to stringResource(R.string.input_direction_keys)) else emptyList()
            val type = when (draft.action) { is InputAction.MouseButton -> "mouse"; is InputAction.Command -> "command";
                is InputAction.Pointer -> "pointer"; is InputAction.Scroll -> "scroll"; is InputAction.Directions -> "directions"; else -> "keys" }
            SettingsGroup(stringResource(R.string.input_action)) {
                ChoiceRow(host, "action-type", stringResource(R.string.input_action), null, types, type) {
                    draft.switch(it) { when (it) { "mouse" -> InputAction.MouseButton(272); "command" -> InputAction.Command(InputCommand.MENU);
                        "pointer" -> InputAction.Pointer(); "scroll" -> InputAction.Scroll();
                        "directions" -> InputAction.Directions(103, 106, 108, 105);
                        else -> InputAction.Keys(listOf(28)) } }
                }
                if (!click && draft.action !is InputAction.Pointer && draft.action !is InputAction.Scroll && draft.action !is InputAction.Directions) {
                    val hint = when {
                        control.isTrackpad -> R.string.input_contact_action_hint
                        control.dimensions == 2 -> R.string.input_axis_action_hint
                        control == InputControl.LT || control == InputControl.RT -> R.string.input_trigger_action_hint
                        else -> null
                    }
                    hint?.let { Text(stringResource(it), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                when (val action = draft.action) {
                    is InputAction.Keys -> ActionRow(stringResource(R.string.input_keys), actionLabel(action), stringResource(R.string.ctrl_edit), { keys = true })
                    is InputAction.MouseButton -> ChoiceRow(host, "mouse-button", stringResource(R.string.input_mouse_click), null,
                        (272..274).map { it to actionLabel(InputAction.MouseButton(it)) }, action.code) { draft.action = InputAction.MouseButton(it) }
                    is InputAction.Command -> ChoiceRow(host, "command", stringResource(R.string.input_command), null,
                        InputCommand.entries.map { it to commandLabel(it) }, action.command) { draft.action = InputAction.Command(it) }
                    is InputAction.Pointer -> {
                        Text(stringResource(R.string.input_pointer_speed, action.speed.toInt()), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface)
                        Slider(action.speed, { draft.action = action.copy(speed = it) }, valueRange = 100f..3000f, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    is InputAction.Scroll -> {
                        ChoiceRow(host, "scroll-axis", stringResource(R.string.input_scroll_axis), null,
                            listOf(false to stringResource(R.string.input_vertical), true to stringResource(R.string.input_horizontal)), action.horizontal) {
                            draft.action = action.copy(horizontal = it)
                        }
                        Text(stringResource(R.string.input_scroll_speed, action.speed.toInt()), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurface)
                        Slider(action.speed, { draft.action = action.copy(speed = it) }, valueRange = 1f..60f, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    is InputAction.Directions -> {
                        ToggleRow(host, "direction-diagonals", stringResource(R.string.input_diagonal_keys), stringResource(R.string.input_diagonal_keys_hint), action.diagonals != null) {
                            draft.action = action.copy(diagonals = if (it) action.diagonals ?: listOf(0, 0, 0, 0) else null)
                        }
                        val codes = listOf(action.up, action.right, action.down, action.left) + action.diagonals.orEmpty()
                        val arrows = listOf("↑", "→", "↓", "←", "↗", "↘", "↙", "↖")
                        codes.forEachIndexed { i, code ->
                            ActionRow(arrows[i], if (code == 0) stringResource(if (i < 4) R.string.input_disabled else R.string.input_diagonal_neighbors) else pcKeyLabel(context, code), stringResource(R.string.ctrl_edit), { direction = i })
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
    if (keys) KeyCombinationPicker(onDismiss = { keys = false }, initial = (draft.action as? InputAction.Keys)?.codes.orEmpty(),
        sequence = true, sequenceLimit = 8, title = stringResource(R.string.input_keys), confirm = stringResource(R.string.gesture_save_changes), onAdd = {
            draft.action = InputAction.Keys(it.sortedBy { code -> if (code in PC_MODIFIERS) 0 else 1 }); keys = false
        })
    direction?.let { at ->
        val action = draft.action as? InputAction.Directions ?: return@let
        val codes = listOf(action.up, action.right, action.down, action.left) + action.diagonals.orEmpty()
        KeyCombinationPicker(onDismiss = { direction = null }, initial = listOf(codes[at]).filter { it != 0 }, sequence = true, sequenceLimit = 1, allowEmpty = true,
            title = stringResource(R.string.input_direction_keys), confirm = stringResource(R.string.gesture_save_changes), onAdd = {
                val next = codes.toMutableList().also { values -> values[at] = it.firstOrNull() ?: 0 }
                draft.action = InputAction.Directions(next[0], next[1], next[2], next[3], if (action.diagonals != null) next.drop(4) else null); direction = null
            })
    }
}
