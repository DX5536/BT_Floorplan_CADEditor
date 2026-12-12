package dev.btcad.app.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size

/**
 * Lucide icons (https://lucide.dev, ISC licence: Copyright (c) Lucide Contributors), converted from the
 * project's SVGs into path data: 24 × 24, 2 px round strokes, no fill. Only the icons this app uses.
 */
object Lucide {
    val Armchair: ImageVector by lazy { lucide("armchair", "M19 9V6a2 2 0 0 0-2-2H7a2 2 0 0 0-2 2v3", "M3 16a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-5a2 2 0 0 0-4 0v1.5a.5.5 0 0 1-.5.5h-9a.5.5 0 0 1-.5-.5V11a2 2 0 0 0-4 0z", "M5 18v2", "M19 18v2") }
    val Bath: ImageVector by lazy { lucide("bath", "M10 4 8 6", "M17 19v2", "M2 12h20", "M7 19v2", "M9 5 7.621 3.621A2.121 2.121 0 0 0 4 5v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5") }
    val BluetoothConnected: ImageVector by lazy { lucide("bluetooth-connected", "m7 7 10 10-5 5V2l5 5L7 17", "M18 12L21 12", "M3 12L6 12") }
    val Bluetooth: ImageVector by lazy { lucide("bluetooth", "m7 7 10 10-5 5V2l5 5L7 17") }
    val Box: ImageVector by lazy { lucide("box", "M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z", "m3.3 7 8.7 5 8.7-5", "M12 22V12") }
    val Camera: ImageVector by lazy { lucide("camera", "M13.997 4a2 2 0 0 1 1.76 1.05l.486.9A2 2 0 0 0 18.003 7H20a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h1.997a2 2 0 0 0 1.759-1.048l.489-.904A2 2 0 0 1 10.004 4z", "M9 13a3 3 0 1 0 6 0a3 3 0 1 0 -6 0") }
    val CarFront: ImageVector by lazy { lucide("car-front", "m21 8-2 2-1.5-3.7A2 2 0 0 0 15.646 5H8.4a2 2 0 0 0-1.903 1.257L5 10 3 8", "M7 14h.01", "M17 14h.01", "M5 10h14a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2Z", "M5 18v2", "M19 18v2") }
    val Car: ImageVector by lazy { lucide("car", "M19 17h2c.6 0 1-.4 1-1v-3c0-.9-.7-1.7-1.5-1.9C18.7 10.6 16 10 16 10s-1.3-1.4-2.2-2.3c-.5-.4-1.1-.7-1.8-.7H5c-.6 0-1.1.4-1.4.9l-1.4 2.9A3.7 3.7 0 0 0 2 12v4c0 .6.4 1 1 1h2", "M5 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M9 17h6", "M15 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0") }
    val Carrot: ImageVector by lazy { lucide("carrot", "M15 16a1 1 0 0 0-7-7q-4 4-5.987 12.385a.5.5 0 0 0 .602.602Q11 20 15 16l-3-3", "M15 9q4 4 7 0-3-4-7 0 4-4 0-7-4 3 0 7", "m8 15-2.58-2.58") }
    val CircleDot: ImageVector by lazy { lucide("circle-dot", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0") }
    val Circle: ImageVector by lazy { lucide("circle", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0") }
    val Columns3: ImageVector by lazy { lucide("columns-3", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z", "M9 3v18", "M15 3v18") }
    val Copy: ImageVector by lazy { lucide("copy", "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2Z", "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2") }
    val Crosshair: ImageVector by lazy { lucide("crosshair", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0", "M22 12L18 12", "M6 12L2 12", "M12 6L12 2", "M12 22L12 18") }
    val Cylinder: ImageVector by lazy { lucide("cylinder", "M3 5a9 3 0 1 0 18 0a9 3 0 1 0 -18 0", "M3 5v14a9 3 0 0 0 18 0V5") }
    val Droplets: ImageVector by lazy { lucide("droplets", "M7 16.3c2.2 0 4-1.83 4-4.05 0-1.16-.57-2.26-1.71-3.19S7.29 6.75 7 5.3c-.29 1.45-1.14 2.84-2.29 3.76S3 11.1 3 12.25c0 2.22 1.8 4.05 4 4.05", "M12.56 6.6A11 11 0 0 0 14 3.02c.5 2.5 2 4.9 4 6.5s3 3.5 3 5.5a6.98 6.98 0 0 1-11.91 4.97") }
    val EllipsisVertical: ImageVector by lazy { lucide("ellipsis-vertical", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M11 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M11 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }
    val Fence: ImageVector by lazy { lucide("fence", "M4 3 2 5v15c0 .6.4 1 1 1h2c.6 0 1-.4 1-1V5Z", "M6 8h4", "M6 18h4", "m12 3-2 2v15c0 .6.4 1 1 1h2c.6 0 1-.4 1-1V5Z", "M14 8h4", "M14 18h4", "m20 3-2 2v15c0 .6.4 1 1 1h2c.6 0 1-.4 1-1V5Z") }
    val FlameKindling: ImageVector by lazy { lucide("flame-kindling", "M12 2c1 3 2.5 3.5 3.5 4.5A5 5 0 0 1 17 10a5 5 0 1 1-10 0c0-.3 0-.6.1-.9a2 2 0 1 0 3.3-2C8 4.5 11 2 12 2", "m5 22 14-4", "m5 18 14 4") }
    val Flame: ImageVector by lazy { lucide("flame", "M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1-14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4") }
    val Flower2: ImageVector by lazy { lucide("flower-2", "M12 5a3 3 0 1 1 3 3m-3-3a3 3 0 1 0-3 3m3-3v1M9 8a3 3 0 1 0 3 3M9 8h1m5 0a3 3 0 1 1-3 3m3-3h-1m-2 3v-1", "M10 8a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M12 10v12", "M12 22c4.2 0 7-1.667 7-5-4.2 0-7 1.667-7 5", "M12 22c-4.2 0-7-1.667-7-5 4.2 0 7 1.667 7 5") }
    val Flower: ImageVector by lazy { lucide("flower", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M12 16.5A4.5 4.5 0 1 1 7.5 12 4.5 4.5 0 1 1 12 7.5a4.5 4.5 0 1 1 4.5 4.5 4.5 4.5 0 1 1-4.5 4.5", "M12 7.5V9", "M7.5 12H9", "M16.5 12H15", "M12 16.5V15", "m8 8 1.88 1.88", "M14.12 9.88 16 8", "m8 16 1.88-1.88", "M14.12 14.12 16 16") }
    val FolderOpen: ImageVector by lazy { lucide("folder-open", "m6 14 1.5-2.9A2 2 0 0 1 9.24 10H20a2 2 0 0 1 1.94 2.5l-1.54 6a2 2 0 0 1-1.95 1.5H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H18a2 2 0 0 1 2 2v2") }
    val Grid3x3: ImageVector by lazy { lucide("grid-3x3", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z", "M3 9h18", "M3 15h18", "M9 3v18", "M15 3v18") }
    val Grip: ImageVector by lazy { lucide("grip", "M11 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M18 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M4 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M18 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M4 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M11 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M18 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M4 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }
    val House: ImageVector by lazy { lucide("house", "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8", "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z") }
    val Images: ImageVector by lazy { lucide("images", "m22 11-1.296-1.296a2.4 2.4 0 0 0-3.408 0L11 16", "M4 8a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2", "M12 7a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M10 2h10a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2Z") }
    val Layers: ImageVector by lazy { lucide("layers", "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83z", "M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12", "M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17") }
    val LayoutGrid: ImageVector by lazy { lucide("layout-grid", "M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1Z", "M15 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1Z", "M15 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1Z", "M4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1Z") }
    val Leaf: ImageVector by lazy { lucide("leaf", "M11 20a10 10 0 0 0 10-10 25.9 25.9 0 0 0-1.04-7.281 1 1 0 0 0-1.755-.325C15.833 5.5 13 5.5 9.8 6.1A7 7 0 0 0 11 20", "M2 21a5 5 0 0 1 2.911-4.544C7.613 15.212 8.351 15.24 11 13") }
    val LockOpen: ImageVector by lazy { lucide("lock-open", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z", "M7 11V7a5 5 0 0 1 9.9-1") }
    val Lock: ImageVector by lazy { lucide("lock", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z", "M7 11V7a5 5 0 0 1 10 0v4") }
    val Map: ImageVector by lazy { lucide("map", "M14.106 5.553a2 2 0 0 0 1.788 0l3.659-1.83A1 1 0 0 1 21 4.619v12.764a1 1 0 0 1-.553.894l-4.553 2.277a2 2 0 0 1-1.788 0l-4.212-2.106a2 2 0 0 0-1.788 0l-3.659 1.83A1 1 0 0 1 3 19.381V6.618a1 1 0 0 1 .553-.894l4.553-2.277a2 2 0 0 1 1.788 0z", "M15 5.764v15", "M9 3.236v15") }
    val Moon: ImageVector by lazy { lucide("moon", "M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401") }
    val MousePointer2: ImageVector by lazy { lucide("mouse-pointer-2", "M13.97 15.76a3 3 0 0 1 1.8-1.8l5.71-2.08a1 1 0 0 0-.1-1.8l-17-7a1 1 0 0 0-1.3 1.3l7 17a1 1 0 0 0 1.86-.04z") }
    val PencilRuler: ImageVector by lazy { lucide("pencil-ruler", "M13 7 8.7 2.7a2.41 2.41 0 0 0-3.4 0L2.7 5.3a2.41 2.41 0 0 0 0 3.4L7 13", "m8 6 2-2", "m18 16 2-2", "m17 11 4.3 4.3c.94.94.94 2.46 0 3.4l-2.6 2.6c-.94.94-2.46.94-3.4 0L11 17", "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z", "m15 5 4 4") }
    val Pentagon: ImageVector by lazy { lucide("pentagon", "M10.83 2.38a2 2 0 0 1 2.34 0l8 5.74a2 2 0 0 1 .73 2.25l-3.04 9.26a2 2 0 0 1-1.9 1.37H7.04a2 2 0 0 1-1.9-1.37L2.1 10.37a2 2 0 0 1 .73-2.25z") }
    val Plus: ImageVector by lazy { lucide("plus", "M5 12h14", "M12 5v14") }
    val Recycle: ImageVector by lazy { lucide("recycle", "M7 19H4.815a1.83 1.83 0 0 1-1.57-.881 1.79 1.79 0 0 1-.004-1.784L7.196 9.5", "M11 19h8.203a1.83 1.83 0 0 0 1.556-.89 1.78 1.78 0 0 0 0-1.775l-1.226-2.12", "m14 16-3 3 3 3", "M8.293 13.596 7.196 9.5 3.1 10.598", "m9.344 5.811 1.093-1.892A1.83 1.83 0 0 1 11.985 3a1.78 1.78 0 0 1 1.546.888l3.943 6.843", "m13.378 9.633 4.096 1.098 1.097-4.096") }
    val RotateCw: ImageVector by lazy { lucide("rotate-cw", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5") }
    val Route: ImageVector by lazy { lucide("route", "M9 5h8.5a1 1 0 0 1 0 7h-11a1 1 0 0 0 0 7H15", "M15 19a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M3 5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0") }
    val Ruler: ImageVector by lazy { lucide("ruler", "M21.3 15.3a2.4 2.4 0 0 1 0 3.4l-2.6 2.6a2.4 2.4 0 0 1-3.4 0L2.7 8.7a2.41 2.41 0 0 1 0-3.4l2.6-2.6a2.41 2.41 0 0 1 3.4 0Z", "m14.5 12.5 2-2", "m11.5 9.5 2-2", "m8.5 6.5 2-2", "m17.5 15.5 2-2") }
    val Scan: ImageVector by lazy { lucide("scan", "M3 7V5a2 2 0 0 1 2-2h2", "M17 3h2a2 2 0 0 1 2 2v2", "M21 17v2a2 2 0 0 1-2 2h-2", "M7 21H5a2 2 0 0 1-2-2v-2") }
    val Shirt: ImageVector by lazy { lucide("shirt", "M20.38 3.46 16 2a4 4 0 0 1-8 0L3.62 3.46a2 2 0 0 0-1.34 2.23l.58 3.47a1 1 0 0 0 .99.84H6v10c0 1.1.9 2 2 2h8a2 2 0 0 0 2-2V10h2.15a1 1 0 0 0 .99-.84l.58-3.47a2 2 0 0 0-1.34-2.23") }
    val Shovel: ImageVector by lazy { lucide("shovel", "M21.56 4.56a1.5 1.5 0 0 1 0 2.122l-.47.47a3 3 0 0 1-4.212-.03 3 3 0 0 1 0-4.243l.44-.44a1.5 1.5 0 0 1 2.121 0z", "M3 22a1 1 0 0 1-1-1v-3.586a1 1 0 0 1 .293-.707l3.355-3.355a1.205 1.205 0 0 1 1.704 0l3.296 3.296a1.205 1.205 0 0 1 0 1.704l-3.355 3.355a1 1 0 0 1-.707.293z", "m9 15 7.879-7.878") }
    val Shrub: ImageVector by lazy { lucide("shrub", "M12 22v-5.172a2 2 0 0 0-.586-1.414L9.5 13.5", "M14.5 14.5 12 17", "M17 8.8A6 6 0 0 1 13.8 20H10A6.5 6.5 0 0 1 7 8a5 5 0 0 1 10 0z") }
    val Sprout: ImageVector by lazy { lucide("sprout", "M14 9.536V7a4 4 0 0 1 4-4h1.5a.5.5 0 0 1 .5.5V5a4 4 0 0 1-4 4 4 4 0 0 0-4 4c0 2 1 3 1 5a5 5 0 0 1-1 3", "M4 9a5 5 0 0 1 8 4 5 5 0 0 1-8-4", "M5 21h14") }
    val Square: ImageVector by lazy { lucide("square", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z") }
    val Sun: ImageVector by lazy { lucide("sun", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M12 2v2", "M12 20v2", "m4.93 4.93 1.41 1.41", "m17.66 17.66 1.41 1.41", "M2 12h2", "M20 12h2", "m6.34 17.66-1.41 1.41", "m19.07 4.93-1.41 1.41") }
    val Tent: ImageVector by lazy { lucide("tent", "M3.5 21 14 3", "M20.5 21 10 3", "M15.5 21 12 15l-3.5 6", "M2 21h20") }
    val ToyBrick: ImageVector by lazy { lucide("toy-brick", "M4 8h16a1 1 0 0 1 1 1v10a1 1 0 0 1 -1 1h-16a1 1 0 0 1 -1 -1v-10a1 1 0 0 1 1 -1Z", "M10 8V5c0-.6-.4-1-1-1H6a1 1 0 0 0-1 1v3", "M19 8V5c0-.6-.4-1-1-1h-3a1 1 0 0 0-1 1v3") }
    val Trash: ImageVector by lazy { lucide("trash", "M10 11v6", "M14 11v6", "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6", "M3 6h18", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2") }
    val TreeDeciduous: ImageVector by lazy { lucide("tree-deciduous", "M8 19a4 4 0 0 1-2.24-7.32A3.5 3.5 0 0 1 9 6.03V6a3 3 0 1 1 6 0v.04a3.5 3.5 0 0 1 3.24 5.65A4 4 0 0 1 16 19Z", "M12 19v3") }
    val TreePine: ImageVector by lazy { lucide("tree-pine", "m17 14 3 3.3a1 1 0 0 1-.7 1.7H4.7a1 1 0 0 1-.7-1.7L7 14h-.3a1 1 0 0 1-.7-1.7L9 9h-.2A1 1 0 0 1 8 7.3L12 3l4 4.3a1 1 0 0 1-.8 1.7H15l3 3.3a1 1 0 0 1-.7 1.7z", "M12 22v-3") }
    val Trees: ImageVector by lazy { lucide("trees", "M10 10v.2A3 3 0 0 1 8.9 16H5a3 3 0 0 1-1-5.8V10a3 3 0 0 1 6 0", "M7 16v6", "M13 19v3", "M12 19h8.3a1 1 0 0 0 .7-1.7L18 14h.3a1 1 0 0 0 .7-1.7L16 9h.2a1 1 0 0 0 .8-1.7L13 3l-1.4 1.5") }
    val TrendingDown: ImageVector by lazy { lucide("trending-down", "M16 17h6v-6", "m22 17-8.5-8.5-5 5L2 7") }
    val Undo2: ImageVector by lazy { lucide("undo-2", "M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5 5.5 5.5 0 0 1-5.5 5.5H11") }
    val UtensilsCrossed: ImageVector by lazy { lucide("utensils-crossed", "m16 2-2.3 2.3a3 3 0 0 0 0 4.2l1.8 1.8a3 3 0 0 0 4.2 0L22 8", "M15 15 3.3 3.3a4.2 4.2 0 0 0 0 6l7.3 7.3c.7.7 2 .7 2.8 0zm0 0 7 7", "m2.1 21.8 6.4-6.3", "m19 5-7 7") }
    val Warehouse: ImageVector by lazy { lucide("warehouse", "M18 21V10a1 1 0 0 0-1-1H7a1 1 0 0 0-1 1v11", "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 1.132-1.803l7.95-3.974a2 2 0 0 1 1.837 0l7.948 3.974A2 2 0 0 1 22 8z", "M6 13h12", "M6 17h12") }
    val WavesLadder: ImageVector by lazy { lucide("waves-ladder", "M19 5a2 2 0 0 0-2 2v11", "M2 18c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1", "M7 13h10", "M7 9h10", "M9 5a2 2 0 0 0-2 2v11") }
    val Waypoints: ImageVector by lazy { lucide("waypoints", "m10.586 5.414-5.172 5.172", "m18.586 13.414-5.172 5.172", "M6 12h12", "M10 20a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M10 4a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M18 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M2 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0") }
    val X: ImageVector by lazy { lucide("x", "M18 6 6 18", "m6 6 12 12") }
    val BrickWall: ImageVector by lazy { lucide("brick-wall", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z", "M12 9v6", "M16 15v6", "M16 3v6", "M3 15h18", "M3 9h18", "M8 15v6", "M8 3v6") }
    val DoorOpen: ImageVector by lazy { lucide("door-open", "M10 21H2", "M10 3H7a2 2 0 0 0-2 2v16", "M14 12h.01", "M19 21V5a2 2 0 0 0-1.675-1.974l-6.163-1.013A1 1 0 0 0 10 3v18a1 1 0 0 0 1.124.992z", "M22 21h-3") }
    val Palette: ImageVector by lazy { lucide("palette", "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z", "M13 6.5a0.5 0.5 0 1 0 1 0a0.5 0.5 0 1 0 -1 0", "M17 10.5a0.5 0.5 0 1 0 1 0a0.5 0.5 0 1 0 -1 0", "M6 12.5a0.5 0.5 0 1 0 1 0a0.5 0.5 0 1 0 -1 0", "M8 7.5a0.5 0.5 0 1 0 1 0a0.5 0.5 0 1 0 -1 0") }
    val ChevronDown: ImageVector by lazy { lucide("chevron-down", "m6 9 6 6 6-6") }
    val Pencil: ImageVector by lazy { lucide("pencil", "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z", "m15 5 4 4") }
    val Search: ImageVector by lazy { lucide("search", "m21 21-4.34-4.34", "M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0") }
    val Eye: ImageVector by lazy { lucide("eye", "M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0") }
    val EyeOff: ImageVector by lazy { lucide("eye-off", "M10.733 5.076a10.744 10.744 0 0 1 11.205 6.575 1 1 0 0 1 0 .696 10.8 10.8 0 0 1-1.444 2.49", "M14.084 14.158a3 3 0 0 1-4.242-4.242", "M17.479 17.499a10.75 10.75 0 0 1-15.417-5.151 1 1 0 0 1 0-.696 10.75 10.75 0 0 1 4.446-5.143", "m2 2 20 20") }
    val ChevronUp: ImageVector by lazy { lucide("chevron-up", "m18 15-6-6-6 6") }
    val GripVertical: ImageVector by lazy { lucide("grip-vertical", "M8 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M8 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M8 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M14 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M14 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M14 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0") }
    val Compass: ImageVector by lazy { lucide("compass", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0", "m16.24 7.76-1.804 5.411a2 2 0 0 1-1.265 1.265L7.76 16.24l1.804-5.411a2 2 0 0 1 1.265-1.265z") }
    val SunMedium: ImageVector by lazy { lucide("sun-medium", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", "M12 3v1", "M12 20v1", "M3 12h1", "M20 12h1", "m18.364 5.636-.707.707", "m6.343 17.657-.707.707", "m5.636 5.636.707.707", "m17.657 17.657.707.707") }
    val Contrast: ImageVector by lazy { lucide("contrast", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0", "M12 18a6 6 0 0 0 0-12z") }
    val Smartphone: ImageVector by lazy { lucide("smartphone", "M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2Z", "M12 18h.01") }
}

private fun lucide(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (d in paths) addPath(
            addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }.build()

/** How an icon moves when its button is pressed, in the spirit of lucide's animated icons. */
enum class IconMotion { NONE, SPIN, TWIST_BACK, NUDGE_UP, POP, WIGGLE, TURN_QUARTER }

private val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * An icon that plays [motion] each time [trigger] changes (not on first composition). Transform only, so it
 * never moves layout; skipped when the system's animations are off (reduced motion).
 */
@Composable
fun AnimatedIcon(icon: ImageVector, contentDescription: String?, motion: IconMotion, trigger: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) {
    val context = LocalContext.current
    val reduced = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val rot = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger == 0 || reduced) return@LaunchedEffect
        when (motion) {
            IconMotion.NONE -> {}
            IconMotion.SPIN -> { rot.snapTo(0f); rot.animateTo(180f, tween(420, easing = EaseOut)); rot.snapTo(0f) }
            IconMotion.TURN_QUARTER -> { rot.snapTo(0f); rot.animateTo(90f, tween(260, easing = EaseOut)); rot.snapTo(0f) }
            IconMotion.TWIST_BACK -> rot.animateTo(0f, keyframes { durationMillis = 360; -45f at 120; 8f at 260 })
            IconMotion.NUDGE_UP -> dy.animateTo(0f, keyframes { durationMillis = 300; -4f at 110; 1f at 220 })
            IconMotion.POP -> scale.animateTo(1f, keyframes { durationMillis = 260; 0.8f at 90; 1.12f at 180 })
            IconMotion.WIGGLE -> rot.animateTo(0f, keyframes { durationMillis = 360; -14f at 70; 12f at 160; -6f at 250 })
        }
    }
    Icon(
        icon, contentDescription, tint = tint,
        modifier = modifier.size(size).graphicsLayer {
            rotationZ = rot.value; translationY = dy.value * density; scaleX = scale.value; scaleY = scale.value
        },
    )
}

/** Toolbar button with a lucide icon that animates on every press. */
@Composable
fun LucideButton(icon: ImageVector, contentDescription: String, motion: IconMotion, onClick: () -> Unit, enabled: Boolean = true) {
    var trigger by remember { mutableIntStateOf(0) }
    IconButton(onClick = { trigger++; onClick() }, enabled = enabled) { AnimatedIcon(icon, contentDescription, motion, trigger) }
}
