package org.openfactor.app

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import org.json.JSONObject

/** What someone wants their weight to do. */
enum class BodyAim { LOSE, HOLD, GAIN }

/**
 * How a day is spent apart from walking and workouts, which are counted on their own. [level] is what it uses as a
 * multiple of resting energy. docs/open-factor/CALORIE-GOALS.md says where each comes from.
 */
enum class DayKind(val level: Double) { SITTING(1.3), STANDING(1.45), LABOUR(1.8) }

/** What a body uses in a day, in parts that add up to the total as they are shown. */
data class EnergyNeed(val rest: Int, val day: Int, val walking: Int, val training: Int) {
    val total: Int get() = rest + day + walking + training
}

/** A goal, with everything it was worked out from. [change] is what is taken off or added for the pace. */
data class CalorieGoal(val need: EnergyNeed, val change: Int, val protein: Int) {
    val kcal: Int get() = need.total + change
}

/** One grown-up's numbers, and what can sensibly be planned from them. Ask [fits] before trusting what somebody typed. */
data class GoalPlanner(
    val weightKg: Double, val heightCm: Double, val age: Int, val gender: ProfileGender,
    val day: DayKind, val steps: Int, val workouts: Int,
) {
    val need: EnergyNeed = run {
        val rest = restingKcal()
        EnergyNeed(rest.tens(), (rest * (day.level - 1)).tens(), (walkedKm(steps, heightCm) * WALKING * weightKg).tens(), (workouts * WORKOUT * weightKg / 7).tens())
    }

    /** Mifflin–St Jeor. Between the two constants for someone who would rather not say. */
    private fun restingKcal() = 10 * weightKg + 6.25 * heightCm - 5 * age + when (gender) { ProfileGender.MAN -> 5.0; ProfileGender.WOMAN -> -161.0; else -> -78.0 }

    /** Below this a plan belongs with a doctor or dietitian. */
    val least: Int = when (gender) { ProfileGender.MAN -> 1500; ProfileGender.WOMAN -> NutritionGoals.MIN_GOAL_KCAL; else -> 1350 }

    /** Under this a weight is too low for the height, whichever way it is going. */
    val lightest: Double get() = LEAST_BMI * heightCm * heightCm / 10_000

    /** False for the few whose day comes to more than a goal can be. */
    val workable: Boolean get() = need.total <= NutritionGoals.MAX_GOAL_KCAL

    /** The weights that can be aimed for, from and to a whole kilogram or pound: never one too low for this height, never further than a plan can see. */
    fun targets(aim: BodyAim, pounds: Boolean): ClosedFloatingPointRange<Double>? {
        val (from, to) = when (aim) {
            BodyAim.HOLD -> return null
            BodyAim.LOSE -> maxOf(lightest, weightKg * .65) to weightKg - 1
            BodyAim.GAIN -> maxOf(lightest, weightKg + 1).let { it to maxOf(it + 5, weightKg * 1.3) }
        }
        val unit = if (pounds) KG_PER_LB else 1.0
        return (ceil(maxOf(from, WEIGHTS.start) / unit - 1e-9) * unit..floor(minOf(to, WEIGHTS.endInclusive) / unit + 1e-9) * unit).takeIf { !it.isEmpty() }
    }

    /** The paces on offer, slowest first. One that would ask for too little food, or too much at once, is not among them, nor one the limits of a goal would turn into another. */
    fun paces(aim: BodyAim, pounds: Boolean): List<Double> {
        if (targets(aim, pounds) == null) return emptyList()
        val steps = if (pounds) listOf(.5, 1.0, 1.5, 2.0).map { it * KG_PER_LB } else listOf(.25, .5, .75, 1.0)
        return if (aim == BodyAim.LOSE) steps.filter { it <= weightKg * .0101 && need.total + perDay(-it) >= least }
        else steps.take(2).filter { it <= weightKg * .0075 }.ifEmpty { steps.take(1) }.filter { need.total + perDay(it) in NutritionGoals.MIN_GOAL_KCAL..NutritionGoals.MAX_GOAL_KCAL }
    }

    /** The one [wanted], as near as can be offered. Without a wish: brisk enough to notice, slow enough to keep. */
    fun pace(aim: BodyAim, pounds: Boolean, wanted: Double?): Double? {
        val offered = paces(aim, pounds)
        return if (wanted != null) offered.minByOrNull { abs(it - wanted) }
        else if (aim == BodyAim.LOSE) offered.lastOrNull { it <= weightKg * .0075 && it < .6 } ?: offered.firstOrNull() else offered.firstOrNull()
    }

    fun target(aim: BodyAim, pounds: Boolean, wanted: Double?): Double? = targets(aim, pounds)?.let { (wanted ?: if (aim == BodyAim.LOSE) weightKg * .93 else weightKg * 1.05).coerceIn(it) }

    /** False when losing or gaining was asked for and there is nothing that could be planned. The goal then holds the weight. */
    fun can(aim: BodyAim, pounds: Boolean): Boolean = aim == BodyAim.HOLD || paces(aim, pounds).isNotEmpty()

    fun goal(aim: BodyAim, paceKg: Double?): CalorieGoal {
        val change = when (aim) { BodyAim.HOLD -> 0; BodyAim.LOSE -> perDay(-(paceKg ?: 0.0)); BodyAim.GAIN -> perDay(paceKg ?: 0.0) }
        // The app sets no goal below its lowest, even for a small body that uses less.
        val kcal = (need.total + change).coerceIn(NutritionGoals.MIN_GOAL_KCAL, NutritionGoals.MAX_GOAL_KCAL)
        return CalorieGoal(need, kcal - need.total, protein(aim))
    }

    /** Protein goes with the body that uses it, so a high weight counts only up to a point. */
    fun protein(aim: BodyAim): Int {
        val counted = minOf(weightKg, 25 * heightCm * heightCm / 10_000)
        val each = when { workouts > 0 -> 1.6; aim == BodyAim.LOSE -> 1.2; else -> 1.0 }
        return (counted * each / 5).roundToInt() * 5
    }

    /** How fast [kcal] a day moves the weight the way of [aim], in kilograms a week. Below zero it goes the other way. */
    fun paceOf(aim: BodyAim, kcal: Int): Double = when (aim) { BodyAim.HOLD -> 0; BodyAim.LOSE -> need.total - kcal; BodyAim.GAIN -> kcal - need.total } * 7 / KCAL_PER_KG

    private fun perDay(paceKg: Double) = (paceKg * KCAL_PER_KG / 7).tens()

    companion object {
        const val KG_PER_LB = 1 / 2.2046226218
        private const val KCAL_PER_KG = 7700.0
        /** Above resting, per kilogram and kilometre on level ground. */
        private const val WALKING = .5
        /** Above sitting, per kilogram, for about an hour of lifting with its rests. */
        private const val WORKOUT = 2.5
        const val LEAST_BMI = 18.5
        const val ADULT = 18
        const val STEPS = 8000
        /** What the equations were made for, with room to spare. Beyond it is a slip of the thumb, or somebody they would get wrong. */
        val WEIGHTS = 30.0..300.0
        val HEIGHTS = 120.0..230.0

        fun fits(weightKg: Double, heightCm: Double, age: Int) = weightKg in WEIGHTS && heightCm in HEIGHTS && age >= ADULT

        fun walkedKm(steps: Int, heightCm: Double) = steps * heightCm * .414 / 100_000
        private fun Double.tens() = (this / 10).roundToInt() * 10
    }
}

