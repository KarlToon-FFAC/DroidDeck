package com.droiddeck.launcher.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.VirtualMenuAction
import com.droiddeck.launcher.input.VirtualMenuStyle
import com.droiddeck.launcher.input.VirtualMenuTemplate
import com.droiddeck.launcher.input.VirtualMenus
import org.junit.Assert.assertEquals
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
class VirtualMenuManagerTest {
    @get:Rule val compose = createRobolectricComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun clearMenus() {
        VirtualMenus.resetAll(context)
    }

    @Test
    fun createBlankRadialWheelAndSavePersistsMenu() {
        setContent()

        compose.onNodeWithTag("virtual-menu-create-radial").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-name-input").performScrollTo().performTextReplacement("Combat Wheel")
        compose.onNodeWithTag("virtual-menu-save").performClick()

        compose.runOnIdle {
            val saved = VirtualMenus.read(context)
            assertEquals(1, saved.size)
            assertEquals("Combat Wheel", saved[0].name)
            assertEquals(VirtualMenuStyle.RADIAL, saved[0].style)
            assertEquals(6, saved[0].items.size)
        }
        val savedId = VirtualMenus.read(context).single().id
        compose.onNodeWithTag("virtual-menu-row-$savedId").assertExists()
    }

    @Test
    fun createGridMenuWithThreeColumnsAndSavePersistsMenu() {
        setContent()

        compose.onNodeWithTag("virtual-menu-create-grid").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-name-input").performScrollTo().performTextReplacement("Macro Grid")
        pickChoice("virtual-menu-columns", context.getString(R.string.input_virtual_menu_columns_value, 2))
        pickChoice("virtual-menu-columns", context.getString(R.string.input_virtual_menu_columns_value, 3))
        compose.onNodeWithTag("virtual-menu-save").performClick()

        compose.runOnIdle {
            val saved = VirtualMenus.read(context)
            assertEquals(1, saved.size)
            assertEquals("Macro Grid", saved[0].name)
            assertEquals(VirtualMenuStyle.GRID, saved[0].style)
            assertEquals(3, saved[0].columns)
        }
    }

    @Test
    fun createFromRadialNumbersTemplatePopulatesSixItems() {
        setContent()

        compose.onNodeWithTag("virtual-menu-templates").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.input_virtual_menu_tpl_radial_num), substring = false).performClick()

        for (i in 0 until 6) {
            compose.onNodeWithTag("virtual-menu-item-row-$i").assertExists()
        }
        compose.onNodeWithTag("virtual-menu-item-row-6").assertDoesNotExist()
        compose.onNodeWithTag("virtual-menu-save").performClick()

        compose.runOnIdle {
            val saved = VirtualMenus.read(context).single()
            assertEquals(VirtualMenuStyle.RADIAL, saved.style)
            assertEquals(6, saved.items.size)
            assertEquals(listOf("1", "2", "3", "4", "5", "6"), saved.items.map { it.label })
            assertTrue(saved.items.all { it.action is VirtualMenuAction.Keys })
        }
    }

    @Test
    fun addAndRemoveSlotInsideMenuEditor() {
        setContent()

        compose.onNodeWithTag("virtual-menu-create-radial").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-item-row-6").assertDoesNotExist()

        compose.onNodeWithTag("virtual-menu-add-item").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-item-row-6").assertExists()

        compose.onNodeWithTag("virtual-menu-item-delete-6").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-item-row-6").assertDoesNotExist()

        compose.onNodeWithTag("virtual-menu-item-delete-5").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-save").performClick()

        compose.runOnIdle {
            assertEquals(5, VirtualMenus.read(context).single().items.size)
        }
    }

    @Test
    fun editSlotLabelAndSave() {
        setContent()

        compose.onNodeWithTag("virtual-menu-create-radial").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-item-edit-0").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-item-label-input").performScrollTo().performTextReplacement("Reload")
        pickChoice("virtual-menu-item-action-type", context.getString(R.string.input_virtual_menu_item_action_gamepad))
        compose.onNodeWithTag("virtual-menu-item-save").performClick()

        compose.onNodeWithTag("virtual-menu-item-row-0").performScrollTo()
        compose.onNode(hasAnyAncestor(hasTestTag("virtual-menu-item-row-0")) and hasText("Reload", substring = true), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("virtual-menu-save").performClick()

        compose.runOnIdle {
            val saved = VirtualMenus.read(context).single()
            assertEquals("Reload", saved.items[0].label)
            assertTrue(saved.items[0].action is VirtualMenuAction.GamepadButton)
        }
    }

    @Test
    fun duplicateAndDeleteMenuWithConfirmationDialog() {
        val seed = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_NUMBERS_6, "Quick Wheel")
        VirtualMenus.upsert(context, seed)
        setContent()

        compose.onNodeWithTag("virtual-menu-row-${seed.id}").assertExists()
        compose.onNodeWithTag("virtual-menu-duplicate-${seed.id}").performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(2, VirtualMenus.read(context).size)
        }

        compose.onNodeWithTag("virtual-menu-delete-${seed.id}").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.input_virtual_menu_delete_title), substring = false).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_cancel), substring = false).performClick()

        compose.runOnIdle {
            assertEquals(2, VirtualMenus.read(context).size)
        }

        compose.onNodeWithTag("virtual-menu-delete-${seed.id}").performScrollTo().performClick()
        compose.onNodeWithTag("virtual-menu-delete-confirm").performClick()

        compose.runOnIdle {
            val remaining = VirtualMenus.read(context)
            assertEquals(1, remaining.size)
            assertTrue(remaining.single().id != seed.id)
        }
        compose.onNodeWithTag("virtual-menu-row-${seed.id}").assertDoesNotExist()
        compose.onAllNodesWithText(context.getString(R.string.input_virtual_menu_delete_title), substring = false).assertCountEquals(0)
    }

    private fun setContent() {
        compose.setContent {
            DroidDeckTheme {
                CompositionLocalProvider(LocalNarrowPane provides false) {
                    Surface {
                        val host = rememberMenuHost()
                        VirtualMenuManagerContent(host, onBack = {})
                    }
                }
            }
        }
    }

    private fun pickChoice(key: String, optionText: String) {
        compose.onNodeWithTag("setting-$key").performScrollTo().performClick()
        compose.onNodeWithText(optionText, substring = false).performClick()
    }
}
