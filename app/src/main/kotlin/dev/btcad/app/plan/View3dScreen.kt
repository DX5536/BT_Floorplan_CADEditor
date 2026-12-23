package dev.btcad.app.plan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.android.filament.RenderableManager.PrimitiveType
import dev.btcad.measure.Solid
import dev.btcad.measure.model3d
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.Scene
import io.github.sceneview.geometries.Geometry
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.node.GeometryNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import kotlin.math.max

/**
 * Read-only 3D view of the sketch (F-63): walls, doors as openings and items at their height, flat colours,
 * drag to orbit, pinch to zoom. The meshes come from `:core:measure` ([model3d]); this only hands them to SceneView.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun View3dScreen(vm: PlanViewModel, onBack: () -> Unit) {
    // shortcut: built once on open; the plan can't change while this screen is up
    val model = remember { vm.sessionState.value.model3d() }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("3D view") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (model == null || model.solids.isEmpty()) {
                Text(
                    "Add a room, a building or furniture to the sketch to see it in 3D.",
                    Modifier.align(Alignment.Center).padding(32.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                return@Box
            }
            val engine = rememberEngine()
            val materials = rememberMaterialLoader(engine)
            val size = max(model.bounds.width, model.bounds.height).coerceAtLeast(3.0).toFloat()
            // a 3/4 view from the south-east, far enough to see the whole sketch
            val home = Float3(size * 1.1f, size * 1.2f, size * 1.4f)
            // the manipulator only moves the camera on the first gesture: place the camera there from the start too
            val camera = rememberCameraNode(engine) { position = home; lookAt(Float3(0f, 0f, 0f)) }
            val nodes = remember(model) {
                model.solids.map { s -> GeometryNode(engine, geometry(engine, s), materials.flat(colorOf(s))) } +
                    GeometryNode(engine, ground(engine, size * 40f), materials.flat(Color(0xFFAEB6BF))) // to the horizon: past it Filament shows black
            }
            Scene(
                modifier = Modifier.fillMaxSize(),
                engine = engine,
                modelLoader = rememberModelLoader(engine),
                materialLoader = materials,
                environmentLoader = rememberEnvironmentLoader(engine),
                childNodes = nodes,
                cameraNode = camera,
                cameraManipulator = rememberCameraManipulator(orbitHomePosition = home, targetPosition = Float3(0f, 0f, 0f)),
            )
        }
    }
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
