package com.droiddeck.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.GestureDragMovement
import com.droiddeck.launcher.input.GestureDragTarget
import com.droiddeck.launcher.input.GestureDragTrigger
import com.droiddeck.launcher.input.InputAction
import com.droiddeck.launcher.input.InputControl
import com.droiddeck.launcher.input.InputElementKind
import com.droiddeck.launcher.input.InputSurfaceElement
import com.droiddeck.launcher.input.PC_MODIFIERS
import com.droiddeck.launcher.input.SLIDE_STICK_RELEASE_HOLD_MS
import com.droiddeck.launcher.input.SlideStickHoldAction
import com.droiddeck.launcher.input.SlideStickTarget
import com.droiddeck.launcher.input.SlideStickTrigger
import com.droiddeck.launcher.input.TouchHoldDragMode
import com.droiddeck.launcher.input.TouchHoldTrigger
import com.droiddeck.launcher.input.dpadPiece
import com.droiddeck.launcher.input.pcKeyLabel
import kotlin.math.roundToInt

internal fun specialSlideStickAllowed(element: InputSurfaceElement?, click: Boolean): Boolean =
    element != null && !click && (element.kind == InputElementKind.BUTTON || element.kind == InputElementKind.TRIGGER)

@Composable
internal fun SpecialActionFields(
    host: MenuHost,
    control: InputControl,
    element: InputSurfaceElement?,
    click: Boolean,
    action: InputAction,
    onActionChange: (InputAction) -> Unit,
    onSwitchSpecial: (String) -> Unit,
    onOpenDetails: () -> Unit,
) {
    val context = LocalContext.current
    val slideStickAllowed = specialSlideStickAllowed(element, click)
    val specialTypes = buildList {
        add("touch-hold-left" to stringResource(R.string.input_special_touch_hold_left))
        if (slideStickAllowed) add("slide-stick" to stringResource(R.string.input_special_slide_stick))
        add("gesture-drag-override" to stringResource(R.string.input_special_gesture_drag_override))
    }
    val currentType = when (action) {
        is InputAction.SlideStick -> "slide-stick"
        is InputAction.GestureDragOverride -> "gesture-drag-override"
        else -> "touch-hold-left"
    }
    var holdKeysOpen by remember { mutableStateOf(false) }

    SettingsGroup(stringResource(R.string.input_special_section)) {
        ChoiceRow(
            host, "special-type",
            stringResource(R.string.input_special_type),
            null,
            specialTypes,
            currentType,
        ) { onSwitchSpecial(it) }
        Text(
            stringResource(
                when (action) {
                    is InputAction.SlideStick -> R.string.input_special_slide_stick_hint
                    is InputAction.GestureDragOverride -> R.string.input_special_gesture_drag_override_hint
                    else -> R.string.input_special_touch_hold_left_hint
                },
            ),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (action) {
            is InputAction.TouchHoldLeft -> {
                val triggerOptions = buildList {
                    add(TouchHoldTrigger.TOGGLE_TOUCH to R.string.input_touch_hold_trigger_toggle_touch)
                    if (slideStickAllowed) add(TouchHoldTrigger.HOLD_DRAG to R.string.input_touch_hold_trigger_hold_drag)
                    add(TouchHoldTrigger.TOGGLE_LOCK to R.string.input_touch_hold_trigger_toggle_lock)
                }.map { (trigger, res) -> trigger to stringResource(res) }
                ChoiceRow(
                    host, "touch-hold-trigger",
                    stringResource(R.string.input_touch_hold_trigger),
                    null,
                    triggerOptions,
                    action.trigger,
                ) { onActionChange(action.copy(trigger = it)) }
                val triggerHint = when (action.trigger) {
                    TouchHoldTrigger.TOGGLE_TOUCH -> R.string.input_touch_hold_trigger_toggle_touch_hint
                    TouchHoldTrigger.HOLD_DRAG -> R.string.input_touch_hold_trigger_hold_drag_hint
                    TouchHoldTrigger.TOGGLE_LOCK -> R.string.input_touch_hold_trigger_toggle_lock_hint
                }
                Text(
                    stringResource(triggerHint),
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val dragModes = listOf(
                    TouchHoldDragMode.AUTO to R.string.input_touch_hold_drag_auto,
                    TouchHoldDragMode.RELATIVE to R.string.input_touch_hold_drag_relative,
                    TouchHoldDragMode.DIRECT to R.string.input_touch_hold_drag_direct,
                ).map { (mode, res) -> mode to stringResource(res) }
                ChoiceRow(
                    host, "touch-hold-drag-mode",
                    stringResource(R.string.input_touch_hold_drag_mode),
                    stringResource(R.string.input_touch_hold_drag_mode_hint),
                    dragModes,
                    action.dragMode,
                ) { onActionChange(action.copy(dragMode = it)) }
                ActionRow(
                    stringResource(R.string.input_special_detail),
                    stringResource(R.string.input_touch_hold_summary, (action.sensitivity * 100f).roundToInt(), action.dragDeadzoneDp),
                    stringResource(R.string.input_special_configure),
                    onOpenDetails,
                    modifier = Modifier.testTag("special-detail-open"),
                )
            }
            is InputAction.SlideStick -> {
                ChoiceRow(
                    host, "slide-stick-target",
                    stringResource(R.string.input_slide_stick_target),
                    null,
                    listOf(
                        SlideStickTarget.LEFT to stringResource(R.string.input_slide_stick_left),
                        SlideStickTarget.RIGHT to stringResource(R.string.input_slide_stick_right),
                    ),
                    action.target,
                ) { onActionChange(action.copy(target = it)) }
                ChoiceRow(
                    host, "slide-stick-trigger",
                    stringResource(R.string.input_slide_stick_trigger),
                    stringResource(R.string.input_slide_stick_trigger_hint),
                    listOf(
                        SlideStickTrigger.ON_RELEASE to stringResource(R.string.input_slide_stick_trigger_on_release),
                        SlideStickTrigger.WHILE_SLIDING to stringResource(R.string.input_slide_stick_trigger_while_sliding),
                    ),
                    action.trigger,
                ) { onActionChange(action.copy(trigger = it)) }
                val holdKind = when (action.holdAction) {
                    is SlideStickHoldAction.Native -> "native"
                    is SlideStickHoldAction.Keys -> "keys"
                    is SlideStickHoldAction.MouseButton -> "mouse"
                    SlideStickHoldAction.None -> "none"
                }
                ChoiceRow(
                    host, "slide-stick-hold-kind",
                    stringResource(R.string.input_slide_stick_hold_action),
                    stringResource(R.string.input_slide_stick_hold_action_hint),
                    listOf(
                        "native" to stringResource(R.string.input_slide_stick_hold_native),
                        "keys" to stringResource(R.string.input_slide_stick_hold_keys),
                        "mouse" to stringResource(R.string.input_slide_stick_hold_mouse),
                        "none" to stringResource(R.string.input_slide_stick_hold_none),
                    ),
                    holdKind,
                ) { kind ->
                    val nextHold = when (kind) {
                        "keys" -> SlideStickHoldAction.Keys(listOf(28))
                        "mouse" -> SlideStickHoldAction.MouseButton(272)
                        "none" -> SlideStickHoldAction.None
                        else -> SlideStickHoldAction.Native()
                    }
                    holdKeysOpen = false
                    onActionChange(action.copy(holdAction = nextHold))
                }
                when (val ha = action.holdAction) {
                    is SlideStickHoldAction.Native -> {
                        val options = listOf(
                            null to stringResource(
                                R.string.flow_as_itself,
                                if (element?.dpadPiece == true) stringResource(R.string.input_element_dpad) else control.label,
                            ),
                        ) + InputControl.entries
                            .filter { it.dimensions == 1 && !it.isTrackpad && it.isPad }
                            .map { it to it.label }
                        ChoiceRow(
                            host, "slide-stick-hold-native",
                            stringResource(R.string.input_slide_stick_hold_target),
                            null,
                            options,
                            ha.target,
                        ) { onActionChange(action.copy(holdAction = SlideStickHoldAction.Native(it))) }
                    }
                    is SlideStickHoldAction.Keys -> {
                        ActionRow(
                            stringResource(R.string.input_keys),
                            ha.codes.joinToString(" + ") { pcKeyLabel(context, it) },
                            stringResource(R.string.ctrl_edit),
                            { holdKeysOpen = true },
                        )
                    }
                    is SlideStickHoldAction.MouseButton -> {
                        ChoiceRow(
                            host, "slide-stick-hold-mouse",
                            stringResource(R.string.input_mouse_click),
                            null,
                            (272..274).map { it to actionLabel(InputAction.MouseButton(it)) },
                            ha.code,
                        ) { onActionChange(action.copy(holdAction = SlideStickHoldAction.MouseButton(it))) }
                    }
                    SlideStickHoldAction.None -> Unit
                }
                ActionRow(
                    stringResource(R.string.input_special_detail),
                    stringResource(
                        R.string.input_slide_stick_summary,
                        action.releaseHoldMs,
                        action.deadZonePercent,
                        (action.radiusScale * 100f).roundToInt(),
                    ),
                    stringResource(R.string.input_special_configure),
                    onOpenDetails,
                    modifier = Modifier.testTag("special-detail-open"),
                )
            }
            is InputAction.GestureDragOverride -> {
                ChoiceRow(
                    host, "gesture-drag-target",
                    stringResource(R.string.input_gesture_drag_target),
                    null,
                    listOf(
                        GestureDragTarget.MIDDLE to stringResource(R.string.input_gesture_drag_target_middle),
                        GestureDragTarget.RIGHT to stringResource(R.string.input_gesture_drag_target_right),
                        GestureDragTarget.LEFT to stringResource(R.string.input_gesture_drag_target_left),
                    ),
                    action.target,
                ) { onActionChange(action.copy(target = it)) }
                val triggerOptions = buildList {
                    if (slideStickAllowed) add(GestureDragTrigger.HOLD to R.string.input_gesture_drag_trigger_hold)
                    add(GestureDragTrigger.TOGGLE to R.string.input_gesture_drag_trigger_toggle)
                    add(GestureDragTrigger.ONE_SHOT to R.string.input_gesture_drag_trigger_one_shot)
                }.map { (trigger, res) -> trigger to stringResource(res) }
                ChoiceRow(
                    host, "gesture-drag-trigger",
                    stringResource(R.string.input_gesture_drag_trigger),
                    null,
                    triggerOptions,
                    action.trigger,
                ) { onActionChange(action.copy(trigger = it)) }
                val triggerHint = when (action.trigger) {
                    GestureDragTrigger.HOLD -> R.string.input_gesture_drag_trigger_hold_hint
                    GestureDragTrigger.TOGGLE -> R.string.input_gesture_drag_trigger_toggle_hint
                    GestureDragTrigger.ONE_SHOT -> R.string.input_gesture_drag_trigger_one_shot_hint
                }
                Text(
                    stringResource(triggerHint),
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val movementLabel = stringResource(
                    when (action.movement) {
                        GestureDragMovement.FOLLOW -> R.string.input_gesture_drag_movement_follow
                        GestureDragMovement.DIRECT -> R.string.input_gesture_drag_movement_direct
                        GestureDragMovement.RELATIVE -> R.string.input_gesture_drag_movement_relative
                    },
                )
                val lpLabel = stringResource(
                    if (action.applyToLongPress) R.string.input_gesture_drag_summary_lp_on else R.string.input_gesture_drag_summary_lp_off,
                )
                ActionRow(
                    stringResource(R.string.input_special_detail),
                    stringResource(R.string.input_gesture_drag_summary, movementLabel, lpLabel),
                    stringResource(R.string.input_special_configure),
                    onOpenDetails,
                    modifier = Modifier.testTag("special-detail-open"),
                )
            }
            else -> Unit
        }
    }

    if (holdKeysOpen && action is InputAction.SlideStick && action.holdAction is SlideStickHoldAction.Keys) {
        KeyCombinationPicker(
            onDismiss = { holdKeysOpen = false },
            initial = action.holdAction.codes,
            sequence = true,
            sequenceLimit = 8,
            title = stringResource(R.string.input_keys),
            confirm = stringResource(R.string.gesture_save_changes),
            onAdd = { codes ->
                onActionChange(
                    action.copy(
                        holdAction = SlideStickHoldAction.Keys(
                            codes.sortedBy { code -> if (code in PC_MODIFIERS) 0 else 1 },
                        ),
                    ),
                )
                holdKeysOpen = false
            },
        )
    }
}

@Composable
internal fun SpecialActionDetailPane(
    host: MenuHost,
    action: InputAction,
    onActionChange: (InputAction) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        SecondaryButton(
            stringResource(R.string.input_special_back),
            compact = true,
            modifier = Modifier.testTag("special-detail-back"),
            onClick = onBack,
        )
        Text(
            stringResource(
                R.string.input_special_advanced_title,
                stringResource(
                    when (action) {
                        is InputAction.SlideStick -> R.string.input_special_slide_stick
                        is InputAction.GestureDragOverride -> R.string.input_special_gesture_drag_override
                        else -> R.string.input_special_touch_hold_left
                    },
                ),
            ),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    SettingsGroup(stringResource(R.string.input_special_detail)) {
        when (action) {
            is InputAction.TouchHoldLeft -> {
                SliderRow(
                    stringResource(R.string.input_touch_hold_sensitivity),
                    stringResource(R.string.input_touch_hold_sensitivity_hint),
                    (action.sensitivity * 100f).roundToInt().coerceIn(30, 300),
                    30..300,
                    step = 10,
                    format = { "$it%" },
                    modifier = Modifier.testTag("touch-hold-sensitivity"),
                ) { onActionChange(action.copy(sensitivity = it / 100f)) }
                ToggleRow(
                    host, "touch-hold-move-before-press",
                    stringResource(R.string.input_touch_hold_move_before_press),
                    stringResource(R.string.input_touch_hold_move_before_press_hint),
                    action.moveBeforePress,
                ) { onActionChange(action.copy(moveBeforePress = it)) }
                SliderRow(
                    stringResource(R.string.input_touch_hold_deadzone),
                    stringResource(R.string.input_touch_hold_deadzone_hint),
                    action.dragDeadzoneDp.coerceIn(0, 16),
                    0..16,
                    step = 2,
                    format = { "${it}dp" },
                    modifier = Modifier.testTag("touch-hold-deadzone"),
                ) { onActionChange(action.copy(dragDeadzoneDp = it)) }
                ToggleRow(
                    host, "touch-hold-highlight",
                    stringResource(R.string.input_touch_hold_highlight),
                    stringResource(R.string.input_touch_hold_highlight_hint),
                    action.highlightActive,
                ) { onActionChange(action.copy(highlightActive = it)) }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SecondaryButton(
                        stringResource(R.string.input_special_reset_defaults),
                        compact = true,
                        modifier = Modifier.testTag("special-detail-reset"),
                    ) {
                        onActionChange(
                            action.copy(
                                sensitivity = 1.0f,
                                moveBeforePress = true,
                                dragDeadzoneDp = 0,
                                highlightActive = true,
                            ),
                        )
                    }
                }
            }
            is InputAction.SlideStick -> {
                SliderRow(
                    stringResource(R.string.input_slide_stick_release_delay),
                    stringResource(R.string.input_slide_stick_release_delay_hint),
                    action.releaseHoldMs.coerceIn(0, 250),
                    0..250,
                    step = 10,
                    format = { "${it}ms" },
                    modifier = Modifier.testTag("slide-stick-release-delay"),
                ) { onActionChange(action.copy(releaseHoldMs = it)) }
                SliderRow(
                    stringResource(R.string.input_slide_stick_deadzone),
                    stringResource(R.string.input_slide_stick_deadzone_hint),
                    action.deadZonePercent.coerceIn(0, 35),
                    0..35,
                    step = 1,
                    format = { "$it%" },
                    modifier = Modifier.testTag("slide-stick-deadzone"),
                ) { onActionChange(action.copy(deadZonePercent = it)) }
                SliderRow(
                    stringResource(R.string.input_slide_stick_radius),
                    stringResource(R.string.input_slide_stick_radius_hint),
                    (action.radiusScale * 100f).roundToInt().coerceIn(60, 200),
                    60..200,
                    step = 10,
                    format = { "$it%" },
                    modifier = Modifier.testTag("slide-stick-radius"),
                ) { onActionChange(action.copy(radiusScale = it / 100f)) }
                ToggleRow(
                    host, "slide-stick-indicator",
                    stringResource(R.string.input_slide_stick_indicator),
                    stringResource(R.string.input_slide_stick_indicator_hint),
                    action.showIndicator,
                ) { onActionChange(action.copy(showIndicator = it)) }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SecondaryButton(
                        stringResource(R.string.input_special_reset_defaults),
                        compact = true,
                        modifier = Modifier.testTag("special-detail-reset"),
                    ) {
                        onActionChange(
                            action.copy(
                                releaseHoldMs = SLIDE_STICK_RELEASE_HOLD_MS.toInt(),
                                deadZonePercent = 11,
                                radiusScale = 1.0f,
                                showIndicator = true,
                            ),
                        )
                    }
                }
            }
            is InputAction.GestureDragOverride -> {
                ChoiceRow(
                    host, "gesture-drag-movement",
                    stringResource(R.string.input_gesture_drag_movement),
                    stringResource(R.string.input_gesture_drag_movement_hint),
                    listOf(
                        GestureDragMovement.FOLLOW to stringResource(R.string.input_gesture_drag_movement_follow),
                        GestureDragMovement.DIRECT to stringResource(R.string.input_gesture_drag_movement_direct),
                        GestureDragMovement.RELATIVE to stringResource(R.string.input_gesture_drag_movement_relative),
                    ),
                    action.movement,
                ) { onActionChange(action.copy(movement = it)) }
                ToggleRow(
                    host, "gesture-drag-long-press",
                    stringResource(R.string.input_gesture_drag_apply_long_press),
                    stringResource(R.string.input_gesture_drag_apply_long_press_hint),
                    action.applyToLongPress,
                ) { onActionChange(action.copy(applyToLongPress = it)) }
                ToggleRow(
                    host, "gesture-drag-highlight",
                    stringResource(R.string.input_gesture_drag_highlight),
                    stringResource(R.string.input_gesture_drag_highlight_hint),
                    action.highlightActive,
                ) { onActionChange(action.copy(highlightActive = it)) }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    SecondaryButton(
                        stringResource(R.string.input_special_reset_defaults),
                        compact = true,
                        modifier = Modifier.testTag("special-detail-reset"),
                    ) {
                        onActionChange(
                            action.copy(
                                movement = GestureDragMovement.FOLLOW,
                                applyToLongPress = true,
                                highlightActive = true,
                            ),
                        )
                    }
                }
            }
            else -> Unit
        }
    }
}
