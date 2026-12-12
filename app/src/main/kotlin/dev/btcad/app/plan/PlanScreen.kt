package dev.btcad.app.plan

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
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.BottomSheetScaffold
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
import dev.btcad.app.ui.LocalPalette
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
private val SheetPeek = 176.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(vm: PlanViewModel, onOpenDevice: () -> Unit) {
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
                    scope.launch { snackbar.showSnackbar(e.text) }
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
        sheetPeekHeight = if (ui.render != null) SheetPeek + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp,
        // thinner handle than M3's 22 dp padding: the plan gets the height
        sheetDragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp, 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(ui.fileName ?: "BT Floorplan", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    LucideButton(Lucide.Undo2, "Undo", IconMotion.TWIST_BACK, vm::undo)
                    LucideButton(
                        if (ui.theme == PlanTheme.entries.last()) Lucide.Moon else Lucide.Sun, "Theme: ${ui.theme.name.lowercase()}", IconMotion.SPIN,
                        { vm.setTheme(PlanTheme.entries[(ui.theme.ordinal + 1) % PlanTheme.entries.size]) },
                    )
                    LucideButton(Lucide.Layers, "Layers", IconMotion.NUDGE_UP, { showLayers = true }, enabled = ui.render != null)
                    LucideButton(if (device is ConnectionState.Ready) Lucide.BluetoothConnected else Lucide.Bluetooth, "Device", IconMotion.WIGGLE, onOpenDevice)
                    OverflowMenu(vm, ui, onOpen = { openDoc.launch(arrayOf("*/*")) }, onNorth = { showNorth = true })
                },
            )
        },
        sheetContent = {
            MeasureSheetContent(
                session, ui.decimalComma,
                modifier = Modifier.weight(1f, fill = false),
                photoDir = vm.photoDir(), onOpenPhoto = vm::openPhoto,
                onSelect = vm::select, onKeypad = vm::openKeypad, onTrigger = { vm.trigger() }, onSkip = vm::skip,
                onResolve = vm::resolve, onAssignInbox = vm::assignInbox,
                onMeasureArea = vm::measureArea, toleranceMetres = ui.tolerance.metres, onStyleArea = { styleArea = it },
                lastLanded = ui.landed?.first?.let(session::slot),
            )
            Spacer(Modifier.navigationBarsPadding().height(16.dp))
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(LocalPalette.current.background)) {
            val render = ui.render
            when {
                ui.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                render == null -> EmptyState(ui.error, onSample = vm::openSample, onSketch = vm::newSketch) { openDoc.launch(arrayOf("*/*")) }
                else -> {
                    val viewport = vm.viewport
                    PlanCanvas(
                        render, session, ui, viewport,
                        onTap = vm::onTap, onDragStart = vm::onDragStart, onDragMove = vm::onDragMove, onDragEnd = vm::onDragEnd, onDragCancel = vm::onDragCancel,
                        coveredTop = 72.dp, coveredBottom = 88.dp, // chips; mode rail (the sheet is outside this area)
                    )
                    DeviceChip(device, Modifier.align(Alignment.TopStart).padding(12.dp), onClick = onOpenDevice)
                    // one floating pill for the map tools (like Planner 5D's right rail), not a stack of FABs
                    androidx.compose.material3.Surface(
                        Modifier.align(Alignment.TopEnd).padding(12.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                        tonalElevation = 3.dp, shadowElevation = 3.dp,
                    ) { Column(Modifier.padding(vertical = 4.dp)) {
                        LucideButton(Lucide.Scan, "Fit drawing", IconMotion.POP, { viewport.fitted = false })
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
            onDismiss = vm::closeKeypad,
            onSubmit = { input, unit, kind, label, source -> vm.submitManual(id, input, unit, kind, label, source) },
        )
    }
    ui.photoOpen?.let { id ->
        val p = session.photos.firstOrNull { it.id == id }
        val dir = vm.photoDir()
        val base = remember(id, p?.marked) { if (p != null && dir != null) PhotoFiles.load(java.io.File(dir, p.shownFile)) else null }
        if (p == null || dir == null || base == null) {
            LaunchedEffect(id) { vm.closePhoto() }
        } else {
            val numbers = remember(session) { session.slotNumbers() }
            fun name(slotId: String) = session.slot(slotId)?.let { s -> displayName(s) + (numbers[s.id]?.let { " ($it)" } ?: "") }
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
    if (showNorth) NorthDialog(session, ui.northUp, ui.decimalComma, onSave = { b, up -> vm.setNorth(b, up); showNorth = false },
        onNorthUp = vm::setNorthUp, onClear = { vm.clearNorth(); showNorth = false }, onDismiss = { showNorth = false })

    if (showLayers) ui.render?.let { r ->
        ModalBottomSheet(onDismissRequest = { showLayers = false }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("Layers", style = MaterialTheme.typography.titleMedium)
                LayersList(r.layerNames, session, ui.hiddenLayers, vm::toggleLayer, vm::renameObject, vm::restack)
                if (ui.unsupported.isNotEmpty()) Text("Not displayed: " + ui.unsupported.entries.joinToString { "${it.key} ×${it.value}" }, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun OverflowMenu(vm: PlanViewModel, ui: PlanUiState, onOpen: () -> Unit, onNorth: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    LucideButton(Lucide.EllipsisVertical, "More", IconMotion.NUDGE_UP, { open = true })
    // grouped: plan file, measuring, view, settings; radios and checkboxes show state instead of typed symbols
    DropdownMenu(open, onDismissRequest = { open = false }) {
        DropdownMenuItem(text = { Text("Open DXF…") }, leadingIcon = { Icon(Lucide.FolderOpen, null) }, onClick = { open = false; onOpen() })
        DropdownMenuItem(text = { Text("New sketch") }, leadingIcon = { Icon(Lucide.PencilRuler, null) }, onClick = { open = false; vm.newSketch() })
        DropdownMenuItem(text = { Text("Export DXF, PDF and CSV") }, onClick = { open = false; vm.export() }, enabled = ui.render != null)
        DropdownMenuItem(text = { Text("Start over on this plan") }, onClick = { open = false; vm.startOver() }, enabled = ui.render != null)
        HorizontalDivider()
        DropdownMenuItem(text = { Text("Measure everything left") }, onClick = { open = false; vm.startQueueUnmeasured() }, enabled = ui.render != null)
        DropdownMenuItem(text = { Text("Type a value, e.g. wall thickness") }, onClick = { open = false; vm.openKeypad(null) })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Grid: " + when (ui.effectiveGrid) { GridStyle.OFF -> "off"; GridStyle.DOTS -> "dots"; GridStyle.LINES -> "lines" }) },
            leadingIcon = { Icon(Lucide.Grid3x3, null) }, onClick = { vm.cycleGrid() }, enabled = ui.render != null,
        )
        DropdownMenuItem(
            text = { Text("Snap to grid") },
            leadingIcon = { androidx.compose.material3.Checkbox(checked = ui.snapToGrid, onCheckedChange = null) },
            onClick = { vm.toggleSnapToGrid() }, enabled = ui.render != null,
        )
        DropdownMenuItem(
            text = { Text("North and compass…") },
            leadingIcon = { Icon(Lucide.Compass, null) }, onClick = { open = false; onNorth() }, enabled = ui.render != null,
        )
        HorizontalDivider()
        Tolerance.entries.forEach { t ->
            DropdownMenuItem(
                text = { Text("Tolerance ${t.name.lowercase()} ±${(t.metres * 1000).toInt()} mm") },
                leadingIcon = { androidx.compose.material3.RadioButton(selected = ui.tolerance == t, onClick = null) },
                onClick = { vm.setTolerance(t) },
            )
        }
        DropdownMenuItem(text = { Text(if (ui.decimalComma) "Decimal comma: 1,575" else "Decimal dot: 1.575") }, onClick = vm::toggleDecimalComma)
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
private fun DeviceChip(state: ConnectionState, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val (dot, text) = when (state) {
        is ConnectionState.Ready -> palette.ok to (state.name + (state.batteryPercent?.let { "  $it%" } ?: ""))
        is ConnectionState.Connecting -> palette.warn to "Connecting…"
        ConnectionState.Scanning -> palette.warn to "Scanning…"
        is ConnectionState.Error -> palette.conflict to state.message
        ConnectionState.Disconnected -> palette.unmeasured to "No meter"
    }
    Surface(onClick = onClick, modifier = modifier, shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 2.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(dot, CircleShape))
            Spacer(Modifier.size(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ModeActions(ui: PlanUiState, vm: PlanViewModel, onTypeAngle: () -> Unit) {
    val n = ui.picked.size
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        when (ui.mode) {
            Mode.POLYGON -> {
                if (n > 0) OutlinedButton(onClick = vm::clearPicked) { Text("Clear") }
                if (n >= 3) Button(onClick = vm::closePolygon) { Text("Close polygon ($n)") }
            }
            Mode.AUTO_CONNECT -> if (n >= 2) {
                OutlinedButton(onClick = { vm.autoConnect(AutoConnectMode.CHAIN) }) { Text("Chain") }
                OutlinedButton(onClick = { vm.autoConnect(AutoConnectMode.LOOP) }) { Text("Loop") }
                OutlinedButton(onClick = { vm.autoConnect(AutoConnectMode.ALL_PAIRS) }) { Text("All") }
                OutlinedButton(onClick = { vm.autoConnect(AutoConnectMode.SPANNING_TREE) }) { Text("Tree") }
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
                    )
                }
                if (n == 1) OutlinedButton(onClick = vm::clearPicked, modifier = Modifier.height(48.dp)) { Text("Cancel") }
            }
            Mode.SELECT -> {}
        }
    }
}

/** DESIGN §6: mode rail at the very bottom, one-handed reach. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeRail(mode: Mode, onMode: (Mode) -> Unit) {
    val labels = mapOf(Mode.SELECT to "Select", Mode.TWO_POINT to "2-Point", Mode.POLYGON to "Area", Mode.AUTO_CONNECT to "Connect")
    val icons = mapOf(Mode.SELECT to Lucide.MousePointer2, Mode.TWO_POINT to Lucide.Ruler, Mode.POLYGON to Lucide.Pentagon, Mode.AUTO_CONNECT to Lucide.Waypoints)
    var picks by remember { mutableIntStateOf(0) }
    Surface(shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(4.dp)) {
            Mode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = mode == m, onClick = { if (mode != m) picks++; onMode(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                    modifier = Modifier.height(52.dp),
                    icon = { AnimatedIcon(icons.getValue(m), null, IconMotion.POP, if (mode == m) picks else 0, size = 18.dp) },
                ) { Text(labels.getValue(m), maxLines = 1, color = if (mode == m) MaterialTheme.colorScheme.onSurface else Color.Unspecified) }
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
    fun LayerRow(key: String, name: String, sub: String?, id: String?, isTop: Boolean = true, isBottom: Boolean = true, above: String? = null, below: String? = null) {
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
                Box(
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
    if (areaRows.isEmpty() && itemRows.isEmpty() && dxf.isEmpty()) Text("No layer matches “${query.trim()}”", modifier = Modifier.padding(vertical = 12.dp))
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    .clickable { up = !up; if (session.northDeg != null && bearing == null) onNorthUp(up) }) {
                    Checkbox(checked = up, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text("Turn the plan so north is up")
                }
            }
        },
        confirmButton = { TextButton(onClick = { bearing?.let { onSave(it, up) } }, enabled = bearing != null) { Text("Set north") } },
        dismissButton = {
            Row {
                if (session.northDeg != null) TextButton(onClick = onClear) { Text("Remove north") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
