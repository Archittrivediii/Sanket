package org.sanket.app

import android.content.Context
import org.sanket.core.mesh.MeshTransport

/** Release version: the radio as it is. The debug version adds demo tools that must not ship. */
@Suppress("UNUSED_PARAMETER")
internal fun wrapRadio(context: Context, radio: MeshTransport): MeshTransport = radio
