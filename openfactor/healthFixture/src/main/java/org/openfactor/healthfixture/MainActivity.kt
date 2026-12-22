package org.openfactor.healthfixture

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.lifecycle.lifecycleScope
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Test-only external data origin. Never a dependency of the production app. */
class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var seed: Button
    private val required = setOf(
        HealthPermission.getWritePermission(WeightRecord::class),
        HealthPermission.getWritePermission(BodyFatRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
    )
    private val permissions = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (granted.containsAll(required)) writeFixture() else status.text = "Test permissions not granted. No fixture written."
    }
    private val readNutrition = HealthPermission.getReadPermission(NutritionRecord::class)
    private val nutritionPermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (readNutrition in granted) showNutrition() else status.text = "Nutrition access not granted."
    }
    private val readExercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    private val exercisePermission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (readExercise in granted) showWorkouts() else status.text = "Exercise access not granted."
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            text = "TEST DATA ONLY\nExternal-origin Health Connect fixture\n\nSeven dates: today and the previous six days. Today: 72.6 kg, 19% body fat and 4,321 steps. All records are labeled test fixtures and remain in this emulator's Health Connect store."
            textSize = 18f
        }
        seed = Button(this).apply { text = "Write test records"; setOnClickListener {
            lifecycleScope.launch {
                if (HealthConnectClient.getSdkStatus(this@MainActivity) != HealthConnectClient.SDK_AVAILABLE) {
                    status.text = "Health Connect unavailable on this test device."
                } else if (HealthConnectClient.getOrCreate(this@MainActivity).permissionController.getGrantedPermissions().containsAll(required)) writeFixture()
                else permissions.launch(required)
            }
        } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 80, 32, 32)
            addView(status); addView(seed)
            addView(Button(this@MainActivity).apply { text = "Read today's food"; setOnClickListener {
                lifecycleScope.launch {
                    val granted = HealthConnectClient.getOrCreate(this@MainActivity).permissionController.getGrantedPermissions()
                    if (readNutrition in granted) showNutrition() else nutritionPermission.launch(setOf(readNutrition))
                }
            } })
            addView(Button(this@MainActivity).apply { text = "Read today's workouts"; setOnClickListener {
                lifecycleScope.launch {
                    val granted = HealthConnectClient.getOrCreate(this@MainActivity).permissionController.getGrantedPermissions()
                    if (readExercise in granted) showWorkouts() else exercisePermission.launch(setOf(readExercise))
                }
            } })
        })
    }
    /** What any other health app sees after Open Factor shares food. */
    private fun showNutrition() {
        lifecycleScope.launch {
            runCatching {
                val client = HealthConnectClient.getOrCreate(this@MainActivity)
                val day = LocalDate.now().atStartOfDay().let { TimeRangeFilter.between(it, it.plusDays(1)) }
                val total = client.aggregate(AggregateRequest(setOf(NutritionRecord.ENERGY_TOTAL, NutritionRecord.PROTEIN_TOTAL), day))
                val foods = client.readRecords(ReadRecordsRequest(NutritionRecord::class, day)).records
                "FOOD TODAY: %d records\nTotal %.0f kcal, %.1f g protein\n\n".format(foods.size,
                    total[NutritionRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0, total[NutritionRecord.PROTEIN_TOTAL]?.inGrams ?: 0.0) +
                    foods.joinToString("\n") { "${it.name}: %.0f kcal from ${it.metadata.dataOrigin.packageName}".format(it.energy?.inKilocalories ?: 0.0) }
            }.onSuccess { status.text = it }.onFailure { status.text = "Reading failed: ${it.javaClass.simpleName}" }
        }
    }
    /** What any other health app sees after Open Factor shares workouts. */
    private fun showWorkouts() {
        lifecycleScope.launch {
            runCatching {
                val day = LocalDate.now().atStartOfDay().let { TimeRangeFilter.between(it, it.plusDays(1)) }
                val client = HealthConnectClient.getOrCreate(this@MainActivity)
                val total = client.aggregate(AggregateRequest(setOf(ExerciseSessionRecord.EXERCISE_DURATION_TOTAL), day))[ExerciseSessionRecord.EXERCISE_DURATION_TOTAL]
                val sessions = client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, day)).records
                "WORKOUTS TODAY: %d records\nTotal %s s\n\n".format(sessions.size, total?.seconds ?: "no") + sessions.joinToString("\n") {
                    "${it.title}: type ${it.exerciseType}, ${java.time.Duration.between(it.startTime, it.endTime).seconds} s from ${it.metadata.dataOrigin.packageName}"
                }
            }.onSuccess { status.text = it }.onFailure { status.text = "Reading failed: ${it.javaClass.simpleName}" }
        }
    }
    private fun writeFixture() {
        seed.isEnabled = false
        lifecycleScope.launch {
            runCatching {
                val zone = ZoneId.systemDefault()
                val records = (0L..6L).flatMap { offset ->
                    val date = LocalDate.now().minusDays(offset)
                    val at = date.atStartOfDay(zone).plusHours(1)
                    listOf(
                        WeightRecord(at.toInstant(), at.offset, Mass.kilograms(72.6 + offset * .2), Metadata.manualEntry("test-weight:$date", 1)),
                        BodyFatRecord(at.toInstant(), at.offset, Percentage(19.0), Metadata.manualEntry("test-fat:$date", 1)),
                        StepsRecord(at.toInstant(), at.offset, at.plusMinutes(30).toInstant(), at.offset,
                            listOf(4321L, 8210L, 6105L, 9874L, 3120L, 7450L, 5230L)[offset.toInt()], Metadata.autoRecorded(device = Device(type = Device.TYPE_PHONE), clientRecordId = "test-steps:$date", clientRecordVersion = 1L)),
                    )
                }
                HealthConnectClient.getOrCreate(this@MainActivity).insertRecords(records)
            }.onSuccess { status.text = "TEST FIXTURE WRITTEN\n21 records, 7 dates\nToday: 72.6 kg · 19% · 4,321 steps\nOrigin: org.openfactor.healthfixture" }
                .onFailure { status.text = "Test fixture failed: ${it.javaClass.simpleName}: ${it.message}" }
            seed.isEnabled = true
        }
    }
}
