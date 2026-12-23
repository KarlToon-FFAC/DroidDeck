package com.droiddeck.launcher.input

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class VirtualMenusTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        VirtualMenus.resetAll(context)
    }

    @After
    fun tearDown() {
        VirtualMenus.resetAll(context)
    }

    @Test
    fun crudOrderDuplicateRemoveResetAndListeners() {
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        VirtualMenus.addListener(listener)
        try {
            assertNull(VirtualMenus.get(context, ""))
            assertNull(VirtualMenus.get(context, "   "))
            assertTrue(VirtualMenus.read(context).isEmpty())

            val first = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_NUMBERS_6, "  First  ")
            val second = VirtualMenus.createFromTemplate(VirtualMenuTemplate.GRID_NUMBERS_9, "Second")
            VirtualMenus.upsert(context, first)
            VirtualMenus.upsert(context, second)
            assertEquals(2, notifications)
            assertEquals(listOf(first.id, second.id), VirtualMenus.read(context).map { it.id })
            assertEquals("First", VirtualMenus.get(context, first.id)?.name)

            val updatedFirst = first.copy(name = "First Updated", items = first.items.mapIndexed { idx, item ->
                if (idx == 0) item.copy(label = "  One  ") else item
            })
            VirtualMenus.upsert(context, updatedFirst)
            assertEquals(3, notifications)
            assertEquals(listOf(first.id, second.id), VirtualMenus.read(context).map { it.id })
            assertEquals("First Updated", VirtualMenus.get(context, first.id)?.name)
            assertEquals("One", VirtualMenus.get(context, first.id)?.items?.first()?.label)

            val copy = requireNotNull(VirtualMenus.duplicate(context, first.id, "  First Copy  "))
            assertEquals(4, notifications)
            assertNotEquals(first.id, copy.id)
            assertEquals("First Copy", copy.name)
            assertEquals(updatedFirst.items.size, copy.items.size)
            assertTrue(copy.items.map { it.id }.toSet().intersect(updatedFirst.items.map { it.id }.toSet()).isEmpty())
            assertEquals(updatedFirst.items.map { it.action }, copy.items.map { it.action })
            assertEquals(updatedFirst.items.map { it.label.trim() }, copy.items.map { it.label })

            assertNull(VirtualMenus.duplicate(context, "missing-id", "Copy"))
            assertEquals(4, notifications)

            VirtualMenus.remove(context, "missing-id")
            assertEquals(4, notifications)

            VirtualMenus.remove(context, second.id)
            assertEquals(5, notifications)
            assertEquals(listOf(first.id, copy.id), VirtualMenus.read(context).map { it.id })

            VirtualMenus.resetAll(context)
            assertEquals(6, notifications)
            assertTrue(VirtualMenus.read(context).isEmpty())

            VirtualMenus.upsert(context, first)
            assertEquals(7, notifications)
            InputProfiles.resetAll(context)
            assertEquals(8, notifications)
            assertTrue(VirtualMenus.read(context).isEmpty())
        } finally {
            VirtualMenus.removeListener(listener)
        }

        VirtualMenus.upsert(context, VirtualMenus.createBlank("After Unsubscribe", VirtualMenuStyle.RADIAL))
        assertEquals(8, notifications)
    }

    @Test
    fun maxMenusEnforcedOnInsertButAllowsUpdate() {
        val menus = (0 until VirtualMenus.MAX_MENUS).map { i ->
            VirtualMenus.createBlank("Menu $i", VirtualMenuStyle.RADIAL)
        }
        menus.forEach { VirtualMenus.upsert(context, it) }
        assertEquals(VirtualMenus.MAX_MENUS, VirtualMenus.read(context).size)

        assertThrowsIllegalArgument {
            VirtualMenus.upsert(context, VirtualMenus.createBlank("Overflow", VirtualMenuStyle.GRID))
        }

        val updatedLast = menus.last().copy(name = "Menu Last Renamed")
        VirtualMenus.upsert(context, updatedLast)
        assertEquals(VirtualMenus.MAX_MENUS, VirtualMenus.read(context).size)
        assertEquals("Menu Last Renamed", VirtualMenus.get(context, updatedLast.id)?.name)
    }

    @Test
    fun templatesAndCreateBlank() {
        val blankRadial = VirtualMenus.createBlank("Radial", VirtualMenuStyle.RADIAL)
        assertEquals(VirtualMenuStyle.RADIAL, blankRadial.style)
        assertEquals(6, blankRadial.items.size)
        assertTrue(blankRadial.items.all { it.action == VirtualMenuAction.None && it.label.isEmpty() })

        val blankGrid = VirtualMenus.createBlank("Grid", VirtualMenuStyle.GRID)
        assertEquals(VirtualMenuStyle.GRID, blankGrid.style)
        assertEquals(3, blankGrid.columns)
        assertEquals(6, blankGrid.items.size)
        assertTrue(blankGrid.items.all { it.action == VirtualMenuAction.None })

        val num6 = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_NUMBERS_6, "Nums 6")
        assertEquals(VirtualMenuStyle.RADIAL, num6.style)
        assertEquals((1..6).map(Int::toString), num6.items.map { it.label })
        assertEquals((2..7).map { VirtualMenuAction.Keys(listOf(it)) }, num6.items.map { it.action })

        val num9 = VirtualMenus.createFromTemplate(VirtualMenuTemplate.GRID_NUMBERS_9, "Nums 9")
        assertEquals(VirtualMenuStyle.GRID, num9.style)
        assertEquals(3, num9.columns)
        assertEquals((1..9).map(Int::toString), num9.items.map { it.label })
        assertEquals((2..10).map { VirtualMenuAction.Keys(listOf(it)) }, num9.items.map { it.action })

        val fn6 = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_FUNCTION_6, "Fn 6")
        assertEquals(VirtualMenuStyle.RADIAL, fn6.style)
        assertEquals((1..6).map { "F$it" }, fn6.items.map { it.label })
        assertEquals((59..64).map { VirtualMenuAction.Keys(listOf(it)) }, fn6.items.map { it.action })

        val pc = VirtualMenus.createFromTemplate(VirtualMenuTemplate.GRID_PC_SHORTCUTS, "PC")
        assertEquals(VirtualMenuStyle.GRID, pc.style)
        assertEquals(3, pc.columns)
        assertEquals(listOf("Esc", "Tab", "I", "M", "E", "R"), pc.items.map { it.label })
        assertEquals(
            listOf(1, 15, 23, 50, 18, 19).map { VirtualMenuAction.Keys(listOf(it)) },
            pc.items.map { it.action },
        )
    }

    @Test
    fun validationRejectsInvalidMenusAndActions() {
        val validItem = VirtualMenuItem(label = "Ok", action = VirtualMenuAction.None)
        val validMenu = SavedVirtualMenu(name = "Valid", items = listOf(validItem))
        assertEquals("Valid", VirtualMenus.validateMenu(validMenu).name)

        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(id = " ")) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(id = "a".repeat(129))) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(name = "   ")) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(name = "a".repeat(81))) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(columns = 1)) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(columns = 5)) }
        assertThrowsIllegalArgument { VirtualMenus.validateMenu(validMenu.copy(items = emptyList())) }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = List(VirtualMenus.MAX_ITEMS + 1) { VirtualMenuItem() }))
        }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(validItem, validItem)))
        }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(VirtualMenuItem(id = " "))))
        }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(VirtualMenuItem(id = "x".repeat(129)))))
        }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(VirtualMenuItem(label = "x".repeat(33)))))
        }
        assertThrowsIllegalArgument {
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(VirtualMenuItem(icon = 99999))))
        }

        assertTrue(VirtualMenuItem(icon = InputButtonIcons.MENU).action.valid())
        assertEquals(
            InputButtonIcons.MENU,
            VirtualMenus.validateMenu(validMenu.copy(items = listOf(VirtualMenuItem(icon = InputButtonIcons.MENU)))).items.first().icon,
        )

        assertFalse(VirtualMenuAction.Keys(emptyList()).valid())
        assertFalse(VirtualMenuAction.Keys((1..9).toList()).valid())
        assertFalse(VirtualMenuAction.Keys(listOf(2, 2)).valid())
        assertFalse(VirtualMenuAction.Keys(listOf(0)).valid())
        assertFalse(VirtualMenuAction.Keys(listOf(256)).valid())
        assertFalse(VirtualMenuAction.Keys(listOf(2), holdMs = 19).valid())
        assertFalse(VirtualMenuAction.Keys(listOf(2), holdMs = 301).valid())
        assertTrue(VirtualMenuAction.Keys(listOf(2, 3), holdMs = 20).valid())
        assertTrue(VirtualMenuAction.Keys(listOf(255), holdMs = 300).valid())

        assertFalse(VirtualMenuAction.MouseButton(271).valid())
        assertFalse(VirtualMenuAction.MouseButton(277).valid())
        assertFalse(VirtualMenuAction.MouseButton(272, holdMs = 10).valid())
        assertTrue(VirtualMenuAction.MouseButton(276, holdMs = 60).valid())

        assertFalse(VirtualMenuAction.GamepadButton(InputControl.LS).valid())
        assertFalse(VirtualMenuAction.GamepadButton(InputControl.RIGHT_PAD).valid())
        assertFalse(VirtualMenuAction.GamepadButton(InputControl.A, holdMs = 350).valid())
        assertTrue(VirtualMenuAction.GamepadButton(InputControl.A, holdMs = 50).valid())
        assertTrue(VirtualMenuAction.GamepadButton(InputControl.LT, holdMs = 50).valid())
        assertTrue(VirtualMenuAction.Command(InputCommand.MENU).valid())
    }

    @Test
    fun encodeDecodeRoundTripAndCorruptionHandling() {
        val menu = SavedVirtualMenu(
            id = "menu-1",
            name = "All Actions",
            style = VirtualMenuStyle.GRID,
            columns = 4,
            items = listOf(
                VirtualMenuItem(id = "i1", label = "Empty", icon = 0, action = VirtualMenuAction.None),
                VirtualMenuItem(id = "i2", label = "Combo", icon = 15, action = VirtualMenuAction.Keys(listOf(29, 30), holdMs = 80)),
                VirtualMenuItem(id = "i3", label = "Click", icon = 0, action = VirtualMenuAction.MouseButton(273, holdMs = 120)),
                VirtualMenuItem(id = "i4", label = "Pad", icon = InputButtonIcons.QUICK_ACCESS, action = VirtualMenuAction.GamepadButton(InputControl.X, holdMs = 40)),
                VirtualMenuItem(id = "i5", label = "Menu", icon = InputButtonIcons.MENU, action = VirtualMenuAction.Command(InputCommand.KEYBOARD)),
            ),
        )
        val encoded = VirtualMenus.encodeAll(listOf(menu))
        assertEquals(listOf(menu), VirtualMenus.decodeAll(encoded))

        val withUnknownFields = JSONObject(encoded).apply {
            put("extraRootField", true)
            getJSONArray("menus").getJSONObject(0).apply {
                put("extraMenuField", "ignored")
                getJSONArray("items").getJSONObject(1).apply {
                    put("extraItemField", 42)
                    getJSONObject("action").put("extraActionField", "ignored")
                }
            }
        }
        assertEquals(listOf(menu), VirtualMenus.decodeAll(withUnknownFields.toString()))

        assertNull(VirtualMenus.decodeAll("{not json"))
        assertNull(VirtualMenus.decodeAll(JSONObject().put("version", 2).put("menus", JSONArray()).toString()))
        assertNull(VirtualMenus.decodeAll(JSONObject().put("menus", JSONArray()).toString()))
        assertNull(VirtualMenus.decodeAll(JSONObject(encoded).apply {
            getJSONArray("menus").getJSONObject(0).getJSONArray("items").getJSONObject(0)
                .put("action", JSONObject().put("type", "future-action"))
        }.toString()))
        assertNull(VirtualMenus.decodeAll(" ".repeat(512_001)))
    }

    @Test
    fun menuUsesPointerDetectsMouseButtonActions() {
        val noPointer = VirtualMenus.createFromTemplate(VirtualMenuTemplate.RADIAL_NUMBERS_6, "Keys Only")
        val withPointer = SavedVirtualMenu(
            id = "ptr-menu",
            name = "Pointer Actions",
            items = listOf(
                VirtualMenuItem(label = "Left", action = VirtualMenuAction.MouseButton(PointerGestures.BTN_LEFT)),
                VirtualMenuItem(label = "Esc", action = VirtualMenuAction.Keys(listOf(1))),
            ),
        )
        VirtualMenus.upsert(context, noPointer)
        VirtualMenus.upsert(context, withPointer)

        assertFalse(VirtualMenus.menuUsesPointer(context, "missing"))
        assertFalse(VirtualMenus.menuUsesPointer(context, noPointer.id))
        assertTrue(VirtualMenus.menuUsesPointer(context, withPointer.id))
    }

    @Test
    fun virtualMenuActionCodecDefaultsValidationAndShowsLeftMouseButton() {
        val defaultAction = InputAction.VirtualMenu()
        val defaultJson = InputProfiles.encode(defaultAction)
        assertEquals("virtual-menu", defaultJson.getString("type"))
        assertEquals("", defaultJson.getString("menuId"))
        assertEquals("hold-slide-release", defaultJson.getString("trigger"))
        assertEquals("at-button", defaultJson.getString("position"))
        assertEquals(1.0, defaultJson.getDouble("sizeScale"), 1e-6)
        assertEquals(VirtualMenus.DEFAULT_DEADZONE_PERCENT, defaultJson.getInt("deadZonePercent"))
        assertEquals(VirtualMenus.DEFAULT_OPACITY_PERCENT, defaultJson.getInt("opacityPercent"))
        assertTrue(defaultJson.getBoolean("closeOnTrigger"))
        assertTrue(defaultJson.getBoolean("highlightActive"))
        assertEquals(defaultAction, InputProfiles.decode(defaultJson))

        val custom = InputAction.VirtualMenu(
            menuId = "menu-abc",
            trigger = VirtualMenuTrigger.TAP_TOGGLE,
            position = VirtualMenuPosition.SCREEN_CENTER,
            sizeScale = 1.4f,
            deadZonePercent = 30,
            opacityPercent = 65,
            closeOnTrigger = false,
            highlightActive = false,
        )
        assertEquals(custom, InputProfiles.decode(InputProfiles.encode(custom)))
        assertEquals(defaultAction, InputProfiles.decode(JSONObject().put("type", "virtual-menu")))
        assertEquals(
            defaultAction,
            InputProfiles.decode(
                JSONObject()
                    .put("type", "virtual-menu")
                    .put("menuId", JSONObject.NULL)
                    .put("trigger", "unknown")
                    .put("position", "unknown"),
            ),
        )

        assertTrue(defaultAction.isSpecial)
        assertTrue(custom.isSpecial)

        assertTrue(defaultAction.validFor(InputControl.A))
        assertTrue(defaultAction.validFor(InputControl.LT))
        assertFalse(defaultAction.validFor(InputControl.LS))
        assertFalse(defaultAction.validFor(InputControl.LEFT_PAD))
        assertFalse(defaultAction.copy(menuId = "x".repeat(129)).validFor(InputControl.A))
        assertFalse(defaultAction.copy(sizeScale = 0.69f).validFor(InputControl.A))
        assertFalse(defaultAction.copy(sizeScale = 1.61f).validFor(InputControl.A))
        assertFalse(defaultAction.copy(sizeScale = Float.NaN).validFor(InputControl.A))
        assertFalse(defaultAction.copy(deadZonePercent = 9).validFor(InputControl.A))
        assertFalse(defaultAction.copy(deadZonePercent = 41).validFor(InputControl.A))
        assertFalse(defaultAction.copy(opacityPercent = 39).validFor(InputControl.A))
        assertFalse(defaultAction.copy(opacityPercent = 101).validFor(InputControl.A))

        assertFalse(defaultAction.validForClick())
        assertTrue(custom.validForClick())
        assertFalse(custom.copy(opacityPercent = 30).validForClick())

        val button = InputSurfaceElement(InputControl.A, .8f, .6f, .1f, .1f, id = "custom:menu")
        val trigger = InputSurfaceElement(InputControl.LT, .2f, .2f, .1f, .1f, id = "custom:lt", kind = InputElementKind.TRIGGER)
        val nonButton1d = InputSurfaceElement(InputControl.A, .2f, .4f, .2f, .2f, id = "custom:nb", kind = InputElementKind.DPAD)
        val stick = InputSurfaceElement(InputControl.LS, .2f, .7f, .2f, .2f, id = "custom:ls", kind = InputElementKind.STICK)

        assertTrue(defaultAction.validFor(button))
        assertTrue(defaultAction.validFor(trigger))
        assertFalse(defaultAction.validFor(nonButton1d))
        assertFalse(defaultAction.validFor(stick))

        assertTrue(custom.validFor(button))
        assertTrue(custom.validFor(trigger))
        assertTrue(custom.validFor(nonButton1d))
        assertFalse(custom.validFor(stick))

        val game = InputProfile.defaults(InputProfile.GAME)
        val bound = game.copy(elements = mapOf(InputRole.PRIMARY to mapOf(button.id to defaultAction)))
        assertFalse(bound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
        val clickBound = game.copy(
            elements = mapOf(InputRole.PRIMARY to mapOf(button.id to custom)),
            clicks = mapOf(InputRole.PRIMARY to mapOf(button.id to custom)),
        )
        assertFalse(clickBound.showsLeftMouseButton(InputRole.PRIMARY, listOf(button), game))
    }

    @Test
    fun routerRefCountsVirtualKeysAndButtonsAndSendsCommands() {
        val keys = mutableListOf<Pair<Int, Boolean>>()
        val buttons = mutableListOf<Pair<Int, Boolean>>()
        val commands = mutableListOf<Pair<InputCommand, InputRole>>()
        val router = InputRouter(object : InputOutput {
            override fun key(code: Int, down: Boolean) { keys += code to down }
            override fun button(code: Int, down: Boolean) { buttons += code to down }
            override fun pointer(dx: Float, dy: Float) {}
            override fun scroll(steps: Int) {}
            override fun command(command: InputCommand) { commands += command to InputRole.PHYSICAL }
            override fun command(command: InputCommand, role: InputRole) { commands += command to role }
            override fun requestMotion() {}
        })

        router.setProfile(
            InputProfile(
                id = "test",
                bindings = mapOf(
                    InputRole.PRIMARY to mapOf(
                        InputControl.A to InputAction.Keys(listOf(30)),
                        InputControl.B to InputAction.MouseButton(272),
                    ),
                ),
            ),
        )
        val keyChannel = router.channel(InputRole.PRIMARY, InputControl.A)
        val btnChannel = router.channel(InputRole.PRIMARY, InputControl.B)

        keyChannel.update(1f)
        router.pressVirtualKeys(listOf(30, 42, 0, 256))
        router.releaseVirtualKeys(listOf(30, 42, 0, 256))
        assertEquals(listOf(30 to true, 42 to true, 42 to false), keys)
        keyChannel.update(0f)
        assertEquals(listOf(30 to true, 42 to true, 42 to false, 30 to false), keys)

        btnChannel.update(1f)
        router.setVirtualButton(272, true)
        router.setVirtualButton(271, true)
        router.setVirtualButton(272, false)
        assertEquals(listOf(272 to true), buttons)
        btnChannel.update(0f)
        assertEquals(listOf(272 to true, 272 to false), buttons)

        router.sendVirtualCommand(InputCommand.KEYBOARD, InputRole.PRIMARY)
        assertEquals(listOf(InputCommand.KEYBOARD to InputRole.PRIMARY), commands)

        router.pressVirtualKeys(listOf(28))
        router.setVirtualButton(273, true)
        router.setEnabled(false)
        router.pressVirtualKeys(listOf(29))
        router.setVirtualButton(274, true)
        router.sendVirtualCommand(InputCommand.MENU, InputRole.SECONDARY)
        router.releaseVirtualKeys(listOf(28))
        router.setVirtualButton(273, false)
        assertEquals(listOf(30 to true, 42 to true, 42 to false, 30 to false, 28 to true, 28 to false), keys)
        assertEquals(listOf(272 to true, 272 to false, 273 to true, 273 to false), buttons)
        assertEquals(listOf(InputCommand.KEYBOARD to InputRole.PRIMARY), commands)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
