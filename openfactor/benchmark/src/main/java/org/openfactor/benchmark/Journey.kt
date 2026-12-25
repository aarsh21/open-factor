package org.openfactor.benchmark

/** What someone does in the gym and in the kitchen. [way] leads to the page; only the named [actions] of [steps] are timed. */
internal enum class Journey(val actions: List<String>, val way: App.() -> Unit = {}, val steps: App.() -> Unit) {
    TABS(listOf("first dashboard", "first food", "first exercises", "again workout", "again dashboard", "again food", "again exercises"), steps = {
        tap(App.TAB_DASHBOARD, "first dashboard", 1_500)
        tap(App.TAB_FOOD, "first food", 1_500)
        tap(App.TAB_EXERCISES, "first exercises", 1_500)
        repeat(2) {
            tap(App.TAB_WORKOUT, "again workout")
            tap(App.TAB_DASHBOARD, "again dashboard")
            tap(App.TAB_FOOD, "again food")
            tap(App.TAB_EXERCISES, "again exercises")
        }
    }),

    WORKOUT(listOf("start workout", "open keypad", "type set", "log set", "finish workout"), steps = {
        findPart("Start Synthetic template").let { place -> act("start workout", 1_500) { click(place) } }
        findPart(" set 1 weight").let { place -> act("open keypad", 1_000) { click(place) } }
        val six = find("6"); val zero = find("0"); val delete = find("Delete")
        act("type set") { listOf(six, zero, delete, zero, delete, six).forEach { click(it); pause(140) } }
        tap("Log set", "log set", 1_000)
        go("Finish")
        go("Skip effort rating")
        tap("Finish", "finish workout", 2_000)
        go("Done")
    }),

    FOOD(listOf("previous day", "open food search", "type food", "log food", "food done"), way = { go(App.TAB_FOOD); pause(1_500) }, steps = {
        tap("Previous day", "previous day")
        tap("Next day", "previous day")
        tap("Log snacks", "open food search", 1_500)
        go("Search foods")
        type("paneer", "type food")
        findPart("Log ").let { place -> repeat(2) { act("log food", 1_000) { click(place) } } }
        tap("Done", "food done", 1_000)
    }),

    EXERCISES(listOf("scroll exercises", "type exercise", "open exercise"), way = { go(App.TAB_EXERCISES) }, steps = {
        fling("scroll exercises")
        fling("scroll exercises", up = true, times = 6)
        go("Search exercises")
        type("bench press", "type exercise")
        back()
        findPart("Barbell Bench Press").let { place -> act("open exercise", 1_500) { click(place) } }
    }),

    HISTORY(listOf("open history", "scroll history", "open workout"), steps = {
        tap("Workout history", "open history", 1_500)
        fling("scroll history", 8)
        pause(1_500) // A tap while the list still moves only stops it.
        findPart("Open Synthetic ").let { place -> act("open workout", 1_500) { click(place) } }
        find("Workout complete")
    }),

    DASHBOARD(listOf("scroll dashboard", "change period"), way = { go(App.TAB_DASHBOARD) }, steps = {
        tap("Month", "change period")
        tap("Week", "change period")
        fling("scroll dashboard", 6)
        fling("scroll dashboard", 6, up = true)
    }),

    PHOTOS(listOf("open photos", "scroll photos"), way = { go(App.TAB_DASHBOARD); reach("Progress photos") }, steps = {
        tap("Progress photos", "open photos", 2_500)
        fling("scroll photos", 6)
    }),
}
