package dev.btcad.app.plan

import androidx.compose.foundation.layout.Arrangement
import kotlinx.coroutines.launch
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.btcad.app.ui.AnimatedIcon
import dev.btcad.app.ui.IconMotion
import dev.btcad.app.ui.Lucide
import dev.btcad.measure.Asset
import dev.btcad.measure.AssetGroup
import dev.btcad.measure.Format
import dev.btcad.measure.ManualInput
import dev.btcad.measure.LengthUnit
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.btcad.measure.OutdoorAssets
import dev.btcad.measure.SessionState
import dev.btcad.measure.SketchItem
import dev.btcad.measure.itemSize

/** One colour per kind of thing, so a sketch reads at a glance: buildings slate, plants green, water blue … */
fun itemColor(g: AssetGroup?): Color = when (g) {
    AssetGroup.BUILDING -> Color(0xFF5B6B7F)
    AssetGroup.FENCE -> Color(0xFF6D5A4A)
    AssetGroup.SURFACE -> Color(0xFFA0814F)
    AssetGroup.PLANT -> Color(0xFF2F855A)
    AssetGroup.WATER -> Color(0xFF1E88C8)
    AssetGroup.PLAY -> Color(0xFFE07B1F)
    AssetGroup.OUTDOOR_LIVING -> Color(0xFF8D6E63)
    AssetGroup.DOOR -> Color(0xFF9A6B3F)
    AssetGroup.INTERIOR -> Color(0xFF7B6A9E)
    AssetGroup.SHAPE, null -> Color(0xFF7A7F87)
}

fun assetIcon(id: String): ImageVector = when (id) {
    "rect", "square" -> Lucide.Square
    "circle" -> Lucide.Circle
    "house" -> Lucide.House
    "garage", "double_garage" -> Lucide.Warehouse
    "carport" -> Lucide.CarFront
    "shed" -> Lucide.Box
    "pavilion", "playhouse" -> Lucide.Tent
    "pergola" -> Lucide.Columns3
    "fence_wood", "fence_metal", "fence_mesh" -> Lucide.Fence
    "gate" -> Lucide.DoorOpen
    "wall", "garden_wall" -> Lucide.BrickWall
    "greenhouse" -> Lucide.Flower
    "terrace" -> Lucide.Grid3x3
    "driveway", "parking" -> Lucide.Car
    "path" -> Lucide.Route
    "lawn" -> Lucide.Sprout
    "gravel" -> Lucide.Grip
    "tree" -> Lucide.TreeDeciduous
    "small_tree" -> Lucide.TreePine
    "shrub" -> Lucide.Shrub
    "hedge" -> Lucide.Trees
    "flower_bed" -> Lucide.Flower2
    "vegetable_patch" -> Lucide.Carrot
    "raised_bed" -> Lucide.LayoutGrid
    "pool" -> Lucide.WavesLadder
    "pond" -> Lucide.Droplets
    "hot_tub" -> Lucide.Bath
    "rain_tank" -> Lucide.Cylinder
    "swing" -> Lucide.ToyBrick
    "trampoline" -> Lucide.CircleDot
    "sandbox" -> Lucide.Shovel
    "slide" -> Lucide.TrendingDown
    "table" -> Lucide.UtensilsCrossed
    "bench" -> Lucide.Armchair
    "bbq" -> Lucide.FlameKindling
    "fire_pit" -> Lucide.Flame
    "clothes_dryer" -> Lucide.Shirt
    "compost" -> Lucide.Recycle
    "bins" -> Lucide.Trash
    else -> Lucide.Square
}

private val groupNames = mapOf(
    AssetGroup.SHAPE to "Basic shapes", AssetGroup.BUILDING to "Buildings and rooms", AssetGroup.DOOR to "Doors", AssetGroup.INTERIOR to "Furniture and fittings", AssetGroup.FENCE to "Fences and walls", AssetGroup.SURFACE to "Paths and surfaces",
    AssetGroup.PLANT to "Trees and plants", AssetGroup.WATER to "Water", AssetGroup.PLAY to "Play", AssetGroup.OUTDOOR_LIVING to "Outdoor living",
)

