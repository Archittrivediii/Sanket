package org.sanket.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.sanket.app.ai.Assistant
import org.sanket.app.location.LastPosition
import org.sanket.app.relay.RelayNode
import org.sanket.app.trust.TrustStore

class SanketApp : Application() {
    val trust by lazy { TrustStore(this) }
    val node by lazy { RelayNode(this, trust) }
    val assistant by lazy { Assistant(this, scope) }
    val position by lazy { LastPosition(this) }

    /** For work that must finish even if the person leaves the screen, such as saving an SOS. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
