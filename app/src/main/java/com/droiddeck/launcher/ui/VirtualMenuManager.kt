package com.droiddeck.launcher.ui

import android.content.Context
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.droiddeck.launcher.R
import com.droiddeck.launcher.input.InputButtonIcons
import com.droiddeck.launcher.input.InputCommand
import com.droiddeck.launcher.input.InputControl
import com.droiddeck.launcher.input.PC_MODIFIERS
import com.droiddeck.launcher.input.SavedVirtualMenu
import com.droiddeck.launcher.input.VirtualMenuAction
import com.droiddeck.launcher.input.VirtualMenuItem
import com.droiddeck.launcher.input.VirtualMenuStyle
import com.droiddeck.launcher.input.VirtualMenuTemplate
import com.droiddeck.launcher.input.VirtualMenus
import com.droiddeck.launcher.input.pcKeyLabel
import com.droiddeck.launcher.input.valid

@Composable
internal fun rememberVirtualMenus(): State<List<SavedVirtualMenu>> {
    val context = LocalContext.current
    val state = remember(context) { mutableStateOf(VirtualMenus.read(context)) }
    DisposableEffect(context) {
        val listener = { state.value = VirtualMenus.read(context) }
        state.value = VirtualMenus.read(context)
        VirtualMenus.addListener(listener)
        onDispose { VirtualMenus.removeListener(listener) }
    }
    return state
}

@Composable
internal fun VirtualMenuManagerDialog(
    onDismiss: () -> Unit,
    onSelectMenu: ((String) -> Unit)? = null,
) {
    val host = rememberMenuHost()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(8.dp)) {
            CompositionLocalProvider(
                LocalNarrowPane provides (maxWidth < NarrowPaneWidth),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        VirtualMenuManagerContent(host, onBack = onDismiss, onSelectMenu = onSelectMenu)
                    }
                }
            }
        }
    }
}

