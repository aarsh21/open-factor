package org.openfactor.app

/** Where a program kept its lighter period, and the number workouts from that period were saved with. */
enum class ProgramDeload(val sourceCycle: Int) {
    FIRST(-1),
    LAST(999),
}
