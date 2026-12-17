package org.sanket.app

import android.app.Application
import org.sanket.app.relay.RelayNode

class SanketApp : Application() {
    val node by lazy { RelayNode(this) }
}
