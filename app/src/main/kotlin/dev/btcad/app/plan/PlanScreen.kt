package dev.btcad.app.plan

import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.ContentCopy
import dev.btcad.measure.nameOf
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.BottomSheetDefaults
import dev.btcad.app.photo.PhotoEditor
import dev.btcad.app.photo.PhotoFiles
import dev.btcad.measure.slotNumbers
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.btcad.app.container
import dev.btcad.app.ui.LocalPalette
import dev.btcad.app.ui.palette
import dev.btcad.app.ui.AnimatedIcon
import dev.btcad.app.ui.IconMotion
import dev.btcad.app.ui.Lucide
import dev.btcad.app.ui.LucideButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import dev.btcad.app.ui.PlanTheme
import dev.btcad.measure.AutoConnectMode
import dev.btcad.measure.Tolerance
import dev.btcad.measure.device.ConnectionState

/** Bottom sheet peek: active slot, live value and the three big buttons. */
private val SheetPeek = 196.dp // fits the 46 sp readout and the 56 dp keys

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(vm: PlanViewModel, onOpenDevice: () -> Unit, onOpenSettings: () -> Unit = {}) {
    // F-64: the 3D view takes the canvas's place; sheet, mode rail, keypad and editor stay the same
    var show3d by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val session by vm.sessionState.collectAsStateWithLifecycle()
    val device by vm.deviceState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val snackbar = remember { SnackbarHostState() }
    val sheet = rememberBottomSheetScaffoldState()
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    val scope = rememberCoroutineScope()
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> vm.onCameraResult(ok) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::onGalleryPicked) }
    fun write(uri: Uri, bytes: ByteArray): Boolean = try {
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
    } catch (e: Exception) { // provider offline, revoked permission, disk full …
        scope.launch { snackbar.showSnackbar("Could not save: ${e.message ?: e.javaClass.simpleName}") }
        false
    }
    var showLayers by remember { mutableStateOf(false) }
    var showNorth by remember { mutableStateOf(false) }
    var showSite by remember { mutableStateOf(false) }
    var showAngle by remember { mutableStateOf(false) }
    var styleArea by remember { mutableStateOf<String?>(null) }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val ex = vm.pendingExport ?: return@rememberLauncherForActivityResult
        vm.pendingExport = null
        if (uri != null && write(uri, ex.csv.toByteArray())) scope.launch { snackbar.showSnackbar("Exported DXF, PDF report and CSV") }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val ex = vm.pendingExport ?: return@rememberLauncherForActivityResult
        if (uri != null && write(uri, ex.pdf)) saveCsv.launch("${ex.baseName}_readings.csv") else vm.pendingExport = null
    }
    val saveDxf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/vnd.dxf")) { uri ->
        val ex = vm.pendingExport ?: return@rememberLauncherForActivityResult
        if (uri != null && write(uri, ex.dxf)) savePdf.launch("${ex.baseName}_report.pdf") else vm.pendingExport = null
    }

    LaunchedEffect(Unit) {
        vm.effects.collect { e ->
            when (e) {
                is PlanEffect.Message -> {
                    // don't block the next effect (beep, haptic) behind a 4 s snackbar; newest message wins
                    snackbar.currentSnackbarData?.dismiss()
                    scope.launch {
                        if (e.undo) { if (snackbar.showSnackbar(e.text, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.undo() }
                        else snackbar.showSnackbar(e.text)
                    }
                }
                PlanEffect.ReadingLanded -> {
                    view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
                }
                PlanEffect.Rejected -> {
                    view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
                    tone?.startTone(ToneGenerator.TONE_PROP_NACK, 150)
                }
                is PlanEffect.ExportReady -> {
                    vm.pendingExport = e
                    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(java.util.Date())
                    saveDxf.launch("${e.baseName}_measured_$stamp.dxf")
                }
            }
        }
    }

    // An opaque strip behind the navigation bar keeps list rows and chips from showing through the
    // system buttons (found on a phone with 3-button nav).
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
    BottomSheetScaffold(
        scaffoldState = sheet,
        // the peek must clear the system navigation bar (3-button nav is ~48 dp), or Shoot sits under Home
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        sheetPeekHeight = if (ui.render != null) SheetPeek + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp,
        // thinner handle than M3's 22 dp padding: the plan gets the height
        sheetDragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
            }
        },
        topBar = {
            // instrument header: plan name and a one-line status readout (direction A)
            TopAppBar(
                title = {
                    Column {
                        Text(ui.fileName?.removeSuffix(".dxf") ?: "BT Floorplan", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (ui.render != null) Text(
                            "${session.slots.count { it.effectiveValue != null }}/${session.slots.size} measured · ±${mm(ui.tolerance.metres, ui.decimalComma)} mm",
                            style = TextStyle(fontFamily = dev.btcad.app.ui.MonoFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        )
                    }
                },
                expandedHeight = 56.dp,
                actions = {
                    LucideButton(Lucide.Undo2, "Undo", IconMotion.TWIST_BACK, vm::undo)
                    ThemeMenu(ui.theme, vm::setTheme)
                    LucideButton(Lucide.Layers, "Layers", IconMotion.NUDGE_UP, { showLayers = true }, enabled = ui.render != null)
                    OverflowMenu(vm, ui, onOpen = { openDoc.launch(arrayOf("*/*")) }, onNorth = { showNorth = true }, onSite = { showSite = true }, onSettings = onOpenSettings, show3d = show3d, on3d = { show3d = !show3d })
                },
            )
        },
        sheetContent = {
            MeasureSheetContent(
                session, ui.decimalComma,
                modifier = Modifier.weight(1f, fill = false),
                photoDir = vm.photoDir(), onOpenPhoto = vm::openPhoto,
                onSelect = vm::select, onKeypad = vm::openKeypad, onTrigger = { vm.trigger() }, onSkip = vm::skip,
                onResolve = vm::resolve, onAssignInbox = vm::assignInbox, onDeleteReadings = vm::deleteReadings,
                onMeasureArea = vm::measureArea, toleranceMetres = ui.tolerance.metres, onStyleArea = { styleArea = it },
                lastLanded = ui.landed?.first?.let(session::slot),
                onApplyMeasurement = vm::applyMeasurement,
                // tap: slide down, pop the line, slide back up; swipe right: slide down and keep it enlarged
                onShow = { id ->
                    scope.launch {
                        sheet.bottomSheetState.partialExpand(); vm.showOnPlan(id, keep = false)
                        kotlinx.coroutines.delay(900); sheet.bottomSheetState.expand()
                    }
                },
                onMark = { id -> scope.launch { sheet.bottomSheetState.partialExpand(); vm.showOnPlan(id, keep = true) } },
                onClear = vm::clearSlot,
            )
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        },
    ) { padding ->
        // the plan is a card inside the chrome, like an instrument's display; the start screen is ordinary UI
        Box(
            Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.surface)
                .then(
                    if (ui.render == null) Modifier
                    // hairline edge: in Sunlight the white plan would otherwise melt into the paper chrome
                    else Modifier.padding(horizontal = 8.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp)).background(ui.theme.palette().background),
                ),
        ) {
            val render = ui.render
            when {
                ui.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                render == null -> EmptyState(ui.error, onSample = vm::openSample, onSketch = vm::newSketch) { openDoc.launch(arrayOf("*/*")) }
                else -> {
                    val viewport = vm.viewport
                    if (show3d) Plan3d(vm, session, ui, Modifier.fillMaxSize()) else PlanCanvas(
                        render, session, ui, viewport,
                        onTap = vm::onTap, onDragStart = vm::onDragStart, onDragMove = vm::onDragMove, onDragEnd = vm::onDragEnd, onDragCancel = vm::onDragCancel,
                        onLongPress = { w, r, at -> vm.onLongPress(w, r, at.x, at.y) },
                        // chips; mode rail, plus the action row above it when shown (the sheet is outside this area)
                        coveredTop = 64.dp, coveredBottom = if (hasModeActions(ui)) 140.dp else 80.dp,
                    )
                    val edge by androidx.compose.ui.platform.LocalContext.current.container.ble.edge.collectAsStateWithLifecycle()
                    DeviceChip(device, edge, Modifier.align(Alignment.TopStart).padding(10.dp), onClick = onOpenDevice)
                    ContextMenu(ui, session, vm, onStyleArea = { styleArea = it }, onDeleted = { what ->
                        scope.launch {
                            if (snackbar.showSnackbar("$what deleted", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.undo()
                        }
                    })
                    ui.moving?.let {
                        // "Move…" from the long-press menu: next tap places it
                        Surface(Modifier.align(Alignment.TopCenter).padding(top = 64.dp), shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 3.dp) {
                            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Tap where it should go", style = MaterialTheme.typography.labelLarge)
                                TextButton(onClick = vm::cancelMove) { Text("Cancel") }
                            }
                        }
                    }
                    // one floating pill for the map tools (like Planner 5D's right rail), not a stack of FABs
                    androidx.compose.material3.Surface(
                        Modifier.align(Alignment.TopEnd).padding(10.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp,
                    ) { Column(Modifier.padding(vertical = 4.dp)) {
                        if (show3d) LucideButton(Lucide.Map, "Back to the 2D plan", IconMotion.POP, { show3d = false })
                        else LucideButton(Lucide.Scan, "Fit drawing", IconMotion.POP, { viewport.fitted = false })
                        LucideButton(Lucide.Plus, "Add an item", IconMotion.TURN_QUARTER, { vm.showLibrary(true) })
                        Box {
                            var photoMenu by remember { mutableStateOf(false) }
                            LucideButton(Lucide.Camera, "Add photo", IconMotion.POP, { photoMenu = true })
                            DropdownMenu(photoMenu, onDismissRequest = { photoMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Take photo") }, leadingIcon = { Icon(Icons.Default.PhotoCamera, null) },
                                    onClick = {
                                        photoMenu = false
                                        val target = vm.cameraTarget()
                                        if (target != null) try {
                                            takePhoto.launch(target)
                                        } catch (e: android.content.ActivityNotFoundException) {
                                            scope.launch { snackbar.showSnackbar("No camera app found. Choose a photo from the gallery instead.") }
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Choose from gallery") }, leadingIcon = { Icon(Icons.Default.PhotoLibrary, null) },
                                    onClick = { photoMenu = false; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                )
                            }
                        }
                    } }
                    Column(Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth()) {
                        ModeActions(ui, vm, onTypeAngle = { showAngle = true })
                        ModeRail(ui.mode, vm::setMode)
                    }
                }
            }
            // top, under the chips: never over the mode rail or the sheet buttons in the thumb zone
            SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).padding(top = 64.dp))
        }
    }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars)
                .background(BottomSheetDefaults.ContainerColor),
        )
    }

    ui.keypadForSlot?.let { id ->
        KeypadDialog(
            slot = session.slot(id),
            title = session.slot(id)?.let(session::nameOf),
            onDismiss = vm::closeKeypad,
            onSubmit = { input, unit, kind, label, source -> vm.submitManual(id, input, unit, kind, label, source) },
        )
    }
    ui.photoOpen?.let { id ->
        val p = session.photos.firstOrNull { it.id == id }
        val dir = vm.photoDir()
        // decoded off the main thread: a 2048 px JPEG stalls a frame or more. null = still loading
        var loaded by remember(id, p?.marked) { mutableStateOf<Result<android.graphics.Bitmap?>?>(null) }
        LaunchedEffect(id, p?.marked) {
            loaded = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { if (p != null && dir != null) PhotoFiles.load(java.io.File(dir, p.shownFile)) else null }
            }
        }
        val base = loaded?.getOrNull()
        if (loaded == null && p != null && dir != null) {
            Unit // a few ms: nothing shown rather than a flash of a spinner
        } else if (p == null || dir == null || base == null) {
            LaunchedEffect(id) { vm.closePhoto() }
        } else {
            val numbers = remember(session) { session.slotNumbers() }
            fun name(slotId: String) = session.slot(slotId)?.let { s -> session.nameOf(s) + (numbers[s.id]?.let { " ($it)" } ?: "") }
            PhotoEditor(
                photo = p, number = session.photos.indexOf(p) + 1, base = base,
                loadOriginal = { PhotoFiles.load(java.io.File(dir, p.file)) },
                linkedName = p.slotId?.let(::name),
                selected = session.activeSlotId?.let { a -> name(a)?.let { a to it } },
                onSave = { note, slotId, marked, back -> vm.savePhoto(p.id, note, slotId, marked, back) },
                onDelete = { vm.deletePhoto(p.id) },
                onClose = vm::closePhoto,
            )
        }
    }
    if (ui.showLibrary) ItemLibrarySheet(ui.decimalComma, onPick = vm::addItem, onDismiss = { vm.showLibrary(false) })
    ui.itemOpen?.let { id ->
        val item = session.items.firstOrNull { it.id == id }
        if (item == null) LaunchedEffect(id) { vm.openItem(null) }
        else ItemEditorSheet(
            item, session, ui.decimalComma,
            onSave = { l, w, d, r -> vm.updateItem(id, l, w, d, r) },
            onStyle = { c, ps, sp, g -> vm.styleItem(id, c, ps, sp, g) },
            onBuild = { t, h, fh, fs, sn -> vm.buildItem(id, t, h, fh, fs, sn) },
            onMeasure = vm::measureItem, onDuplicate = { vm.duplicateItem(id) }, onDelete = { vm.removeItem(id) },
            onDismiss = { vm.openItem(null) },
        )
    }
    styleArea?.let { id ->
        session.slot(id)?.let { a ->
            AreaStyleDialog(a.label ?: "", a.color, autoAreaColor(a.id), onSave = { n, c -> vm.styleSlot(id, n, c) }, onDismiss = { styleArea = null })
        }
    }
    if (showAngle) AngleDialog(ui.angleLockDeg, ui.decimalComma, onSet = vm::setAngleLock, onDismiss = { showAngle = false })
    if (showSite) SiteLocationDialog(session.site, onSet = vm::setSite, onDismiss = { showSite = false })
    if (showNorth) NorthDialog(session, ui.northUp, ui.decimalComma, onSave = { b, up -> vm.setNorth(b, up); showNorth = false },
        onNorthUp = vm::setNorthUp, onClear = { vm.clearNorth(); showNorth = false }, onDismiss = { showNorth = false })

    if (showLayers) ui.render?.let { r ->
        ModalBottomSheet(onDismissRequest = { showLayers = false }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("Layers", style = MaterialTheme.typography.titleMedium)
                LayersList(r.layerNames, session, ui.hiddenLayers, vm::toggleLayer, vm::renameObject, vm::restack,
                    onShowInList = { id -> showLayers = false; vm.select(id); scope.launch { sheet.bottomSheetState.expand() } })
                if (ui.unsupported.isNotEmpty()) Text("Not displayed: " + ui.unsupported.entries.joinToString { "${it.key} ×${it.value}" }, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun OverflowMenu(vm: PlanViewModel, ui: PlanUiState, onOpen: () -> Unit, onNorth: () -> Unit, onSite: () -> Unit, onSettings: () -> Unit, show3d: Boolean, on3d: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    LucideButton(Lucide.EllipsisVertical, "More", IconMotion.NUDGE_UP, { open = true })
    // grouped: plan file, measuring, this plan's place; app-wide view and tolerance settings live in Settings
    DropdownMenu(open, onDismissRequest = { open = false }) {
        DropdownMenuItem(text = { Text("Open DXF…") }, leadingIcon = { Icon(Lucide.FolderOpen, null) }, onClick = { open = false; onOpen() })
        DropdownMenuItem(text = { Text("New sketch") }, leadingIcon = { Icon(Lucide.PencilRuler, null) }, onClick = { open = false; vm.newSketch() })
        DropdownMenuItem(text = { Text("Export DXF, PDF and CSV") }, leadingIcon = { Icon(Icons.Default.IosShare, null) }, onClick = { open = false; vm.export() }, enabled = ui.render != null)
        DropdownMenuItem(text = { Text("Start over on this plan") }, leadingIcon = { Icon(Icons.Default.RestartAlt, null) }, onClick = { open = false; vm.startOver() }, enabled = ui.render != null)
        HorizontalDivider()
        DropdownMenuItem(text = { Text("Measure everything left") }, leadingIcon = { Icon(Lucide.Ruler, null) }, onClick = { open = false; vm.startQueueUnmeasured() }, enabled = ui.render != null)
        DropdownMenuItem(text = { Text("Type a value…") }, leadingIcon = { Icon(Icons.Default.Dialpad, null) }, onClick = { open = false; vm.openKeypad(null) })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("North and compass…") },
            leadingIcon = { Icon(Lucide.Compass, null) }, onClick = { open = false; onNorth() }, enabled = ui.render != null,
        )
        DropdownMenuItem(
            text = { Text("Site location (GPS)…") },
            leadingIcon = { Icon(Icons.Outlined.Place, null) }, onClick = { open = false; onSite() }, enabled = ui.render != null,
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(if (show3d) "2D plan" else "3D view") }, leadingIcon = { Icon(if (show3d) Lucide.Map else Icons.Default.ViewInAr, null) },
            onClick = { open = false; on3d() }, enabled = ui.render != null,
        )
        DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Outlined.Settings, null) }, onClick = { open = false; onSettings() })
    }
}