private fun size(a: Asset, comma: Boolean): String {
    fun n(v: Double) = Format.metres(v, comma, decimals = 2).removeSuffix(" m").trimEnd('0').trimEnd(',', '.')
    return if (a.round) "Ø ${n(a.width)} m" else if (a.door != null) "${n(a.width)} m wide" else "${n(a.width)} × ${n(a.depth)} m"
}

/**
 * F-44: the catalogue. Every item drops in at a typical size, in metres, ready to be measured.
 * The search bar stays on top; categories fold, and the next folded one opens as you scroll down to it.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ItemLibrarySheet(decimalComma: Boolean, onPick: (Asset) -> Unit, onDismiss: () -> Unit) {
    val groups = remember { OutdoorAssets.all.groupBy { it.group }.toSortedMap() }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(setOf(groups.firstKey())) }
    var closedByUser by remember { mutableStateOf(emptySet<AssetGroup>()) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val q = query.trim()
    androidx.compose.runtime.LaunchedEffect(q) { list.scrollToItem(0) } // results start at the top, not where browsing left off
    val shown = if (q.isEmpty()) groups else groups.mapValues { (g, a) ->
        if (groupNames.getValue(g).contains(q, ignoreCase = true)) a else a.filter { it.name.contains(q, ignoreCase = true) }
    }.filterValues { it.isNotEmpty() }
    // one category per scroll gesture: the first folded header on screen opens when you drag the list up
    val opener = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var used = false
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y < 0 && !used && query.isBlank()) {
                    val next = list.layoutInfo.visibleItemsInfo.mapNotNull { (it.key as? String)?.removePrefix("h:")?.let { k -> AssetGroup.entries.firstOrNull { g -> g.name == k } } }
                        .firstOrNull { it !in open && it !in closedByUser }
                    if (next != null) { open = open + next; used = true }
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity { used = false; return super.onPostFling(consumed, available) }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight().padding(horizontal = 16.dp).navigationBarsPadding().imePadding()) {
            Text("Add an item", style = MaterialTheme.typography.titleLarge)
            Text("Drop it in roughly, then type or measure its size.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // outside the list, so it never scrolls away
            OutlinedTextField(
                query, { query = it }, placeholder = { Text("Search items, e.g. bed, gate, tree") }, singleLine = true,
                leadingIcon = { Icon(dev.btcad.app.ui.Lucide.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(dev.btcad.app.ui.Lucide.X, "Clear search") } },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            if (shown.isEmpty()) Text("No item matches \u201c$q\u201d. Try Basic shapes: a box or circle fits anything.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 16.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).nestedScroll(opener), state = list) {
                shown.forEach { (group, assets) ->
                    val expanded = q.isNotEmpty() || group in open
                    stickyHeader(key = "h:${group.name}") {
                        Surface(
                            onClick = {
                                if (expanded) { open = open - group; closedByUser = closedByUser + group }
                                else {
                                    open = open + group; closedByUser = closedByUser - group
                                    val i = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "h:${group.name}" }?.index
                                    if (i != null) scope.launch { list.animateScrollToItem(i) }
                                }
                            },
                            enabled = q.isEmpty(), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(groupNames.getValue(group), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text("${assets.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (q.isEmpty()) Icon(if (expanded) dev.btcad.app.ui.Lucide.ChevronUp else dev.btcad.app.ui.Lucide.ChevronDown, if (expanded) "Fold" else "Open", Modifier.padding(start = 8.dp).size(20.dp))
                            }
                        }
                    }
                    // even rows that fill the width: 10 → 3,3,2,2 instead of 3,3,3,1
                    if (expanded) balancedRows(assets, 3).forEachIndexed { i, row ->
                        item(key = "r:${group.name}:$i") {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 8.dp).animateItem(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { a -> AssetTile(a, decimalComma, Modifier.weight(1f).fillMaxHeight()) { onPick(a) } }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

/** [items] in rows of at most [max], as even as possible, longer rows first: 8 → 3, 3, 2; 10 → 3, 3, 2, 2. */
internal fun <T> balancedRows(items: List<T>, max: Int): List<List<T>> {
    if (items.isEmpty()) return emptyList()
    val rows = (items.size + max - 1) / max
    val base = items.size / rows
    val extra = items.size % rows
    var at = 0
    return List(rows) { r -> val n = base + if (r < extra) 1 else 0; items.subList(at, at + n).also { at += n } }
}

