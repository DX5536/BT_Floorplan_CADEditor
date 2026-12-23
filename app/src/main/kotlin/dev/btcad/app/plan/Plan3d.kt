package dev.btcad.app.plan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.google.android.filament.RenderableManager.PrimitiveType
import dev.btcad.geometry.Vec2
import dev.btcad.measure.LINE_Z
import dev.btcad.measure.SessionState
import dev.btcad.measure.SlotStatus
import dev.btcad.measure.Solid
import dev.btcad.measure.ribbon3d
import dev.btcad.measure.door
import dev.btcad.measure.height3d
import dev.btcad.measure.itemSize
import dev.btcad.measure.model3d
import dev.romainguy.kotlin.math.Float2
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.Scene
import io.github.sceneview.geometries.Geometry
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.loaders.ModelLoader
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.GeometryNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberOnGestureListener
import kotlin.math.hypot
import kotlin.math.max

/**
 * The plan in 3D (F-63), in place of the 2D canvas: walls with door openings, items at their height, the plan's
 * lines as ribbons. A tap goes to the same [PlanViewModel.onTap] as on the plan (F-64): Select picks a line or opens
 * an item, 2-Point, Area and Connect place points, and the meter or keypad then measures the selected line.
 * Meshes come from `:core:measure` ([model3d]); this only hands them to SceneView.
 */
