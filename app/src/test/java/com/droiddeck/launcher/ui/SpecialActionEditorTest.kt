package com.droiddeck.launcher.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.GestureDragMovement
import com.droiddeck.launcher.input.GestureDragTarget
import com.droiddeck.launcher.input.GestureDragTrigger
import com.droiddeck.launcher.input.InputAction
import com.droiddeck.launcher.input.InputControl
import com.droiddeck.launcher.input.InputElementKind
import com.droiddeck.launcher.input.InputLayoutScreen
import com.droiddeck.launcher.input.InputLibraries
import com.droiddeck.launcher.input.InputProfile
import com.droiddeck.launcher.input.InputRole
import com.droiddeck.launcher.input.InputSurfaceElement
import com.droiddeck.launcher.input.SLIDE_STICK_RELEASE_HOLD_MS
import com.droiddeck.launcher.input.SavedInputLayout
import com.droiddeck.launcher.input.SlideStickHoldAction
import com.droiddeck.launcher.input.SlideStickTarget
import com.droiddeck.launcher.input.SlideStickTrigger
import com.droiddeck.launcher.input.TouchHoldDragMode
import com.droiddeck.launcher.input.TouchHoldTrigger
import com.droiddeck.launcher.input.VirtualMenuPosition
import com.droiddeck.launcher.input.VirtualMenuTemplate
import com.droiddeck.launcher.input.VirtualMenuTrigger
import com.droiddeck.launcher.input.VirtualMenus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w1000dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpecialActionEditorTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun resetVirtualMenusBefore() {
        VirtualMenus.resetAll(context)
    }

    @After fun resetVirtualMenusAfter() {
        VirtualMenus.resetAll(context)
    }

    private val buttonElement = InputSurfaceElement(
        control = InputControl.A,
        x = .1f,
        y = .1f,
        width = .2f,
        height = .2f,
        id = "custom:btn-a",
        kind = InputElementKind.BUTTON,
        name = "A",
    )

    private val stickElement = InputSurfaceElement(
        control = InputControl.LS,
        x = .1f,
        y = .1f,
        width = .3f,
        height = .3f,
        id = "custom:ls",
        kind = InputElementKind.STICK,
        name = "Left stick",
    )

    @Test fun narrowPanelShowsAllFourRouteChipsWithoutDropdownForButton() {
        val draft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.A, draft, buttonElement, width = 340.dp)
        compose.onNodeWithTag("tab-menu").assertDoesNotExist()
        val pad = context.getString(R.string.flow_route_pad)
        val keys = context.getString(R.string.flow_route_keys)
        val special = context.getString(R.string.flow_route_special)
        val none = context.getString(R.string.flow_route_none)
        for (label in listOf(pad, keys, special, none)) {
            routeTab(label).assertExists().performScrollTo().assertIsDisplayed()
        }
        routeTab(pad).assertIsSelected()
    }

    @Test fun twoDimensionalStickHidesSpecialRouteChip() {
        val draft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.LS, draft, stickElement)
        compose.onNodeWithText(context.getString(R.string.flow_route_special), substring = false).assertDoesNotExist()
        routeTab(context.getString(R.string.flow_route_pad)).assertExists()
        routeTab(context.getString(R.string.flow_route_keys)).assertExists()
        routeTab(context.getString(R.string.flow_route_none)).assertExists()
    }

    @Test fun specialTabDefaultsToTouchHoldLeftSwitchesTypeAndPreservesDraftsAcrossTabs() {
        val draft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.A, draft, buttonElement)

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        compose.runOnIdle { assertEquals(InputAction.TouchHoldLeft(), draft.action) }

        pickChoice("touch-hold-trigger", context.getString(R.string.input_touch_hold_trigger_toggle_lock))
        compose.runOnIdle {
            assertEquals(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK), draft.action)
        }

        pickChoice("special-type", context.getString(R.string.input_special_slide_stick))
        compose.runOnIdle { assertEquals(InputAction.SlideStick(), draft.action) }

        pickChoice("slide-stick-target", context.getString(R.string.input_slide_stick_right))
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(target = SlideStickTarget.RIGHT), draft.action)
        }

        routeTab(context.getString(R.string.flow_route_keys)).performClick()
        compose.runOnIdle { assertEquals(InputAction.Keys(listOf(28)), draft.action) }

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(target = SlideStickTarget.RIGHT), draft.action)
        }

        pickChoice("special-type", context.getString(R.string.input_special_touch_hold_left))
        compose.runOnIdle {
            assertEquals(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK), draft.action)
        }
    }

    @Test fun touchHoldLevelTwoControlsUpdateTriggerAndDragMode() {
        val draft = InputActionDraft(InputAction.TouchHoldLeft())
        setActionFields(InputControl.A, draft, buttonElement)

        pickChoice("touch-hold-trigger", context.getString(R.string.input_touch_hold_trigger_hold_drag))
        compose.runOnIdle {
            assertEquals(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.HOLD_DRAG), draft.action)
        }

        pickChoice("touch-hold-trigger", context.getString(R.string.input_touch_hold_trigger_toggle_lock))
        compose.runOnIdle {
            assertEquals(InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK), draft.action)
        }

        pickChoice("touch-hold-drag-mode", context.getString(R.string.input_touch_hold_drag_relative))
        compose.runOnIdle {
            assertEquals(
                InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK, dragMode = TouchHoldDragMode.RELATIVE),
                draft.action,
            )
        }

        pickChoice("touch-hold-drag-mode", context.getString(R.string.input_touch_hold_drag_direct))
        compose.runOnIdle {
            assertEquals(
                InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK, dragMode = TouchHoldDragMode.DIRECT),
                draft.action,
            )
        }

        pickChoice("touch-hold-drag-mode", context.getString(R.string.input_touch_hold_drag_auto))
        compose.runOnIdle {
            assertEquals(
                InputAction.TouchHoldLeft(trigger = TouchHoldTrigger.TOGGLE_LOCK, dragMode = TouchHoldDragMode.AUTO),
                draft.action,
            )
        }
    }

    @Test fun slideStickLevelTwoControlsUpdateTargetAndHoldActionKind() {
        val draft = InputActionDraft(InputAction.SlideStick())
        setActionFields(InputControl.A, draft, buttonElement)

        pickChoice("slide-stick-target", context.getString(R.string.input_slide_stick_right))
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(target = SlideStickTarget.RIGHT), draft.action)
        }

        pickChoice("slide-stick-hold-kind", context.getString(R.string.input_slide_stick_hold_keys))
        compose.runOnIdle {
            assertEquals(
                InputAction.SlideStick(target = SlideStickTarget.RIGHT, holdAction = SlideStickHoldAction.Keys(listOf(28))),
                draft.action,
            )
        }

        pickChoice("slide-stick-hold-kind", context.getString(R.string.input_slide_stick_hold_mouse))
        compose.runOnIdle {
            assertEquals(
                InputAction.SlideStick(target = SlideStickTarget.RIGHT, holdAction = SlideStickHoldAction.MouseButton(272)),
                draft.action,
            )
        }

        pickChoice("slide-stick-hold-kind", context.getString(R.string.input_slide_stick_hold_none))
        compose.runOnIdle {
            assertEquals(
                InputAction.SlideStick(target = SlideStickTarget.RIGHT, holdAction = SlideStickHoldAction.None),
                draft.action,
            )
        }

        pickChoice("slide-stick-hold-kind", context.getString(R.string.input_slide_stick_hold_native))
        compose.runOnIdle {
            assertEquals(
                InputAction.SlideStick(target = SlideStickTarget.RIGHT, holdAction = SlideStickHoldAction.Native()),
                draft.action,
            )
        }
    }

    @Test fun slideStickTriggerTimingDefaultsToOnReleaseUpdatesAndSurvivesDetailReset() {
        val draft = InputActionDraft(InputAction.SlideStick())
        assertEquals(SlideStickTrigger.ON_RELEASE, (draft.action as InputAction.SlideStick).trigger)
        setActionFields(InputControl.A, draft, buttonElement)

        val onRelease = context.getString(R.string.input_slide_stick_trigger_on_release)
        val whileSliding = context.getString(R.string.input_slide_stick_trigger_while_sliding)
        compose.onNodeWithTag("setting-slide-stick-trigger")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains(onRelease, substring = false)
        compose.onNodeWithText(context.getString(R.string.input_slide_stick_trigger), substring = false).assertIsDisplayed()

        pickChoice("slide-stick-trigger", whileSliding)
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(trigger = SlideStickTrigger.WHILE_SLIDING), draft.action)
        }

        compose.onNodeWithTag("special-detail-open").performScrollTo().performClick()
        compose.onNodeWithTag("slide-stick-deadzone").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        compose.onNodeWithTag("special-detail-reset").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(trigger = SlideStickTrigger.WHILE_SLIDING), draft.action)
        }

        compose.onNodeWithTag("special-detail-back").performScrollTo().performClick()
        pickChoice("slide-stick-trigger", onRelease)
        compose.runOnIdle {
            assertEquals(InputAction.SlideStick(trigger = SlideStickTrigger.ON_RELEASE), draft.action)
        }
    }

    @Test fun touchHoldDetailPaneEditsResetsAndReturnsToLevelTwo() {
        val initial = InputAction.TouchHoldLeft(
            trigger = TouchHoldTrigger.HOLD_DRAG,
            dragMode = TouchHoldDragMode.DIRECT,
        )
        val draft = InputActionDraft(initial)
        setActionFields(InputControl.A, draft, buttonElement)

        compose.onNodeWithTag("special-detail-open").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("touch-hold-sensitivity").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(150f) }
        compose.onNodeWithTag("setting-touch-hold-move-before-press").performScrollTo().performClick()
        compose.onNodeWithTag("touch-hold-deadzone").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.onNodeWithTag("setting-touch-hold-highlight").performScrollTo().performClick()

        compose.runOnIdle {
            val updated = draft.action as InputAction.TouchHoldLeft
            assertEquals(TouchHoldTrigger.HOLD_DRAG, updated.trigger)
            assertEquals(TouchHoldDragMode.DIRECT, updated.dragMode)
            assertEquals(1.5f, updated.sensitivity, 0.0001f)
            assertFalse(updated.moveBeforePress)
            assertEquals(6, updated.dragDeadzoneDp)
            assertFalse(updated.highlightActive)
        }

        compose.onNodeWithTag("special-detail-reset").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(initial, draft.action) }

        compose.onNodeWithTag("special-detail-back").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").assertDoesNotExist()
        compose.onNodeWithTag("special-detail-open").performScrollTo().assertIsDisplayed()
    }

    @Test fun slideStickDetailPaneEditsResetsAndReturnsToLevelTwo() {
        val initial = InputAction.SlideStick(
            target = SlideStickTarget.RIGHT,
            holdAction = SlideStickHoldAction.MouseButton(272),
        )
        val draft = InputActionDraft(initial)
        setActionFields(InputControl.A, draft, buttonElement)

        compose.onNodeWithTag("special-detail-open").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("slide-stick-release-delay").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(120f) }
        compose.onNodeWithTag("slide-stick-deadzone").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        compose.onNodeWithTag("slide-stick-radius").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(140f) }
        compose.onNodeWithTag("setting-slide-stick-indicator").performScrollTo().performClick()

        compose.runOnIdle {
            val updated = draft.action as InputAction.SlideStick
            assertEquals(SlideStickTarget.RIGHT, updated.target)
            assertEquals(SlideStickHoldAction.MouseButton(272), updated.holdAction)
            assertEquals(120, updated.releaseHoldMs)
            assertEquals(20, updated.deadZonePercent)
            assertEquals(1.4f, updated.radiusScale, 0.0001f)
            assertFalse(updated.showIndicator)
        }

        compose.onNodeWithTag("special-detail-reset").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                initial.copy(
                    releaseHoldMs = SLIDE_STICK_RELEASE_HOLD_MS.toInt(),
                    deadZonePercent = 11,
                    radiusScale = 1.0f,
                    showIndicator = true,
                ),
                draft.action,
            )
        }

        compose.onNodeWithTag("special-detail-back").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").assertDoesNotExist()
        compose.onNodeWithTag("special-detail-open").performScrollTo().assertIsDisplayed()
    }

    @Test fun elementPropertiesHideToggleAndTurboForSpecialAndNeverShowLegacySlideStick() {
        val element = mutableStateOf(buttonElement)
        val action = mutableStateOf<InputAction?>(InputAction.Native())
        compose.setContent {
            DroidDeckTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        InputElementProperties(element.value, action.value) { element.value = it }
                    }
                }
            }
        }

        compose.onNodeWithTag("setting-element-toggle").assertExists()
        compose.onNodeWithTag("setting-element-turbo").assertExists()
        assertNoLegacySlideStick()

        compose.runOnIdle { action.value = InputAction.TouchHoldLeft() }
        compose.onNodeWithTag("setting-element-toggle").assertDoesNotExist()
        compose.onNodeWithTag("setting-element-turbo").assertDoesNotExist()
        assertNoLegacySlideStick()

        compose.runOnIdle { action.value = InputAction.SlideStick() }
        compose.onNodeWithTag("setting-element-toggle").assertDoesNotExist()
        compose.onNodeWithTag("setting-element-turbo").assertDoesNotExist()
        assertNoLegacySlideStick()

        compose.runOnIdle { action.value = InputAction.Keys(listOf(28)) }
        compose.onNodeWithTag("setting-element-toggle").assertExists()
        compose.onNodeWithTag("setting-element-turbo").assertExists()
        assertNoLegacySlideStick()
    }

    @Test fun dockedElementPanelCommitsSpecialActionSynchronouslyOnDone() {
        for (name in listOf("input-profiles", "input-surfaces", "controller", "session")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        val legacyButton = buttonElement.copy(slideStick = SlideStickTarget.LEFT)
        val layout = SavedInputLayout("special-sync-layout", "Special sync", listOf(legacyButton), screen = InputLayoutScreen.MAIN)
        InputLibraries.update(context) { lib ->
            lib.withLayout(layout).chooseLayout(InputProfile.GAME, InputRole.PRIMARY, layout.id)
        }
        val before = InputLibraries.read(context)
        val bindingsId = before.profile(InputProfile.GAME).binding(InputRole.PRIMARY)
        var changed = false
        var dismissed = false
        compose.setContent {
            DroidDeckTheme {
                InputSurfaceDialog(
                    profile = InputProfile.GAME,
                    onDismiss = { dismissed = true },
                    onChanged = { changed = true },
                    role = InputRole.PRIMARY,
                    layoutId = layout.id,
                    bindingsId = bindingsId,
                    initialSelection = legacyButton.id,
                )
            }
        }
        compose.onNodeWithTag("input-editor-panel").assertExists()
        compose.mainClock.autoAdvance = false
        try {
            routeTab(context.getString(R.string.flow_route_special)).performClick()
            compose.onNodeWithTag("input-editor-done").performClick()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.runOnIdle {
            assertTrue(changed)
            assertTrue(dismissed)
            val updated = InputLibraries.read(context)
            val savedElement = updated.layout(InputProfile.GAME, InputRole.PRIMARY)!!.elements.single { it.id == legacyButton.id }
            assertEquals(SlideStickTarget.NONE, savedElement.slideStick)
            assertFalse(savedElement.toggle)
            assertFalse(savedElement.turbo)
            assertEquals(
                InputAction.TouchHoldLeft(),
                updated.preset(updated.profile(InputProfile.GAME).binding(InputRole.PRIMARY)).action(savedElement),
            )
        }
    }

    @Test fun gestureDragOverrideLevelTwoAndDetailPaneEditAndReset() {
        val draft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.A, draft, buttonElement)

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        pickChoice("special-type", context.getString(R.string.input_special_gesture_drag_override))
        compose.runOnIdle { assertEquals(InputAction.GestureDragOverride(), draft.action) }

        pickChoice("gesture-drag-target", context.getString(R.string.input_gesture_drag_target_right))
        pickChoice("gesture-drag-trigger", context.getString(R.string.input_gesture_drag_trigger_toggle))
        compose.runOnIdle {
            assertEquals(
                InputAction.GestureDragOverride(
                    target = GestureDragTarget.RIGHT,
                    trigger = GestureDragTrigger.TOGGLE,
                ),
                draft.action,
            )
        }

        compose.onNodeWithTag("special-detail-open").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").performScrollTo().assertIsDisplayed()

        pickChoice("gesture-drag-movement", context.getString(R.string.input_gesture_drag_movement_relative))
        compose.onNodeWithTag("setting-gesture-drag-long-press").performScrollTo().performClick()
        compose.onNodeWithTag("setting-gesture-drag-highlight").performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(
                InputAction.GestureDragOverride(
                    target = GestureDragTarget.RIGHT,
                    trigger = GestureDragTrigger.TOGGLE,
                    movement = GestureDragMovement.RELATIVE,
                    applyToLongPress = false,
                    highlightActive = false,
                ),
                draft.action,
            )
        }

        compose.onNodeWithTag("special-detail-reset").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                InputAction.GestureDragOverride(
                    target = GestureDragTarget.RIGHT,
                    trigger = GestureDragTrigger.TOGGLE,
                    movement = GestureDragMovement.FOLLOW,
                    applyToLongPress = true,
                    highlightActive = true,
                ),
                draft.action,
            )
        }
    }

    @Test fun virtualMenuButtonElementDefaultsToHoldSlideRelease() {
        val buttonDraft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.A, buttonDraft, buttonElement)

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        pickChoice("special-type", context.getString(R.string.input_special_virtual_menu))
        compose.runOnIdle {
            assertEquals(
                InputAction.VirtualMenu(menuId = "", trigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE),
                buttonDraft.action,
            )
        }
    }

    @Test fun virtualMenuClickElementDefaultsToTapToggleAndHidesHoldOption() {
        val clickDraft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.L3, clickDraft, stickElement, click = true)

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        pickChoice("special-type", context.getString(R.string.input_special_virtual_menu))
        compose.runOnIdle {
            assertEquals(
                InputAction.VirtualMenu(menuId = "", trigger = VirtualMenuTrigger.TAP_TOGGLE),
                clickDraft.action,
            )
        }

        compose.onNodeWithTag("setting-virtual-menu-trigger").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.input_virtual_menu_trigger_hold), substring = false)
            .assertDoesNotExist()
    }

    @Test fun virtualMenuLevelTwoAndDetailPaneEditAndResetPreserveMenuAndTrigger() {
        val firstMenu = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_NUMBERS_6, "Quick wheel")
        val secondMenu = VirtualMenus.createFromTemplate(VirtualMenuTemplate.GRID_NUMBERS_9, "Skill grid")
        VirtualMenus.upsert(context, firstMenu)
        VirtualMenus.upsert(context, secondMenu)

        val draft = InputActionDraft(InputAction.Native())
        setActionFields(InputControl.A, draft, buttonElement)

        routeTab(context.getString(R.string.flow_route_special)).performClick()
        pickChoice("special-type", context.getString(R.string.input_special_virtual_menu))
        compose.runOnIdle {
            assertEquals(
                InputAction.VirtualMenu(menuId = firstMenu.id, trigger = VirtualMenuTrigger.HOLD_SLIDE_RELEASE),
                draft.action,
            )
        }

        val gridLabel = context.getString(R.string.input_virtual_menu_style_grid)
        pickChoice("virtual-menu-pick", "${secondMenu.name} ($gridLabel · ${secondMenu.items.size})")
        compose.runOnIdle {
            assertEquals(secondMenu.id, (draft.action as InputAction.VirtualMenu).menuId)
        }

        pickChoice("virtual-menu-trigger", context.getString(R.string.input_virtual_menu_trigger_tap))
        compose.runOnIdle {
            assertEquals(VirtualMenuTrigger.TAP_TOGGLE, (draft.action as InputAction.VirtualMenu).trigger)
        }

        pickChoice("virtual-menu-trigger", context.getString(R.string.input_virtual_menu_trigger_hold))
        compose.runOnIdle {
            assertEquals(VirtualMenuTrigger.HOLD_SLIDE_RELEASE, (draft.action as InputAction.VirtualMenu).trigger)
        }

        pickChoice("virtual-menu-trigger", context.getString(R.string.input_virtual_menu_trigger_tap))
        compose.onNodeWithTag("special-detail-open").performScrollTo().performClick()
        compose.onNodeWithTag("special-detail-back").performScrollTo().assertIsDisplayed()

        pickChoice("virtual-menu-position", context.getString(R.string.input_virtual_menu_position_center))
        compose.onNodeWithTag("virtual-menu-scale").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(130f) }
        compose.onNodeWithTag("virtual-menu-deadzone").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(30f) }
        compose.onNodeWithTag("virtual-menu-opacity").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
        compose.onNodeWithTag("setting-virtual-menu-close-on-trigger").performScrollTo().performClick()
        compose.onNodeWithTag("setting-virtual-menu-highlight").performScrollTo().performClick()

        compose.runOnIdle {
            val updated = draft.action as InputAction.VirtualMenu
            assertEquals(secondMenu.id, updated.menuId)
            assertEquals(VirtualMenuTrigger.TAP_TOGGLE, updated.trigger)
            assertEquals(VirtualMenuPosition.SCREEN_CENTER, updated.position)
            assertEquals(1.3f, updated.sizeScale, 0.0001f)
            assertEquals(30, updated.deadZonePercent)
            assertEquals(65, updated.opacityPercent)
            assertFalse(updated.closeOnTrigger)
            assertFalse(updated.highlightActive)
        }

        compose.onNodeWithTag("special-detail-reset").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(
                InputAction.VirtualMenu(
                    menuId = secondMenu.id,
                    trigger = VirtualMenuTrigger.TAP_TOGGLE,
                    position = VirtualMenuPosition.AT_BUTTON,
                    sizeScale = 1.0f,
                    deadZonePercent = VirtualMenus.DEFAULT_DEADZONE_PERCENT,
                    opacityPercent = VirtualMenus.DEFAULT_OPACITY_PERCENT,
                    closeOnTrigger = true,
                    highlightActive = true,
                ),
                draft.action,
            )
        }
    }

    @Test fun virtualMenuOptionIsHiddenWhenNoElementIsProvided() {
        val draft = InputActionDraft(InputAction.TouchHoldLeft())
        setActionFields(InputControl.A, draft, element = null)

        compose.onNodeWithTag("setting-special-type").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.input_special_virtual_menu), substring = false)
            .assertDoesNotExist()
    }

    private fun setActionFields(
        control: InputControl,
        draft: InputActionDraft,
        element: InputSurfaceElement?,
        width: Dp = 600.dp,
        click: Boolean = false,
    ) {
        compose.setContent {
            DroidDeckTheme {
                Surface {
                    CompositionLocalProvider(LocalCompactSettings provides true, LocalNarrowPane provides false) {
                        val host = rememberMenuHost()
                        Column(Modifier.width(width).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            InputActionFields(host, control, draft, element, click = click)
                        }
                    }
                }
            }
        }
    }

    private fun routeTab(label: String): SemanticsNodeInteraction =
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasText(label, substring = false))

    private fun pickChoice(key: String, optionText: String) {
        compose.onNodeWithTag("setting-$key").performScrollTo().performClick()
        compose.onNodeWithText(optionText, substring = false).performClick()
    }

    private fun assertNoLegacySlideStick() {
        compose.onNodeWithTag("setting-element-slide-stick").assertDoesNotExist()
        compose.onNodeWithTag("element-slide-stick").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.input_slide_stick), substring = false).assertDoesNotExist()
    }
}