@Composable
private fun AssetTile(a: Asset, comma: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var trigger by remember { mutableIntStateOf(0) }
    val base = itemColor(a.group)
    val tile = base.copy(alpha = 0.10f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    val color = remember(base, tile) { dev.btcad.app.ui.readable(base, tile) } // icon keeps 3:1 on its tile in every theme
    Surface(
        onClick = { trigger++; onClick() }, modifier = modifier.heightIn(min = 96.dp), shape = RoundedCornerShape(16.dp),
        color = tile, contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            if (a.outline != null) OutlineIcon(a.outline!!, color)
            else if (a.group == AssetGroup.DOOR || a.group == AssetGroup.INTERIOR) SymbolIcon(a, color)
            else AnimatedIcon(assetIcon(a.id), null, IconMotion.POP, trigger, tint = color, size = 28.dp)
            Text(
                a.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(size(a, comma), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** F-44: name, size in metres (typed or measured), rotation; duplicate and delete like Planner 5D's toolbar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorSheet(
    item: SketchItem,
    session: SessionState,
    decimalComma: Boolean,
    onSave: (label: String, width: Double, depth: Double, rotationDeg: Double) -> Unit,
    onStyle: (color: Long?, postSize: Double?, postSpacing: Double?, gaps: List<Double>) -> Unit,
    onBuild: (wallThickness: Double?, height: Double?, flipHinge: Boolean, flipSwing: Boolean, snap: Boolean) -> Unit,
    onMeasure: (slotId: String) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val (w0, d0) = session.itemSize(item.id) ?: return
    var unit by remember { mutableStateOf(LengthUnit.M) }
    fun fmt(v: Double) = fmtIn(v, unit, decimalComma)
    var label by remember(item.id) { mutableStateOf(item.label) }
    var width by remember(item.id, w0, unit) { mutableStateOf(fmt(w0)) }
    var depth by remember(item.id, d0, unit) { mutableStateOf(fmt(d0)) }
    var color by remember(item.id) { mutableStateOf(item.color) }
    val fence = item.postSpacing != null
    var postSize by remember(item.id, unit) { mutableStateOf(item.postSize?.let(::fmt) ?: "") }
    var spacing by remember(item.id, unit) { mutableStateOf(item.postSpacing?.let(::fmt) ?: "") }
    var gaps by remember(item.id, unit) { mutableStateOf(item.gaps.joinToString("; ") { fmt(it) }) }
    val postOk = ManualInput.parseMetres(postSize, unit)
    val spacingOk = ManualInput.parseMetres(spacing, unit)?.takeIf { it >= 0.1 }
    val gapsOk = gaps.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { ManualInput.parseMetres(it, unit) }
        .takeIf { it.none { g -> g == null } }?.filterNotNull()
    var rotation by remember(item.id) { mutableStateOf(item.rotationDeg.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }) }
    val wOk = ManualInput.parseMetres(width, unit)?.takeIf { it > 0.05 }
    val depthOk = if (item.round) wOk else ManualInput.parseMetres(depth, unit)?.takeIf { it >= 0.01 }
    val rOk = rotation.replace(',', '.').toDoubleOrNull()
    // F-57–F-59: walls for buildings and rooms, a leaf and its sides for doors, a height for everything
    val asset = OutdoorAssets.byId(item.asset)
    val door = asset?.door != null
    val building = asset?.group == AssetGroup.BUILDING
    var wallT by remember(item.id, unit) { mutableStateOf(fmt(item.wallThickness ?: 0.0)) }
    var leaf by remember(item.id, unit) { mutableStateOf(fmt(item.depth)) }
    var height by remember(item.id, unit) { mutableStateOf(item.height?.let(::fmt) ?: "") }
    var flipHinge by remember(item.id) { mutableStateOf(item.flipHinge) }
    var flipSwing by remember(item.id) { mutableStateOf(item.flipSwing) }
    var snap by remember(item.id) { mutableStateOf(item.snap) }
    // the keypad parser refuses 0, but here 0 means "plain lines"
    fun zeroOrSize(t: String) = if (t.isBlank() || t.trim().replace(',', '.').toDoubleOrNull() == 0.0) 0.0 else ManualInput.parseMetres(t, unit)
    val wallOk = if (building) zeroOrSize(wallT)?.takeIf { it in 0.0..2.0 } else item.wallThickness
    val leafOk = zeroOrSize(leaf)?.takeIf { it in 0.0..0.5 }
    val heightOk = if (height.isBlank()) null else ManualInput.parseMetres(height, unit)?.takeIf { it > 0 }
    val dOk = if (door) leafOk else depthOk // a door's depth is its leaf
    val buildOk = (!building || wallOk != null) && (!door || leafOk != null) && (height.isBlank() || heightOk != null)
    val kindColor = itemColor(OutdoorAssets.byId(item.asset)?.group)
    val tint = color?.let { Color(it) } ?: kindColor
    val stylesOk = !fence || (postOk != null && spacingOk != null && gapsOk != null)
    fun save() {
        if (wOk != null && dOk != null && rOk != null) onSave(label, wOk, dOk, rOk)
        if (stylesOk) onStyle(color, if (fence) postOk else item.postSize, if (fence) spacingOk else item.postSpacing, if (fence) gapsOk!! else item.gaps)
        if (buildOk) onBuild(wallOk, heightOk, flipHinge, flipSwing, snap)
    }

    // fully open: half-open, the lower fields hid behind the navigation bar
    ModalBottomSheet(onDismissRequest = { save(); onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                // shapes show their own outline, as in the library
                androidx.compose.foundation.layout.Box(Modifier.padding(top = FieldTop).height(56.dp), contentAlignment = Alignment.Center) {
                    OutdoorAssets.byId(item.asset)?.outline?.let { OutlineIcon(it, tint) }
                        ?: AnimatedIcon(assetIcon(item.asset), null, IconMotion.POP, 1, tint = tint, size = 28.dp)
                }
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(label, { label = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.layout.Box(Modifier.padding(top = FieldTop)) { UnitMenu(unit) { unit = it } }
            }
            SizeRow(if (item.round) "Diameter" else if (fence) "Length" else "Width", unit.symbol, width, { width = it }, wOk != null, session.slot(item.widthSlot)?.effectiveValue != null) {
                save(); onMeasure(item.widthSlot)
            }
            if (!item.round) item.depthSlot?.let { ds ->
                SizeRow(if (fence || item.asset.endsWith("wall")) "Thickness" else "Depth", unit.symbol, depth, { depth = it }, dOk != null, session.slot(ds)?.effectiveValue != null) { save(); onMeasure(ds) }
            }
            if (building) OutlinedTextField(
                wallT, { wallT = it }, label = { Text("Wall thickness") }, suffix = { Text(unit.symbol) }, singleLine = true, isError = wallOk == null,
                supportingText = { Text(if (wallOk == null) "Enter a thickness, like 0,24, or 0 for plain lines" else if (asset?.wallsOutside == true) "Walls go outside the room size. 0 = plain lines." else "Walls go inside the outer size. 0 = plain lines.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            if (door) {
                OutlinedTextField(
                    leaf, { leaf = it }, label = { Text("Leaf thickness") }, suffix = { Text(unit.symbol) }, singleLine = true, isError = leafOk == null,
                    supportingText = { Text(if (leafOk == null) "Enter a thickness up to 0,5 m, or 0" else "0 draws the door as a line") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = { flipHinge = !flipHinge }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Flip hinge side") }
                    FilledTonalButton(onClick = { flipSwing = !flipSwing }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Open other way") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Snap to walls", style = MaterialTheme.typography.bodyLarge)
                        Text("Off: the door stays where you put it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.Switch(snap, { snap = it })
                }
            }
            OutlinedTextField(
                height, { height = it }, label = { Text("Height") }, suffix = { Text(unit.symbol) }, singleLine = true, isError = height.isNotBlank() && heightOk == null,
                supportingText = { Text("For the 3D view. Leave empty if unknown.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    rotation, { rotation = it }, label = { Text("Rotation") }, suffix = { Text("°") }, singleLine = true, isError = rOk == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                )
                var turn by remember { mutableIntStateOf(0) }
                FilledTonalButton(modifier = Modifier.padding(top = FieldTop).height(56.dp), onClick = { turn++; rotation = (((rOk ?: 0.0) + 90.0) % 360.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } }) {
                    AnimatedIcon(Lucide.RotateCw, null, IconMotion.TURN_QUARTER, turn, size = 18.dp)
                    Spacer(Modifier.width(6.dp)); Text("Turn 90°")
                }
            }
            if (fence) {
                Text("Posts", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        postSize, { postSize = it }, label = { Text("Post size") }, suffix = { Text(unit.symbol) }, singleLine = true, isError = postOk == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        spacing, { spacing = it }, label = { Text("Spacing") }, suffix = { Text(unit.symbol) }, singleLine = true, isError = spacingOk == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    gaps, { gaps = it }, label = { Text("Different gaps from the start") }, singleLine = true, isError = gapsOk == null,
                    supportingText = { Text(if (gapsOk == null) "Separate gaps with ;  like 1,63; 1,89" else "Post centre to post centre. The rest use the spacing.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                )
            }
            Text("Colour", style = MaterialTheme.typography.titleSmall)
            ColorRow(color, kindColor) { color = it }
            // Done on its own full-width row: three buttons in one row squeezed it into a vertical strip
            Button(onClick = { save(); onDismiss() }, enabled = wOk != null && dOk != null && rOk != null && stylesOk && buildOk, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Done") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { save(); onDuplicate() }, modifier = Modifier.weight(1f)) { AnimatedIcon(Lucide.Copy, null, IconMotion.NONE, 0, size = 18.dp); Spacer(Modifier.width(6.dp)); Text("Duplicate") }
                OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) { AnimatedIcon(Lucide.Trash, null, IconMotion.NONE, 0, size = 18.dp, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp)); Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SizeRow(name: String, unit: String, value: String, onValue: (String) -> Unit, valid: Boolean, measured: Boolean, onMeasure: () -> Unit) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value, onValue, label = { Text(name) }, suffix = { Text(unit) }, singleLine = true, isError = !valid,
            supportingText = { Text(if (!valid) "Enter a size, like 2,5" else if (measured) "Measured" else "Sketched, not measured yet") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = onMeasure, modifier = Modifier.padding(top = FieldTop).height(56.dp)) {
            AnimatedIcon(Lucide.Crosshair, null, IconMotion.NONE, 0, size = 18.dp); Spacer(Modifier.width(6.dp)); Text("Measure")
        }
    }
}

/** An OutlinedTextField's box starts this far down, below its floating label: buttons beside it line up with the box. */
private val FieldTop = 8.dp

/** F-42: type the bearing of the locked line. */
@Composable
fun AngleDialog(current: Double?, decimalComma: Boolean, onSet: (Double) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current?.let { "%.1f".format(it).let { s -> if (decimalComma) s.replace('.', ',') else s.replace(',', '.') } } ?: "") }
    val v = text.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lock the angle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Angle from the plan's x-axis, counter-clockwise. 0° points right, 90° points up.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(text, { text = it }, suffix = { Text("°") }, singleLine = true, isError = v == null && text.isNotEmpty(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = { TextButton(onClick = { v?.let(onSet); onDismiss() }, enabled = v != null) { Text("Lock angle") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A value in [unit] for a text field: "2,5" for 2,5 m, "250" for 250 cm; no trailing zeros. */
fun fmtIn(metres: Double, unit: LengthUnit, comma: Boolean): String {
    val v = metres / unit.metres
    val s = java.math.BigDecimal(v).setScale(if (unit == LengthUnit.M) 3 else 1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    return if (comma) s.replace('.', ',') else s
}

/** m / cm / mm for every size field in a sheet. */
@Composable
fun UnitMenu(unit: LengthUnit, onUnit: (LengthUnit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.height(56.dp)) {
            Text(unit.symbol); Spacer(Modifier.width(4.dp)); AnimatedIcon(Lucide.ChevronDown, "Unit", IconMotion.NONE, 0, size = 18.dp)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            listOf(LengthUnit.M, LengthUnit.CM, LengthUnit.MM).forEach { u ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(u.symbol) }, onClick = { open = false; onUnit(u) })
            }
        }
    }
}

/** Colours for areas and items: earthy and site-like, readable under the plan's lines; plus "Auto". */
val PickColors: List<Long> = listOf(
    0xFF4CAF50, 0xFF8BC34A, 0xFF2F855A, 0xFF1E88C8, 0xFF26A69A,
    0xFFA0814F, 0xFFE07B1F, 0xFFD84343, 0xFF9C6ADE, 0xFF5B6B7F,
)

/** Automatic area colour: a stable pick per area, so neighbours differ. */
fun autoAreaColor(slotId: String): Color = Color(PickColors[(slotId.hashCode() and 0x7fffffff) % PickColors.size])

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ColorRow(selected: Long?, auto: Color, onPick: (Long?) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Auto + 10 presets + Custom = 12, two rows of six on a phone
        Swatch(auto, selected == null, "Auto") { onPick(null) }
        PickColors.forEach { c -> Swatch(Color(c), selected == c, null) { onPick(c) } }
        var picking by remember { mutableStateOf(false) }
        CustomSwatch(selected?.takeIf { it !in PickColors }) { picking = true }
        if (picking) CustomColorDialog(selected ?: (auto.toArgb().toLong() and 0xFFFFFFFF), // start from what is shown now
             onPick = { onPick(it) }, onDismiss = { picking = false })
    }
}

@Composable
private fun Swatch(c: Color, on: Boolean, text: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = androidx.compose.foundation.shape.CircleShape, color = c,
        border = if (on) androidx.compose.foundation.BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface) else null,
        modifier = Modifier.size(48.dp).let { m -> if (text == null) m.semantics { contentDescription = "Colour" + if (on) ", selected" else "" } else m },
    ) {
        if (text != null) androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

/** F-47: rename an area and pick its fill. */
@Composable
fun AreaStyleDialog(name: String, color: Long?, auto: Color, onSave: (String, Long?) -> Unit, onDismiss: () -> Unit) {
    var n by remember { mutableStateOf(name) }
    var c by remember { mutableStateOf(color) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name and colour") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(n, { n = it }, label = { Text("Name") }, placeholder = { Text("Lawn, terrace, bed …") }, singleLine = true)
                ColorRow(c, auto) { c = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(n, c); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Doors and furniture show their own plan symbol (F-58/F-60), fitted into the tile. */
@Composable
private fun SymbolIcon(a: Asset, color: Color) {
    val lines = remember(a.id) {
        val d = if (a.door != null) dev.btcad.measure.doorSymbol(a.door!!, a.width, 0.0, 0.0, false, false, a.height ?: 2.0)
        else dev.btcad.measure.furnitureSymbol(a.id, a.width, a.depth) + (if (a.round) emptyList() else listOf(
            dev.btcad.measure.SymbolLine(dev.btcad.measure.corners(dev.btcad.geometry.Vec2.ZERO, a.width, a.depth, 0.0), closed = true),
        ))
        if (a.round) d + dev.btcad.measure.SymbolLine((0 until 32).map { i -> val t = 2 * Math.PI * i / 32; dev.btcad.geometry.Vec2(a.width / 2 * kotlin.math.cos(t), a.width / 2 * kotlin.math.sin(t)) }, closed = true) else d
    }
    androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
        val pts = lines.flatMap { it.points }
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }; val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val k = (size.minDimension / maxOf(maxX - minX, maxY - minY, 1e-6)).toFloat() * 0.9f
        val ox = size.width / 2 - ((minX + maxX) / 2).toFloat() * k
        val oy = size.height / 2 + ((minY + maxY) / 2).toFloat() * k
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
        for (l in lines) {
            val p = androidx.compose.ui.graphics.Path()
            l.points.forEachIndexed { i, v -> val x = ox + v.x.toFloat() * k; val y = oy - v.y.toFloat() * k; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            if (l.closed) p.close()
            drawPath(p, color, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round, pathEffect = if (l.dashed) dash else null))
        }
    }
}

/** The shape itself as the tile icon: a parallelogram looks like a parallelogram. */
@Composable
private fun OutlineIcon(outline: List<dev.btcad.geometry.Vec2>, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(28.dp)) {
        val p = androidx.compose.ui.graphics.Path()
        outline.forEachIndexed { i, v ->
            val x = (v.x.toFloat() + 0.5f) * size.width
            val y = (0.5f - v.y.toFloat()) * size.height
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        drawPath(p, color, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}