@Composable
internal fun VirtualMenuManagerContent(
    host: MenuHost,
    onBack: () -> Unit,
    onSelectMenu: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val menus by rememberVirtualMenus()
    var editingMenu by remember { mutableStateOf<SavedVirtualMenu?>(null) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }
    var deleteTarget by remember { mutableStateOf<SavedVirtualMenu?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun stepBack() {
        host.open = null
        when {
            editingItemIndex != null -> editingItemIndex = null
            editingMenu != null -> editingMenu = null
            else -> onBack()
        }
    }

    BackHandler(enabled = editingMenu != null || editingItemIndex != null, onBack = ::stepBack)

    val activeMenu = editingMenu
    val activeItemIndex = editingItemIndex?.takeIf { activeMenu != null && it in activeMenu.items.indices }
    LaunchedEffect(editingItemIndex, activeItemIndex) {
        if (editingItemIndex != null && activeItemIndex == null) editingItemIndex = null
    }

    when {
        activeMenu != null && activeItemIndex != null -> {
            val original = activeMenu.items[activeItemIndex]
            key(activeMenu.id, activeItemIndex, original.id) {
                VirtualMenuItemEditorPage(
                    host = host,
                    menuName = activeMenu.name,
                    item = original,
                    onBack = ::stepBack,
                    onSave = { updated ->
                        val items = activeMenu.items.toMutableList().also { it[activeItemIndex] = updated }
                        editingMenu = activeMenu.copy(items = items)
                        host.open = null
                        editingItemIndex = null
                    },
                )
            }
        }
        activeMenu != null -> {
            VirtualMenuEditorPage(
                host = host,
                draftMenu = activeMenu,
                onDraftChange = { editingMenu = it },
                onBack = ::stepBack,
                onEditItem = { index ->
                    host.open = null
                    editingItemIndex = index
                },
                onSave = {
                    runCatching { VirtualMenus.upsert(context, activeMenu) }
                        .onSuccess {
                            host.open = null
                            editingMenu = null
                        }
                        .onFailure {
                            error = it.message ?: context.getString(R.string.input_save_failed)
                        }
                },
            )
        }
        else -> {
            VirtualMenuListPage(
                host = host,
                menus = menus,
                onBack = ::stepBack,
                onSelectMenu = onSelectMenu,
                onCreateBlank = { style ->
                    host.open = null
                    editingMenu = VirtualMenus.createBlank(defaultMenuName(context, style, menus.size), style)
                },
                onCreateTemplate = { template ->
                    host.open = null
                    editingMenu = VirtualMenus.createFromTemplate(
                        template,
                        context.getString(templateLabelRes(template)),
                    )
                },
                onEdit = { menu ->
                    host.open = null
                    editingMenu = menu
                },
                onDuplicate = { menu ->
                    val copySuffix = context.getString(R.string.input_virtual_menu_copy_suffix)
                    val copyName = "${menu.name} ($copySuffix)".take(80)
                    runCatching { VirtualMenus.duplicate(context, menu.id, copyName) }
                        .onFailure { error = it.message ?: context.getString(R.string.input_save_failed) }
                },
                onRequestDelete = { deleteTarget = it },
            )
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.input_virtual_menu_delete_title)) },
            text = { Text(stringResource(R.string.input_virtual_menu_delete_body, target.name)) },
            confirmButton = {
                PadTextButton(
                    modifier = Modifier.testTag("virtual-menu-delete-confirm"),
                    onClick = {
                        deleteTarget = null
                        runCatching { VirtualMenus.remove(context, target.id) }
                            .onFailure { error = it.message ?: context.getString(R.string.input_save_failed) }
                    },
                ) { Text(stringResource(R.string.input_delete)) }
            },
            dismissButton = {
                PadTextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(stringResource(R.string.input_save_failed)) },
            text = { Text(message) },
            confirmButton = {
                PadTextButton(onClick = { error = null }) {
                    Text(stringResource(R.string.common_ok))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VirtualMenuListPage(
    host: MenuHost,
    menus: List<SavedVirtualMenu>,
    onBack: () -> Unit,
    onSelectMenu: ((String) -> Unit)?,
    onCreateBlank: (VirtualMenuStyle) -> Unit,
    onCreateTemplate: (VirtualMenuTemplate) -> Unit,
    onEdit: (SavedVirtualMenu) -> Unit,
    onDuplicate: (SavedVirtualMenu) -> Unit,
    onRequestDelete: (SavedVirtualMenu) -> Unit,
) {
    val pal = LocalPalette.current
    val templatesOpen = host.open == "virtual-menu-templates"
    SettingsPage(
        host = host,
        title = stringResource(R.string.input_virtual_menus),
        onBack = onBack,
        lede = stringResource(R.string.input_virtual_menus_hint),
        compactLayout = true,
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryButton(
                stringResource(R.string.input_virtual_menu_create_radial),
                compact = true,
                modifier = Modifier.testTag("virtual-menu-create-radial"),
            ) { onCreateBlank(VirtualMenuStyle.RADIAL) }
            SecondaryButton(
                stringResource(R.string.input_virtual_menu_create_grid),
                compact = true,
                modifier = Modifier.testTag("virtual-menu-create-grid"),
            ) { onCreateBlank(VirtualMenuStyle.GRID) }
            Box {
                SecondaryButton(
                    stringResource(R.string.input_virtual_menu_templates),
                    compact = true,
                    modifier = Modifier.testTag("virtual-menu-templates"),
                ) { host.open = if (templatesOpen) null else "virtual-menu-templates" }
                AnchoredMenu(
                    open = templatesOpen,
                    onDismiss = { if (host.open == "virtual-menu-templates") host.open = null },
                    title = stringResource(R.string.input_virtual_menu_templates),
                ) { firstItemFocus ->
                    VirtualMenuTemplate.entries.forEachIndexed { index, template ->
                        MenuItem(
                            label = stringResource(templateLabelRes(template)),
                            checked = false,
                            focusRequester = if (index == 0) firstItemFocus else null,
                        ) { onCreateTemplate(template) }
                    }
                }
            }
        }

        if (menus.isEmpty()) {
            SettingsGroup(stringResource(R.string.input_virtual_menus)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.input_virtual_menus_empty),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.input_virtual_menus_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            SettingsGroup(
                stringResource(R.string.input_virtual_menus),
                detail = stringResource(R.string.input_virtual_menus_count, menus.size),
            ) {
                menus.forEachIndexed { index, menu ->
                    val styleLabel = stringResource(
                        if (menu.style == VirtualMenuStyle.RADIAL) R.string.input_virtual_menu_style_radial
                        else R.string.input_virtual_menu_style_grid,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("virtual-menu-row-${menu.id}")
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                menu.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "$styleLabel · ${stringResource(R.string.input_virtual_menu_items_count, menu.items.size)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (onSelectMenu != null) {
                                PrimaryButton(
                                    stringResource(R.string.fm_select),
                                    compact = true,
                                    modifier = Modifier.testTag("virtual-menu-select-${menu.id}"),
                                ) { onSelectMenu(menu.id) }
                            }
                            SecondaryButton(
                                stringResource(R.string.ctrl_edit),
                                compact = true,
                                modifier = Modifier.testTag("virtual-menu-edit-${menu.id}"),
                            ) { onEdit(menu) }
                            SecondaryButton(
                                stringResource(R.string.flow_duplicate),
                                compact = true,
                                modifier = Modifier.testTag("virtual-menu-duplicate-${menu.id}"),
                            ) { onDuplicate(menu) }
                            SecondaryButton(
                                stringResource(R.string.input_delete),
                                compact = true,
                                modifier = Modifier.testTag("virtual-menu-delete-${menu.id}"),
                            ) { onRequestDelete(menu) }
                        }
                    }
                    if (index < menus.lastIndex) {
                        HorizontalDivider(color = pal.line)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VirtualMenuEditorPage(
    host: MenuHost,
    draftMenu: SavedVirtualMenu,
    onDraftChange: (SavedVirtualMenu) -> Unit,
    onBack: () -> Unit,
    onEditItem: (Int) -> Unit,
    onSave: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val pal = LocalPalette.current
    val renderer = remember(context) { VirtualMenuOverlayRenderer(context) }
    var previewHovered by remember(draftMenu.id) { mutableIntStateOf(-1) }
    val safeHovered = if (previewHovered in draftMenu.items.indices) previewHovered else -1
    val validMenu = remember(draftMenu) { runCatching { VirtualMenus.validateMenu(draftMenu) }.isSuccess }

    SettingsPage(
        host = host,
        title = draftMenu.name.ifBlank { stringResource(R.string.input_virtual_menus) },
        onBack = onBack,
        eyebrow = stringResource(R.string.input_virtual_menus),
        compactLayout = true,
        action = {
            PrimaryButton(
                stringResource(R.string.gesture_save_changes),
                enabled = validMenu,
                compact = true,
                modifier = Modifier.testTag("virtual-menu-save"),
                onClick = onSave,
            )
        },
    ) {
        val previewShape = RoundedCornerShape(14.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .padding(vertical = 8.dp)
                .clip(previewShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .border(1.dp, pal.line, previewShape)
                .testTag("virtual-menu-preview")
                .clickable {
                    previewHovered = when {
                        draftMenu.items.isEmpty() -> -1
                        safeHovered + 1 >= draftMenu.items.size -> -1
                        else -> safeHovered + 1
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                renderer.drawPreview(
                    canvas = drawContext.canvas.nativeCanvas,
                    menu = draftMenu,
                    width = size.width,
                    height = size.height,
                    density = density.density,
                    hoveredIndex = safeHovered,
                )
            }
        }

        OutlinedTextField(
            value = draftMenu.name,
            onValueChange = { onDraftChange(draftMenu.copy(name = it.take(80))) },
            label = { Text(stringResource(R.string.input_name)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .testTag("virtual-menu-name-input"),
        )

        SettingsGroup(stringResource(R.string.input_virtual_menu_style)) {
            ChoiceRow(
                host,
                "virtual-menu-style",
                stringResource(R.string.input_virtual_menu_style),
                null,
                listOf(
                    VirtualMenuStyle.RADIAL to stringResource(R.string.input_virtual_menu_style_radial),
                    VirtualMenuStyle.GRID to stringResource(R.string.input_virtual_menu_style_grid),
                ),
                draftMenu.style,
            ) { onDraftChange(draftMenu.copy(style = it)) }
            if (draftMenu.style == VirtualMenuStyle.GRID) {
                ChoiceRow(
                    host,
                    "virtual-menu-columns",
                    stringResource(R.string.input_virtual_menu_columns),
                    null,
                    (VirtualMenus.MIN_COLUMNS..VirtualMenus.MAX_COLUMNS).map {
                        it to stringResource(R.string.input_virtual_menu_columns_value, it)
                    },
                    draftMenu.columns,
                ) { onDraftChange(draftMenu.copy(columns = it)) }
            }
        }

        SettingsGroup(
            stringResource(R.string.input_virtual_menu_items),
            detail = stringResource(R.string.input_virtual_menu_items_count, draftMenu.items.size),
        ) {
            draftMenu.items.forEachIndexed { index, item ->
                val displayLabel = item.label.trim()
                    .ifEmpty { virtualMenuActionShortLabel(context, item.action) }
                    .ifEmpty { stringResource(R.string.input_virtual_menu_item_action_none) }
                val actionSummary = virtualMenuActionSummary(context, item.action)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("virtual-menu-item-row-$index")
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (item.icon != 0) InputIconGlyph(item.icon)
                        Column(Modifier.weight(1f)) {
                            Text(
                                displayLabel,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                actionSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SecondaryButton(
                            stringResource(R.string.ctrl_edit),
                            compact = true,
                            modifier = Modifier.testTag("virtual-menu-item-edit-$index"),
                        ) { onEditItem(index) }
                        SecondaryButton(
                            "↑",
                            enabled = index > 0,
                            compact = true,
                            modifier = Modifier.testTag("virtual-menu-item-up-$index"),
                        ) { onDraftChange(swapItems(draftMenu, index, index - 1)) }
                        SecondaryButton(
                            "↓",
                            enabled = index < draftMenu.items.lastIndex,
                            compact = true,
                            modifier = Modifier.testTag("virtual-menu-item-down-$index"),
                        ) { onDraftChange(swapItems(draftMenu, index, index + 1)) }
                        SecondaryButton(
                            stringResource(R.string.input_delete),
                            enabled = draftMenu.items.size > 1,
                            compact = true,
                            modifier = Modifier.testTag("virtual-menu-item-delete-$index"),
                        ) {
                            val nextItems = draftMenu.items.filterIndexed { i, _ -> i != index }
                            if (previewHovered >= nextItems.size) previewHovered = -1
                            onDraftChange(draftMenu.copy(items = nextItems))
                        }
                    }
                }
                HorizontalDivider(color = pal.line)
            }
            Box(Modifier.padding(12.dp)) {
                SecondaryButton(
                    stringResource(R.string.input_virtual_menu_add_item),
                    enabled = draftMenu.items.size < VirtualMenus.MAX_ITEMS,
                    compact = true,
                    modifier = Modifier.testTag("virtual-menu-add-item"),
                ) { onDraftChange(draftMenu.copy(items = draftMenu.items + VirtualMenuItem())) }
            }
        }
    }
}

@Composable
private fun VirtualMenuItemEditorPage(
    host: MenuHost,
    menuName: String,
    item: VirtualMenuItem,
    onBack: () -> Unit,
    onSave: (VirtualMenuItem) -> Unit,
) {
    val context = LocalContext.current
    var draftItem by remember(item.id) { mutableStateOf(item) }
    var keysPickerOpen by remember(item.id) { mutableStateOf(false) }
    val gamepadControls = remember { InputControl.entries.filter { it.dimensions == 1 && !it.isTrackpad } }
    val currentActionType = when (draftItem.action) {
        VirtualMenuAction.None -> "none"
        is VirtualMenuAction.Keys -> "keys"
        is VirtualMenuAction.MouseButton -> "mouse"
        is VirtualMenuAction.GamepadButton -> "gamepad"
        is VirtualMenuAction.Command -> "command"
    }
    val currentPulseMs = when (val a = draftItem.action) {
        is VirtualMenuAction.Keys -> a.holdMs
        is VirtualMenuAction.MouseButton -> a.holdMs
        is VirtualMenuAction.GamepadButton -> a.holdMs
        else -> VirtualMenuAction.DEFAULT_PULSE_MS
    }

    SettingsPage(
        host = host,
        title = stringResource(R.string.input_virtual_menu_edit_item),
        onBack = onBack,
        eyebrow = menuName.ifBlank { null },
        compactLayout = true,
        action = {
            PrimaryButton(
                stringResource(R.string.gesture_save_changes),
                enabled = draftItem.action.valid(),
                compact = true,
                modifier = Modifier.testTag("virtual-menu-item-save"),
            ) { onSave(draftItem.copy(label = draftItem.label.trim().take(32))) }
        },
    ) {
        OutlinedTextField(
            value = draftItem.label,
            onValueChange = { draftItem = draftItem.copy(label = it.take(32)) },
            label = { Text(stringResource(R.string.input_virtual_menu_item_label)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .testTag("virtual-menu-item-label-input"),
        )

        SettingsGroup(stringResource(R.string.input_button_symbol)) {
            val iconOpen = host.open == "virtual-menu-item-icon"
            SettingsRow(stringResource(R.string.input_button_symbol), null, highlighted = iconOpen) {
                Box {
                    ValueChip(
                        if (draftItem.icon == 0) stringResource(R.string.input_button_text)
                        else InputButtonIcons.label(context, draftItem.icon),
                        iconOpen,
                        modifier = Modifier.testTag("setting-virtual-menu-item-icon"),
                    ) { host.open = if (iconOpen) null else "virtual-menu-item-icon" }
                    AnchoredMenu(
                        open = iconOpen,
                        onDismiss = { if (host.open == "virtual-menu-item-icon") host.open = null },
                        title = stringResource(R.string.input_button_symbol),
                    ) { firstItemFocus ->
                        MenuItem(
                            stringResource(R.string.input_button_text),
                            draftItem.icon == 0,
                            focusRequester = firstItemFocus,
                        ) {
                            draftItem = draftItem.copy(icon = 0)
                            host.open = null
                        }
                        for (code in InputButtonIcons.codes) {
                            MenuItem(
                                InputButtonIcons.label(context, code),
                                draftItem.icon == code,
                                leading = { InputIconGlyph(code) },
                            ) {
                                draftItem = draftItem.copy(icon = code)
                                host.open = null
                            }
                        }
                    }
                }
            }
        }

        SettingsGroup(stringResource(R.string.input_action)) {
            ChoiceRow(
                host,
                "virtual-menu-item-action-type",
                stringResource(R.string.input_virtual_menu_item_action_type),
                null,
                listOf(
                    "none" to stringResource(R.string.input_virtual_menu_item_action_none),
                    "keys" to stringResource(R.string.input_keys),
                    "mouse" to stringResource(R.string.input_mouse_click),
                    "gamepad" to stringResource(R.string.input_virtual_menu_item_action_gamepad),
                    "command" to stringResource(R.string.input_command),
                ),
                currentActionType,
            ) { type ->
                keysPickerOpen = false
                val nextAction = when (type) {
                    "keys" -> VirtualMenuAction.Keys(listOf(28), currentPulseMs)
                    "mouse" -> VirtualMenuAction.MouseButton(272, currentPulseMs)
                    "gamepad" -> VirtualMenuAction.GamepadButton(
                        gamepadControls.firstOrNull { it == InputControl.A } ?: gamepadControls.first(),
                        currentPulseMs,
                    )
                    "command" -> VirtualMenuAction.Command(InputCommand.MENU)
                    else -> VirtualMenuAction.None
                }
                draftItem = draftItem.copy(action = nextAction)
            }

            when (val action = draftItem.action) {
                is VirtualMenuAction.Keys -> {
                    ActionRow(
                        stringResource(R.string.input_keys),
                        action.codes.joinToString(" + ") { pcKeyLabel(context, it) },
                        stringResource(R.string.ctrl_edit),
                        { keysPickerOpen = true },
                        modifier = Modifier.testTag("virtual-menu-item-keys-edit"),
                    )
                }
                is VirtualMenuAction.MouseButton -> {
                    ChoiceRow(
                        host,
                        "virtual-menu-item-mouse",
                        stringResource(R.string.input_mouse_click),
                        null,
                        (272..274).map { code ->
                            code to stringResource(
                                when (code) {
                                    272 -> R.string.input_mouse_left
                                    273 -> R.string.input_mouse_right
                                    else -> R.string.input_mouse_middle
                                },
                            )
                        },
                        action.code,
                    ) { draftItem = draftItem.copy(action = action.copy(code = it)) }
                }
                is VirtualMenuAction.GamepadButton -> {
                    ChoiceRow(
                        host,
                        "virtual-menu-item-gamepad",
                        stringResource(R.string.input_virtual_menu_item_action_gamepad),
                        null,
                        gamepadControls.map { it to it.label },
                        action.control,
                    ) { draftItem = draftItem.copy(action = action.copy(control = it)) }
                }
                is VirtualMenuAction.Command -> {
                    ChoiceRow(
                        host,
                        "virtual-menu-item-command",
                        stringResource(R.string.input_command),
                        null,
                        InputCommand.entries.map { it to commandLabel(it) },
                        action.command,
                    ) { draftItem = draftItem.copy(action = VirtualMenuAction.Command(it)) }
                }
                VirtualMenuAction.None -> Unit
            }

            if (draftItem.action is VirtualMenuAction.Keys ||
                draftItem.action is VirtualMenuAction.MouseButton ||
                draftItem.action is VirtualMenuAction.GamepadButton
            ) {
                SliderRow(
                    stringResource(R.string.input_virtual_menu_item_pulse),
                    stringResource(R.string.input_virtual_menu_item_pulse_hint),
                    currentPulseMs.coerceIn(VirtualMenuAction.MIN_PULSE_MS, VirtualMenuAction.MAX_PULSE_MS),
                    VirtualMenuAction.MIN_PULSE_MS..VirtualMenuAction.MAX_PULSE_MS,
                    step = 10,
                    format = { "${it}ms" },
                    modifier = Modifier.testTag("virtual-menu-item-pulse"),
                ) { ms ->
                    val next = when (val a = draftItem.action) {
                        is VirtualMenuAction.Keys -> a.copy(holdMs = ms)
                        is VirtualMenuAction.MouseButton -> a.copy(holdMs = ms)
                        is VirtualMenuAction.GamepadButton -> a.copy(holdMs = ms)
                        else -> a
                    }
                    draftItem = draftItem.copy(action = next)
                }
            }
        }
    }

    val currentKeys = draftItem.action as? VirtualMenuAction.Keys
    if (keysPickerOpen && currentKeys != null) {
        KeyCombinationPicker(
            onDismiss = { keysPickerOpen = false },
            initial = currentKeys.codes,
            sequence = true,
            sequenceLimit = 8,
            title = stringResource(R.string.input_keys),
            confirm = stringResource(R.string.gesture_save_changes),
            onAdd = { codes ->
                draftItem = draftItem.copy(
                    action = currentKeys.copy(
                        codes = codes.sortedBy { code -> if (code in PC_MODIFIERS) 0 else 1 },
                    ),
                )
                keysPickerOpen = false
            },
        )
    }
}

@Composable
private fun InputIconGlyph(code: Int) {
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme.onSurface
    val symbol = remember(context, code) { InputButtonIcons.drawable(context, code) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(Modifier.size(22.dp)) {
        paint.color = android.graphics.Color.argb(
            (color.alpha * 255).toInt(),
            (color.red * 255).toInt(),
            (color.green * 255).toInt(),
            (color.blue * 255).toInt(),
        )
        InputButtonIcons.draw(
            drawContext.canvas.nativeCanvas,
            code,
            size.width / 2f,
            size.height / 2f,
            size.minDimension,
            paint,
            symbol,
        )
    }
}

private fun templateLabelRes(template: VirtualMenuTemplate): Int = when (template) {
    VirtualMenuTemplate.RADIAL_NUMBERS_6 -> R.string.input_virtual_menu_tpl_radial_num
    VirtualMenuTemplate.GRID_NUMBERS_9 -> R.string.input_virtual_menu_tpl_grid_num
    VirtualMenuTemplate.RADIAL_FUNCTION_6 -> R.string.input_virtual_menu_tpl_radial_fn
    VirtualMenuTemplate.GRID_PC_SHORTCUTS -> R.string.input_virtual_menu_tpl_grid_pc
}

private fun defaultMenuName(context: Context, style: VirtualMenuStyle, existingCount: Int): String {
    val base = context.getString(
        if (style == VirtualMenuStyle.RADIAL) R.string.input_virtual_menu_style_radial
        else R.string.input_virtual_menu_style_grid,
    )
    return "$base ${existingCount + 1}".take(80)
}

private fun swapItems(menu: SavedVirtualMenu, from: Int, to: Int): SavedVirtualMenu {
    if (from !in menu.items.indices || to !in menu.items.indices || from == to) return menu
    val next = menu.items.toMutableList()
    val tmp = next[from]
    next[from] = next[to]
    next[to] = tmp
    return menu.copy(items = next)
}

private fun virtualMenuActionSummary(context: Context, action: VirtualMenuAction): String {
    if (action is VirtualMenuAction.None) {
        return context.getString(R.string.input_virtual_menu_item_action_none)
    }
    val base = virtualMenuActionShortLabel(context, action)
    val holdMs = when (action) {
        is VirtualMenuAction.Keys -> action.holdMs
        is VirtualMenuAction.MouseButton -> action.holdMs
        is VirtualMenuAction.GamepadButton -> action.holdMs
        else -> null
    }
    return if (holdMs != null) "$base · ${holdMs}ms" else base
}