/** The day [target] is reached if every week goes to plan. */
fun arrival(from: Double, target: Double, paceKg: Double, today: LocalDate): LocalDate = today.plusDays(ceil(abs(from - target) / paceKg * 7 - 1e-6).toLong())

/** Kept beside the goal it led to, so the goal can be worked out again as the weight moves. */
data class BodyPlan(
    val aim: BodyAim, val fromKg: Double, val heightCm: Double, val bornIn: Int, val day: DayKind, val steps: Int, val workouts: Int,
    val targetKg: Double? = null, val paceKg: Double? = null,
) {
    init {
        require(fromKg in 1.0..1000.0 && heightCm in 30.0..300.0 && bornIn in 1880..2200 && steps in 0..100_000 && workouts in 0..14) { "Check the goal" }
        require((targetKg == null || targetKg in 1.0..1500.0) && (paceKg == null || paceKg > 0 && paceKg <= 2)) { "Check the goal" }
    }

    fun planner(weightKg: Double, gender: ProfileGender, today: LocalDate) = GoalPlanner(weightKg, heightCm, today.year - bornIn, gender, day, steps, workouts)

    fun json(): JSONObject = JSONObject().put("aim", aim.name).put("fromKg", fromKg).put("heightCm", heightCm).put("bornIn", bornIn)
        .put("day", day.name).put("steps", steps).put("workouts", workouts).put("targetKg", targetKg).put("paceKg", paceKg)

    companion object {
        /** A plan from a newer version that this one cannot read is left out; the goal itself stays. */
        fun decode(json: JSONObject): BodyPlan? = runCatching {
            BodyPlan(BodyAim.valueOf(json.getString("aim")), json.getDouble("fromKg"), json.getDouble("heightCm"), json.getInt("bornIn"),
                DayKind.valueOf(json.getString("day")), json.getInt("steps"), json.getInt("workouts"),
                if (json.isNull("targetKg")) null else json.getDouble("targetKg"), if (json.isNull("paceKg")) null else json.getDouble("paceKg"))
        }.getOrNull()
    }
}

