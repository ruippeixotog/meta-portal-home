package net.ruippeixotog.metaportalhome.core.sources

import kotlinx.coroutines.flow.StateFlow

enum class Status {
    CONNECTING,
    ONLINE,
    OFFLINE,
    SIGN_IN,
}

/**
 * Somewhere the dashboard reads from. To add one:
 * 1. Describe its settings as a `SourceConfig`, and say in `ConfigParser` which widgets use it.
 * 2. Write its class in this package, with sample data in `Demo.kt`.
 * 3. Create it in the app's `Engine.create`. If it has a sign-in, add it to `SourceConfig.account`.
 *
 * Widgets get it from `Engine.source`. The assistant knows it once `AssistantTools` has a tool for
 * it.
 */
interface Source {
    /** Null for a source without a sign-in. */
    val status: StateFlow<Status>?
        get() = null

    /** Keeps the source up to date, for as long as it runs. */
    suspend fun run() {}
}