@Composable
private fun EmptyState(error: String?, onSample: () -> Unit, onSketch: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Start a plan", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Open a DXF to check it with your laser meter, or sketch the site where you stand and refine it as you measure.",
            style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onOpen, modifier = Modifier.height(56.dp).fillMaxWidth()) { Icon(Lucide.FolderOpen, null); Spacer(Modifier.size(8.dp)); Text("Open DXF") }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onSketch, modifier = Modifier.height(56.dp).fillMaxWidth()) { Icon(Lucide.PencilRuler, null); Spacer(Modifier.size(8.dp)); Text("Start a sketch") }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onSample) { Text("Try a sample plan with the demo meter") }
    }
}

@Composable
private fun DeviceChip(state: ConnectionState, edge: dev.btcad.measure.device.MeterEdge?, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val (dot, text) = when (state) {
        is ConnectionState.Ready -> palette.ok to (state.name + (state.batteryPercent?.let { "  $it%" } ?: "") +
            when (edge) { dev.btcad.measure.device.MeterEdge.REAR -> " · rear edge"; dev.btcad.measure.device.MeterEdge.FRONT -> " · front edge"; null -> "" })
        is ConnectionState.Connecting -> palette.warn to "Connecting…"
        ConnectionState.Scanning -> palette.warn to "Scanning…"
        is ConnectionState.Error -> palette.conflict to state.message
        ConnectionState.Disconnected -> palette.unmeasured to "No meter"
    }
    // the one way to the laser meter screen (the top bar no longer repeats it)
    Surface(
        onClick = onClick, modifier = modifier.semantics { contentDescription = "Laser meter: $text" }, shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, shadowElevation = 2.dp,
    ) {
        Row(Modifier.defaultMinSize(minHeight = 40.dp).padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Icon(if (state is ConnectionState.Ready) Lucide.BluetoothConnected else Lucide.Bluetooth, null, Modifier.size(20.dp))
                Box(Modifier.size(8.dp).align(Alignment.BottomEnd).background(dot, CircleShape))
            }
            Spacer(Modifier.size(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Same conditions as [ModeActions] shows a button: the scale bar moves up out of their way. */
private fun hasModeActions(ui: PlanUiState): Boolean = when (ui.mode) {
    Mode.POLYGON -> ui.picked.isNotEmpty()
    Mode.AUTO_CONNECT -> ui.picked.size >= 2
    Mode.TWO_POINT -> ui.picked.size == 1 || ui.angleLockDeg != null
    Mode.SELECT -> false
}

/** Buttons that float on the plan: filled like the mode rail, or they vanish on a Blueprint or dark canvas. */
@Composable
private fun CanvasButton(text: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick, modifier = Modifier.height(48.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = cs.surface, contentColor = cs.onSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outline),
        elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
    ) { Text(text) }
}

@Composable
private fun ModeActions(ui: PlanUiState, vm: PlanViewModel, onTypeAngle: () -> Unit) {
    val n = ui.picked.size
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        when (ui.mode) {
            Mode.POLYGON -> {
                if (n > 0) CanvasButton("Clear", vm::clearPicked)
                if (n >= 3) Button(onClick = vm::closePolygon, modifier = Modifier.height(48.dp)) { Text("Close polygon ($n)") }
            }
            Mode.AUTO_CONNECT -> if (n >= 2) {
                CanvasButton("Chain") { vm.autoConnect(AutoConnectMode.CHAIN) }
                CanvasButton("Loop") { vm.autoConnect(AutoConnectMode.LOOP) }
                CanvasButton("All") { vm.autoConnect(AutoConnectMode.ALL_PAIRS) }
                CanvasButton("Tree") { vm.autoConnect(AutoConnectMode.SPANNING_TREE) }
            }
            Mode.TWO_POINT -> {
                // F-42: lock the direction of the line, then the laser distance places its far end
                val locked = ui.angleLockDeg
                val live = ui.preview?.takeIf { it.length > 0.01 }?.let { dev.btcad.geometry.bearingDeg(it.start, it.end) }
                if (n == 1 || locked != null) {
                    var lockTrigger by remember { mutableIntStateOf(0) }
                    val deg = locked ?: live
                    val text = deg?.let { " %.1f°".format(it).let { s -> if (ui.decimalComma) s.replace('.', ',') else s.replace(',', '.') } } ?: " angle"
                    androidx.compose.material3.FilterChip(
                        selected = locked != null, onClick = { lockTrigger++; if (locked == null && live == null) onTypeAngle() else vm.toggleAngleLock() },
                        label = { Text(if (locked != null) "Locked$text" else "Lock$text") },
                        leadingIcon = { AnimatedIcon(if (locked != null) Lucide.Lock else Lucide.LockOpen, null, IconMotion.WIGGLE, lockTrigger, size = 18.dp) },
                        modifier = Modifier.height(48.dp),
                        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface, labelColor = MaterialTheme.colorScheme.onSurface,
                            iconColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        elevation = androidx.compose.material3.FilterChipDefaults.filterChipElevation(elevation = 3.dp),
                    )
                }
                if (n == 1) CanvasButton("Cancel", vm::clearPicked)
            }
            Mode.SELECT -> {}
        }
    }
}

/** DESIGN §6: mode rail at the very bottom, one-handed reach. Direction A: a segmented bar in the chrome colour. */
@Composable
private fun ModeRail(mode: Mode, onMode: (Mode) -> Unit) {
    val labels = mapOf(Mode.SELECT to "Select", Mode.TWO_POINT to "2-Point", Mode.POLYGON to "Area", Mode.AUTO_CONNECT to "Connect")
    val icons = mapOf(Mode.SELECT to Lucide.MousePointer2, Mode.TWO_POINT to Lucide.Ruler, Mode.POLYGON to Lucide.Pentagon, Mode.AUTO_CONNECT to Lucide.Waypoints)
    var picks by remember { mutableIntStateOf(0) }
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(14.dp), color = cs.surface, shadowElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Mode.entries.forEach { m ->
                val on = mode == m
                Column(
                    Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) cs.secondaryContainer else Color.Transparent)
                        .selectable(on, role = androidx.compose.ui.semantics.Role.Tab, onClick = { if (!on) picks++; onMode(m) }),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    val tint = if (on) cs.onSecondaryContainer else cs.onSurfaceVariant
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides tint) {
                        AnimatedIcon(icons.getValue(m), null, IconMotion.POP, if (on) picks else 0, size = 18.dp)
                    }
                    Text(labels.getValue(m), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = tint)
                }
            }
        }
    }
}