/** The protein is what the plan came to, rather than a number someone typed or took away. */
private val NutritionGoals.proteinIsPlanned: Boolean get() = plan != null && protein == GoalPlanner(plan.fromKg, plan.heightCm, GoalPlanner.ADULT, ProfileGender.UNSPECIFIED, plan.day, plan.steps, plan.workouts).protein(plan.aim)

/** These goals once nothing is worked out any more. What someone typed stays. */
fun NutritionGoals.withoutPlan() = if (plan == null) this else copy(kcal = null, protein = protein.takeUnless { proteinIsPlanned }, plan = null)

/** A weight has to move this far before a goal is worth changing. Below it is water and breakfast. */
private const val WORTH_CHANGING_KG = 2.0

/**
 * The goal for the weight someone has now, when it is no longer the one they set. Null while the old one still fits.
 * Staying the same weight is never asked again: a goal that went up with the weight would be the opposite of staying.
 */
fun AppData.goalForNow(today: LocalDate = LocalDate.now()): NutritionGoals? = goalRevision(today)?.proposed

data class GoalRevision(val original: NutritionGoals, val proposed: NutritionGoals, val day: LocalDate) {
    val maintenance get() = proposed.plan?.aim == BodyAim.HOLD
}

/** Reject a stale offer if a new reading, manual override or changed plan superseded it. */
fun WorkoutCommands.acceptGoalRevision(offer: GoalRevision, today: LocalDate = LocalDate.now()): Boolean = withSnapshot {
    if (it.goalRevision(today) != offer) false else {
        saveNutritionGoals(offer.proposed)
        true
    }
}

fun AppData.goalRevision(today: LocalDate): GoalRevision? {
    val plan = nutrition.goals.plan?.takeIf { it.aim != BodyAim.HOLD } ?: return null
    val now = scaleWeights.filter { it.date <= today }.maxWithOrNull(compareBy<ScaleWeightRecord> { it.date }.thenBy { it.healthConnectOrigin == null })?.weightKg ?: return null
    val there = plan.targetKg?.let { if (plan.aim == BodyAim.LOSE) now <= it else now >= it } == true
    if (!there && abs(now - plan.fromKg) < WORTH_CHANGING_KG) return null
    if (!GoalPlanner.fits(now, plan.heightCm, today.year - plan.bornIn)) return null
    val planner = plan.planner(now, onboarding.gender, today).takeIf { it.workable } ?: return null
    val aim = if (there || !planner.can(plan.aim, preferences.pounds)) BodyAim.HOLD else plan.aim
    val pace = planner.pace(aim, preferences.pounds, plan.paceKg)
    val goal = planner.goal(aim, pace)
    val proposed = nutrition.goals.copy(kcal = goal.kcal, protein = if (nutrition.goals.proteinIsPlanned) goal.protein else nutrition.goals.protein, plan = plan.copy(aim = aim, fromKg = now, paceKg = pace, targetKg = plan.targetKg.takeIf { aim != BodyAim.HOLD }))
    return GoalRevision(nutrition.goals, proposed, today)
}
