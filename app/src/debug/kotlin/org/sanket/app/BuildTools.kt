package org.sanket.app

import android.content.Context
import org.sanket.app.debug.LinePositionSetting
import org.sanket.app.debug.NeighbourFilter
import org.sanket.core.mesh.MeshTransport

private var setting: LinePositionSetting? = null

@Synchronized
fun linePositionSetting(context: Context) =
    setting ?: LinePositionSetting(context.applicationContext).also { setting = it }

/** Debug version: adds the demo neighbour filter, which is off until someone sets a position. */
internal fun wrapRadio(context: Context, radio: MeshTransport): MeshTransport {
    val setting = linePositionSetting(context)
    return NeighbourFilter(radio) { setting.position }
}
