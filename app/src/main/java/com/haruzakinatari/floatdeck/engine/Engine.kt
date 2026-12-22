package com.haruzakinatari.floatdeck.engine

import com.haruzakinatari.floatdeck.data.EngineChoice

enum class Engine {
    /** Our own windows backed by a virtual display, driven through Shizuku. */
    SHIZUKU,

    /** The phone's native freeform / pop-up windows. */
    SYSTEM,
}

/** Picks the engine to use, or `null` when the user still has to set one up. */
fun resolveEngine(choice: EngineChoice, shizukuReady: Boolean, systemSupported: Boolean): Engine? =
    when (choice) {
        EngineChoice.AUTO -> when {
            shizukuReady -> Engine.SHIZUKU
            systemSupported -> Engine.SYSTEM
            else -> null
        }

        EngineChoice.SHIZUKU -> if (shizukuReady) Engine.SHIZUKU else null

        // The user asked for it explicitly; some phones support freeform without reporting it.
        EngineChoice.SYSTEM -> Engine.SYSTEM
    }
