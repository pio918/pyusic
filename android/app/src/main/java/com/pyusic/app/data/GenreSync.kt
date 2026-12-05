package com.pyusic.app.data

import com.pyusic.app.AppGraph
import kotlinx.coroutines.sync.Mutex

/** Looks up artist genres in small rounds until none is pending (or the network fails). Only one run at a time. */
object GenreSyncRunner {
    private val lock = Mutex()

    /** Returns how many artists got a genre. A no-op when the setting is off (the core answers `pending = 0`). */
    suspend fun run(maxRounds: Int = 6): Int {
        if (!lock.tryLock()) return 0
        try {
            var total = 0
            repeat(maxRounds) {
                val r = AppGraph.repository.genresResolve(8).getOrNull() ?: return total
                total += r.resolved + r.notFound
                if (r.pending == 0 || r.stopped || (r.resolved + r.notFound) == 0) return total
            }
            return total
        } finally { lock.unlock() }
    }
}
