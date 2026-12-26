package com.haruzakinatari.floatdeck.engine

import com.haruzakinatari.floatdeck.data.EngineChoice

enum class Engine {
    /** Our own windows backed by a virtual display, driven through Shizuku. */
    SHIZUKU,

    /** The phone's native freeform / pop-up windows. */
    SYSTEM,

    /** Android's notification bubbles, which need no root and no helper app. */
    BUBBLES,
}

/** Picks the engine to use, or `null` when the user still has to set one up. */
fun resolveEngine(
    choice: EngineChoice,
    systemSupported: Boolean,
    bubblesReady: Boolean,
): Engine? =
    when (choice) {
        // Movable, resizable windows where the phone can do them, bubbles everywhere else.
        EngineChoice.AUTO -> when {
            systemSupported -> Engine.SYSTEM
            bubblesReady -> Engine.BUBBLES
            else -> null
        }

        EngineChoice.BUBBLES -> if (bubblesReady) Engine.BUBBLES else null

        // SHIZUKU engine is not available in this build (Shizuku disabled).
        EngineChoice.SHIZUKU -> null

        // The user asked for it explicitly; some phones support freeform without reporting it.
        EngineChoice.SYSTEM -> Engine.SYSTEM
    }