/**
 * DXF layers plus every surface (area) and item as its own layer: search, show or hide, rename.
 * Hiding is for the screen only, like DXF layers; exports keep everything.
 */
@Composable
private fun LayersList(
    dxfLayers: List<String>, session: dev.btcad.measure.SessionState, hidden: Set<String>,
    onToggle: (String) -> Unit, onRename: (String, String) -> Unit, onRestack: (String, Boolean, Boolean) -> Unit,
    /** A line row's list button: selects it and slides the measuring list up (values live there, not here). */
    onShowInList: (String) -> Unit = {},
) {
    // drag and drop: the row follows the finger and swaps with a neighbour once past half its height
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableStateOf(0f) }
    var swapped by remember { mutableStateOf(false) }
    val heights = remember { mutableMapOf<String, Int>() }
    val tops = remember { mutableMapOf<String, Float>() } // row top in the window, before the drag offset
    var startFinger by remember { mutableStateOf(0f) }
    var startTop by remember { mutableStateOf(0f) }
    var pendingTop by remember { mutableStateOf<Float?>(null) } // swapped, waiting for the list to re-lay out
    var query by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun match(name: String) = query.isBlank() || name.contains(query.trim(), ignoreCase = true)
    androidx.compose.material3.OutlinedTextField(
        query, { query = it }, placeholder = { Text("Search layers") }, singleLine = true,
        leadingIcon = { Icon(Lucide.Search, null) }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
    @Composable
    fun LayerRow(key: String, name: String, sub: String?, id: String?, isTop: Boolean = true, isBottom: Boolean = true, above: String? = null, below: String? = null, reorder: Boolean = true, inList: Boolean = false) {
        val shown = key !in hidden
        val lifted = id != null && id == dragging
        val aboveNow by androidx.compose.runtime.rememberUpdatedState(above)
        val belowNow by androidx.compose.runtime.rememberUpdatedState(below)
        var handle by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                .onGloballyPositioned { if (id != null) { heights[id] = it.size.height; tops[id] = it.positionInWindow().y } }
                .zIndex(if (lifted) 1f else 0f)
                .graphicsLayer { if (lifted) { translationY = dragY; shadowElevation = 8f } }
                .background(if (lifted) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
        ) {
            IconButton(onClick = { onToggle(key) }) {
                Icon(if (shown) Lucide.Eye else Lucide.EyeOff, if (shown) "Hide $name" else "Show $name",
                    tint = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
            }
            Column(Modifier.weight(1f)) {
                Text(name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
                sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (id != null) {
                IconButton(onClick = { renaming = id to name }) { Icon(Lucide.Pencil, "Rename $name") }
                // grip: drag up = drawn on top. TalkBack gets move up/down actions instead of the drag.
                if (reorder) Box(
                    Modifier.size(48.dp)
                        .semantics {
                            contentDescription = "Reorder $name"
                            customActions = listOfNotNull(
                                if (!isTop) CustomAccessibilityAction("Move up") { onRestack(id, true, true); true } else null,
                                if (!isBottom) CustomAccessibilityAction("Move down") { onRestack(id, false, true); true } else null,
                            )
                        }
                        .onGloballyPositioned { handle = it }
                        .pointerInput(id) {
                            // finger in window pixels, so the row moving under it doesn't skew the distance
                            fun windowY(local: Offset) = handle?.localToWindow(local)?.y ?: 0f
                            detectDragGestures(
                                onDragStart = { at -> dragging = id; dragY = 0f; swapped = false; pendingTop = null; startFinger = windowY(at); startTop = tops[id] ?: 0f },
                                onDragEnd = { dragging = null; dragY = 0f },
                                onDragCancel = { dragging = null; dragY = 0f },
                            ) { change, _ ->
                                change.consume()
                                val top = tops[id] ?: return@detectDragGestures
                                if (pendingTop != null && top != pendingTop) pendingTop = null
                                dragY = startTop + (windowY(change.position) - startFinger) - top
                                if (pendingTop != null) return@detectDragGestures
                                val up = dragY < 0
                                val next = (if (up) aboveNow else belowNow)?.let { heights[it] } ?: return@detectDragGestures
                                if (kotlin.math.abs(dragY) > next / 2f) { onRestack(id, up, !swapped); swapped = true; pendingTop = top }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.GripVertical, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                else if (inList) IconButton(onClick = { onShowInList(id) }) { Icon(Icons.AutoMirrored.Filled.List, "Show $name in the measuring list") }
                else Spacer(Modifier.size(48.dp)) // keeps every pencil in one column
            }
        }
    }
    val areas = session.slots.filter { it.kind == dev.btcad.measure.SlotKind.POLYGON }
    val areaRows = areas.mapIndexed { i, a -> a to (a.label ?: "Area ${i + 1}") }.reversed().filter { match(it.second) }
    if (areaRows.isNotEmpty()) {
        Text("Surfaces", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        areaRows.forEachIndexed { k, (a, n) ->
            androidx.compose.runtime.key(a.id) {
                LayerRow(objectLayer(a.id), n, a.drawnArea?.let { dev.btcad.measure.Format.area(it, true) }, a.id, a.id == areas.last().id, a.id == areas.first().id,
                    areaRows.getOrNull(k - 1)?.first?.id, areaRows.getOrNull(k + 1)?.first?.id)
            }
        }
    }
    // lines: distances and area sides/diagonals; item size lines stay with their item (F-48)
    val itemSlots = session.items.flatMap { listOfNotNull(it.widthSlot, it.depthSlot) }.toSet()
    val lines = session.slots.filter { it.kind != dev.btcad.measure.SlotKind.POLYGON && it.points.size >= 2 && it.id !in itemSlots }
    // same names as the measuring list; lengths and status live there (F-12), Layers is display only
    val lineRows = lines.map { l -> l to session.nameOf(l) }.filter { match(it.second) }
    if (lineRows.isNotEmpty()) {
        Text("Lines", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        lineRows.forEach { (l, n) ->
            androidx.compose.runtime.key(l.id) { LayerRow(objectLayer(l.id), n, null, l.id, reorder = false, inList = true) }
        }
    }
    val itemRows = session.items.reversed().filter { match(it.label) }
    if (itemRows.isNotEmpty()) {
        // shortcut: items always draw above surfaces; order only within each group, add a shared z-order if a surface must cover an item
        Text("Items", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        itemRows.forEachIndexed { k, i ->
            androidx.compose.runtime.key(i.id) {
                LayerRow(objectLayer(i.id), i.label, dev.btcad.measure.OutdoorAssets.byId(i.asset)?.name?.takeIf { it != i.label }, i.id, i.id == session.items.last().id, i.id == session.items.first().id,
                    itemRows.getOrNull(k - 1)?.id, itemRows.getOrNull(k + 1)?.id)
            }
        }
    }
    val dxf = dxfLayers.filter(::match)
    if (dxf.isNotEmpty()) {
        Text("Drawing layers", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        dxf.forEach { LayerRow(it, it, null, null) }
    }
    if (areaRows.isEmpty() && lineRows.isEmpty() && itemRows.isEmpty() && dxf.isEmpty()) Text("No layer matches “${query.trim()}”", modifier = Modifier.padding(vertical = 12.dp))
    renaming?.let { (id, old) ->
        // old name selected and focused: typing replaces it
        var text by remember(id) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(old, androidx.compose.ui.text.TextRange(0, old.length))) }
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(id) { focus.requestFocus() }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename layer") },
            text = { androidx.compose.material3.OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.focusRequester(focus)) },
            confirmButton = { TextButton(onClick = { onRename(id, text.text); renaming = null }, enabled = text.text.isNotBlank()) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
}

/**
 * North from a compass (F-50). The user holds the compass along the selected wall, from its first point
 * to its second, and types the reading; with nothing selected the reading is for the top of the plan.
 */
@Composable
private fun NorthDialog(
    session: dev.btcad.measure.SessionState, northUp: Boolean, comma: Boolean,
    onSave: (Double, Boolean) -> Unit, onNorthUp: (Boolean) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit,
) {
    val line = session.activeSlot?.takeIf { it.kind != dev.btcad.measure.SlotKind.POLYGON && it.points.size >= 2 }
    val current = session.northDeg?.let { n -> line?.let { dev.btcad.measure.bearingOf(n, it.points[0], it.points[1]) } ?: dev.btcad.measure.bearingOf(n, dev.btcad.geometry.Vec2(0.0, 0.0), dev.btcad.geometry.Vec2(0.0, 1.0)) }
    fun fmt(d: Double) = "%.1f".format(java.util.Locale.ROOT, d).let { if (comma) it.replace('.', ',') else it }
    var text by remember { mutableStateOf(current?.let(::fmt) ?: "") }
    var up by remember { mutableStateOf(northUp || session.northDeg == null) }
    val bearing = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..360.0 }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Lucide.Compass, null) },
        title = { Text("North and compass") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (line != null) "Hold the compass along ${line.label ?: "the selected line"}, from end 1 towards end 2 (numbered on the plan), and type the reading."
                    else "Select a wall first to use it as the reference. Without one, type the reading towards the top of the plan.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                androidx.compose.material3.OutlinedTextField(
                    text, { text = it }, label = { Text("Compass reading") }, suffix = { Text("°") }, singleLine = true,
                    isError = text.isNotBlank() && bearing == null,
                    supportingText = { if (text.isNotBlank() && bearing == null) Text("Type a value from 0 to 360") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                // no compass at hand: read the phone's own (F-51)
                var phone by remember { mutableStateOf(false) }
                if (!phone) TextButton(onClick = { phone = true }) { Icon(Lucide.Smartphone, null); Spacer(Modifier.width(8.dp)); Text("Use the phone as a compass") }
                else PhoneCompass(
                    if (line != null) "Lay the phone flat on the wall, top edge pointing from end 1 to end 2."
                    else "Lay the phone flat, top edge pointing to where the top of the plan is on site.",
                ) { b -> text = fmt(b); phone = false }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .clickable { up = !up; if (session.northDeg != null && bearing == null) onNorthUp(up) }) {
                    Checkbox(checked = up, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Turn the plan so north is up")
                }
                // kept out of the button row: three buttons wrapped onto two lines
                if (session.northDeg != null) TextButton(onClick = onClear, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove north from this plan") }
            }
        },
        confirmButton = { TextButton(onClick = { bearing?.let { onSave(it, up) } }, enabled = bearing != null) { Text("Set north") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Plan theme picker: three named choices, since Paper and Sunlight look alike on an empty sketch. */
@Composable
private fun ThemeMenu(theme: PlanTheme, onPick: (PlanTheme) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun icon(t: PlanTheme) = when (t) { PlanTheme.PAPER -> Lucide.PencilRuler; PlanTheme.SUN -> Lucide.Contrast; PlanTheme.NIGHT -> Lucide.Moon }
    fun name(t: PlanTheme) = when (t) { PlanTheme.PAPER -> "Blueprint"; PlanTheme.SUN -> "Sunlight, high contrast"; PlanTheme.NIGHT -> "Night" }
    Box {
        LucideButton(icon(theme), "Theme: ${name(theme)}", IconMotion.SPIN, { open = true })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            PlanTheme.entries.forEach { t ->
                DropdownMenuItem(
                    text = { Text(name(t)) },
                    leadingIcon = { Icon(icon(t), null) },
                    trailingIcon = { androidx.compose.material3.RadioButton(selected = t == theme, onClick = null) },
                    onClick = { open = false; onPick(t) },
                )
            }
        }
    }
}

internal fun mm(metres: Double, comma: Boolean): String =
    java.math.BigDecimal(metres * 1000).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().let { if (comma) it.replace('.', ',') else it }

/** Tolerance in millimetres the user types (F-37); 0.5–1000 mm. */
@Composable
internal fun CustomToleranceDialog(current: Tolerance, comma: Boolean, onSet: (Tolerance) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(mm(current.metres, comma)) }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.5..1000.0 }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom tolerance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("A reading that differs from the drawing by more than this is marked WARN; more than 3 times this is a CONFLICT.")
                androidx.compose.material3.OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text("Tolerance") }, suffix = { Text("mm") },
                    isError = value == null,
                    supportingText = { if (value == null) Text("Enter 0,5 to 1000 mm") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                )
            }
        },
        confirmButton = { TextButton(onClick = { value?.let { onSet(Tolerance.custom(it / 1000)) } }, enabled = value != null) { Text("Use ±${text} mm") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Long-press menu at the finger (F-54): the common edits without opening sheets. */
@Composable
private fun ContextMenu(ui: PlanUiState, session: dev.btcad.measure.SessionState, vm: PlanViewModel, onStyleArea: (String) -> Unit, onDeleted: (String) -> Unit) {
    val t = ui.context ?: return
    val (x, y) = ui.contextAt ?: return
    val density = androidx.compose.ui.platform.LocalDensity.current
    val title = when (t) {
        is ContextTarget.Item -> session.items.firstOrNull { it.id == t.id }?.label ?: "Item"
        is ContextTarget.Area -> session.slot(t.id)?.let(session::nameOf) ?: "Area"
        is ContextTarget.Line -> session.slot(t.id)?.let(session::nameOf) ?: "Line"
        is ContextTarget.Point -> "Point of " + (session.slot(t.slotId)?.let(session::nameOf) ?: "line")
    }
    val dxf = t is ContextTarget.Line && session.slot(t.id)?.origin == dev.btcad.measure.SlotOrigin.DXF_DIMENSION
    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) }) {
        DropdownMenu(true, onDismissRequest = vm::closeContext, offset = with(density) { androidx.compose.ui.unit.DpOffset(0.dp, 8.dp) }) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            HorizontalDivider()
            when (t) {
                is ContextTarget.Item -> {
                    DropdownMenuItem(text = { Text("Edit…") }, leadingIcon = { Icon(Lucide.Pencil, null) }, onClick = { vm.closeContext(); vm.openItem(t.id) })
                    DropdownMenuItem(text = { Text("Duplicate") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }, onClick = { vm.closeContext(); vm.duplicateItem(t.id) })
                    DropdownMenuItem(text = { Text("Move…") }, leadingIcon = { Icon(Icons.Default.OpenWith, null) }, onClick = { vm.startMove(t) })
                }
                is ContextTarget.Point -> DropdownMenuItem(text = { Text("Move…") }, leadingIcon = { Icon(Icons.Default.OpenWith, null) }, onClick = { vm.startMove(t) })
                is ContextTarget.Area -> {
                    DropdownMenuItem(text = { Text("Name and colour…") }, leadingIcon = { Icon(Lucide.Pencil, null) }, onClick = { vm.closeContext(); onStyleArea(t.id) })
                    DropdownMenuItem(text = { Text("Measure it") }, leadingIcon = { Icon(Lucide.Ruler, null) }, onClick = { vm.closeContext(); vm.select(t.id) })
                }
                is ContextTarget.Line -> DropdownMenuItem(text = { Text("Measure it") }, leadingIcon = { Icon(Lucide.Ruler, null) }, onClick = { vm.closeContext(); vm.select(t.id) })
            }
            if (!dxf) DropdownMenuItem(
                text = { Text(when (t) { is ContextTarget.Item -> "Delete item"; is ContextTarget.Area -> "Delete area"; is ContextTarget.Point -> if (session.slot(t.slotId)?.kind == dev.btcad.measure.SlotKind.POLYGON) "Delete area" else "Delete line"; else -> "Delete line" }, color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { vm.deleteTarget(t); onDeleted(title) },
            )
        }
    }
}
