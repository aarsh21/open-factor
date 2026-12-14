package org.openfactor.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * Keeps the active workout's wall-clock instants honest when the device clock is set by hand (or
 * corrected by the network) mid-session. The pure rules live in core ([WallClockAnchor]); this owns
 * the persisted anchor and routes a measured jump to the live [WorkoutCommands], the only writer of
 * workout data. Without a live logger, receivers read the stored workout in the current clock frame
 * ([inCurrentClockFrame]) and the shift is persisted when the logger next attaches.
 *
 * Lock order is always this object, then [WorkoutCommands], then [WorkoutNotifications]; [observe]
 * runs inside notification sync and so never takes this lock.
 */
internal object WorkoutWallClock {
    private const val PREFS = "workout_wall_clock"
    @Volatile private var live: WorkoutCommands? = null

    fun now(context: Context) = WallClockReading(
        System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull(),
    )

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun anchor(context: Context): WallClockAnchor? = prefs(context).run {
        val id = getString("workoutId", null) ?: return null
        WallClockAnchor(id, getLong("offset", 0), getLong("elapsed", 0), getInt("boot", -1).takeIf { it >= 0 })
    }

    private fun save(context: Context, anchor: WallClockAnchor?): Boolean = prefs(context).edit().run {
        if (anchor == null) clear()
        else putString("workoutId", anchor.workoutId).putLong("offset", anchor.offsetMillis)
            .putLong("elapsed", anchor.elapsedMillis).putInt("boot", anchor.bootCount ?: -1)
    }.commit()

    /** Workout whose anchor this process already checked: a running process cannot change boots. */
    @Volatile private var observedId: String? = null

    /** Each published active workout: keeps the anchor, or starts one for a new workout or boot. */
    fun observe(context: Context, active: Workout?) {
        val id = active?.id
        // Typed values publish on every key; after the first check this costs nothing.
        if (id != null && id == observedId) return
        val saved = anchor(context)
        val next = saved.refreshedFor(id, now(context))
        if (next == saved || save(context, next)) observedId = id
    }

    /** The logger's commands while an activity owns them; a clock change goes straight to them. */
    @Synchronized fun attach(context: Context, commands: WorkoutCommands) {
        live = commands
        // The clock may have been set while no logger was alive (or the broadcast never came).
        reconcile(context, commands)
    }

    @Synchronized fun detach(commands: WorkoutCommands) {
        if (live === commands) live = null
    }

    @Synchronized private fun reconcile(context: Context, commands: WorkoutCommands) {
        val active = commands.data.value.active ?: return
        val now = now(context)
        val shift = anchor(context)?.pendingShift(active.id, now) ?: return
        // Anchor first: a crash between the two loses one correction instead of applying it twice.
        if (!save(context, now.anchorFor(active.id))) return
        runPersistenceAction { commands.shiftActiveWallClock(active.id, shift) }
    }

    /** ACTION_TIME_CHANGED, on the main thread. False when the caller must handle it without a logger. */
    @Synchronized fun applyToLiveLogger(context: Context): Boolean {
        val commands = live ?: return false
        reconcile(context, commands)
        return true
    }

    val hasLiveLogger: Boolean get() = live != null

    /**
     * Runs [block] with the active workout as it reads now: the live logger's, else the stored one (no
     * history read), shifted by any clock change not yet persisted. Without a live logger this reads
     * storage, so call it off the main thread; holding the lock keeps a logger from attaching midway.
     */
    @Synchronized fun <T> withCurrentActive(context: Context, block: (Workout?) -> T): T {
        val commands = live
        val active = if (commands != null) commands.data.value.active else WorkoutStore(context).loadActive()
        return block(active?.inCurrentClockFrame(anchor(context), now(context)))
    }
}