@Composable
fun Plan3d(vm: PlanViewModel, session: SessionState, ui: PlanUiState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // CC0 models named after catalogue ids (assets/models/LICENSE.txt); items without one stay plain blocks
    val withModel = remember { context.assets.list("models").orEmpty().map { it.removeSuffix(".glb") }.toSet() }
    // fixed on open, so the scene never jumps under the camera when a line is added
    val origin = remember { session.model3d()?.origin }
    val model = remember(session) { session.model3d(origin) }
    Box(modifier) {
        if (model == null) {
            Text(
                "Draw a line or add a room, a building or furniture to see it in 3D.",
                Modifier.align(Alignment.Center).padding(32.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            return@Box
        }
        val engine = rememberEngine()
        val materials = rememberMaterialLoader(engine)
        val size = remember { max(model.bounds.width, model.bounds.height).coerceAtLeast(3.0).toFloat() }
        // a 3/4 view from the south-east, far enough to see the whole sketch
        val home = remember { Float3(size * 1.7f, size * 1.9f, size * 2.2f) }
        // the manipulator only moves the camera on the first gesture: place the camera there from the start too
        val camera = rememberCameraNode(engine) { position = home; lookAt(Float3(0f, 0f, 0f)) }
        val loader = rememberModelLoader(engine)
        val ground = remember { GeometryNode(engine, ground(engine, size * 40f), materials.flat(Color(0xFFAEB6BF))) } // to the horizon: past it Filament shows black
        val nodes = remember(model, ui.picked, ui.preview) {
            // a model that fails to load (missing file, bad texture) falls back to the item's plain block
            val models = session.items.mapNotNull { i ->
                val (w, d) = session.itemSize(i.id) ?: return@mapNotNull null
                if (i.door != null || i.asset !in withModel) return@mapNotNull null
                runCatching { loader.placed(i.asset, i.center, w, d, i.height3d(), i.rotationDeg, model.origin) }.getOrNull()?.let { i.id to it }
            }.toMap()
            val blocks = model.solids.filter { it.itemId !in models }.map { s -> GeometryNode(engine, geometry(engine, s), materials.flat(colorOf(s))) }
            val lines = model.lines.map { l -> GeometryNode(engine, geometry(engine, l), materials.flat(lineColor(session, l.itemId))) }
            // points placed in 2-Point, Area and Connect: a square at each, the path between them, and the live preview
            val half = model.lineHalfWidth
            val drawn = buildList {
                ui.picked.forEach { p -> add(ribbon3d("picked", square(p, half * 4), true, model.origin, half * 1.5, LINE_Z + 0.01)) }
                if (ui.picked.size >= 2) add(ribbon3d("path", ui.picked, false, model.origin, half, LINE_Z + 0.01))
                ui.preview?.let { add(ribbon3d("preview", listOf(it.start, it.end), false, model.origin, half, LINE_Z + 0.01)) }
            }.map { GeometryNode(engine, geometry(engine, it), materials.flat(Color(PICKED))) }
            blocks + models.values + lines + drawn
        }
        // nodes are rebuilt with the plan: free the old meshes on the GPU
        DisposableEffect(nodes) { onDispose { nodes.forEach { it.destroy() } } }
        val current by rememberUpdatedState(model)
        var view by remember { mutableStateOf(IntSize.Zero) }
        Scene(
            modifier = Modifier.fillMaxSize().onSizeChanged { view = it },
            engine = engine,
            modelLoader = loader,
            materialLoader = materials,
            environmentLoader = rememberEnvironmentLoader(engine),
            childNodes = nodes + ground,
            cameraNode = camera,
            cameraManipulator = rememberCameraManipulator(orbitHomePosition = home, targetPosition = Float3(0f, 0f, 0f)),
            onGestureListener = rememberOnGestureListener(onSingleTapConfirmed = { e, _ ->
                if (view.width == 0 || view.height == 0) return@rememberOnGestureListener
                // screenPointToRay ignores the tap (stale viewport) in SceneView 2.3.0: ray through the normalised point, y up
                val ray = camera.viewToRay(Float2(e.x / view.width, 1f - e.y / view.height))
                val o = ray.origin; val d = ray.direction
                // Filament (x, y up, z) → core (x east, y north = −z, z up = y)
                current.pick(doubleArrayOf(o.x.toDouble(), -o.z.toDouble(), o.y.toDouble()), doubleArrayOf(d.x.toDouble(), -d.z.toDouble(), d.y.toDouble()))?.let { hit ->
                    val far = hypot(hypot(hit.at.x - current.origin.x - o.x, hit.at.y - current.origin.y + o.z), hit.z - o.y)
                    vm.onTap(hit.at, far * TAP_REACH)
                }
            }),
        )
    }
}

/** How far from the finger a line still counts as tapped, per metre of distance to the camera (about 2°). */
private const val TAP_REACH = 0.035

private const val PICKED = 0xFFFFC107 // amber, as the selection on the plan

/** The line's state at a glance: selected amber, conflict red, warning orange, measured green, still to measure slate. */
private fun lineColor(session: SessionState, slotId: String): Color {
    val s = session.slot(slotId)
    return Color(
        when {
            slotId == session.activeSlotId -> PICKED
            s?.status == SlotStatus.CONFLICT -> 0xFFD84343
            s?.status == SlotStatus.WARN -> 0xFFE07B1F
            s?.effectiveValue != null -> 0xFF2F855A
            else -> 0xFF37474F
        },
    )
}

private fun square(c: Vec2, h: Double) = listOf(Vec2(c.x - h, c.y - h), Vec2(c.x + h, c.y - h), Vec2(c.x + h, c.y + h), Vec2(c.x - h, c.y + h))

/**
 * A catalogue model stood on the floor at [c] and stretched to the item's measured w × d × h, so the plan's
 * numbers stay true in 3D. Models keep their own colours.
 */
private fun ModelLoader.placed(id: String, c: Vec2, w: Double, d: Double, h: Double, deg: Double, origin: Vec2): ModelNode {
    val node = ModelNode(createModelInstance("models/$id.glb"), autoAnimate = false, scaleToUnits = null, centerOrigin = Float3(0f, -1f, 0f))
    val size = node.size
    node.scale = Float3((w / size.x).toFloat(), (h / size.y).toFloat(), (d / size.z).toFloat())
    node.position = Float3((c.x - origin.x).toFloat(), 0f, -(c.y - origin.y).toFloat())
    node.rotation = Float3(0f, deg.toFloat(), 0f) // plan angles turn counter-clockwise, as Filament's turn about y does
    return node
}

/** Plain matte colour: no metal, no shine, so the model reads like a cardboard massing model. */
private fun MaterialLoader.flat(c: Color) = createColorInstance(c, metallic = 0f, roughness = 1f, reflectance = 0f)

/** Exactly the colour the item has on the 2D plan: the one the user picked, else the colour of its kind. */
private fun colorOf(s: Solid): Color = s.color?.let { Color(it) } ?: itemColor(s.group)

// core is x east, y north, z up; Filament is y up: (x, y, z) → (x, z, −y)
private fun Solid.vertex(i: Int) = Geometry.Vertex(
    position = Float3(positions[i * 3].toFloat(), positions[i * 3 + 2].toFloat(), -positions[i * 3 + 1].toFloat()),
    normal = Float3(normals[i * 3].toFloat(), normals[i * 3 + 2].toFloat(), -normals[i * 3 + 1].toFloat()),
)

private fun geometry(engine: com.google.android.filament.Engine, s: Solid): Geometry =
    Geometry.Builder(PrimitiveType.TRIANGLES)
        .vertices(List(s.positions.size / 3) { s.vertex(it) })
        .indices(s.indices.toList())
        .build(engine)

private fun ground(engine: com.google.android.filament.Engine, half: Float): Geometry {
    val up = Float3(0f, 1f, 0f)
    val y = -0.005f // just under the floor, so flat items never flicker against it
    fun v(x: Float, z: Float) = Geometry.Vertex(position = Float3(x, y, z), normal = up)
    return Geometry.Builder(PrimitiveType.TRIANGLES)
        .vertices(listOf(v(-half, half), v(half, half), v(half, -half), v(-half, -half)))
        .indices(listOf(0, 1, 2, 0, 2, 3))
        .build(engine)
}
