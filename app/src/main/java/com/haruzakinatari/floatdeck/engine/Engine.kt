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
    shizukuReady: Boolean,
    systemSupported: Boolean,
    bubblesReady: Boolean,
): Engine? =
    when (choice) {
        // Movable, resizable windows where the phone can do them, bubbles everywhere else.
        EngineChoice.AUTO -> when {
            shizukuReady -> Engine.SHIZUKU
            systemSupported -> Engine.SYSTEM
            bubblesReady -> Engine.BUBBLES
            else -> null
        }

        EngineChoice.BUBBLES -> if (bubblesReady) Engine.BUBBLES else null

        EngineChoice.SHIZUKU -> if (shizukuReady) Engine.SHIZUKU else null

        // The user asked for it explicitly; some phones support freeform without reporting it.
        EngineChoice.SYSTEM -> Engine.SYSTEM
    }
