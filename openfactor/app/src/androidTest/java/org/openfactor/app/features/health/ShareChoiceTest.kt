package org.openfactor.app

import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercise the actual permission launcher, saved state and sharer with a controlled provider. */
class ShareChoiceTest {
    @get:Rule val compose = createComposeRule()
    @Volatile private var grants = HealthConnectAction.SHARE_FOOD.permissions
    @Volatile private var settingsOpened = false
    @Volatile private var blockNextCheck = false
    private var visible by mutableStateOf(true)
    private lateinit var choice: ShareChoice
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun startActivity(intent: Intent) {
            check(intent.action == HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
            settingsOpened = true
        }
    }
    private val registry = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, grants)
            }
        }
    }
    private val file = File(context.cacheDir, "consent-${newId()}.json")
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val access = object : PermissionController {
        override suspend fun getGrantedPermissions(): Set<String> {
            if (blockNextCheck) {
                blockNextCheck = false
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
            }
            return grants
        }
        override suspend fun revokeAllPermissions() = error("Unexpected revocation")
    }
    private val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader,
        arrayOf(HealthConnectClient::class.java)) { _, method, _ ->
        when (method.name) {
            "getPermissionController" -> access
            "deleteRecords" -> Unit
            "insertRecords" -> {
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
                null
            }
            else -> error("Unexpected provider operation ${method.name}")
        }
    } as HealthConnectClient
    private val sharer = HealthSharers.food(
        HealthConnectTransfers({ HealthConnectAvailability.AVAILABLE }, { client }), ShareStore(file), { 1L },
    )
    private fun display(log: NutritionLog = NutritionLog()): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            if (visible) CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry, LocalContext provides context) {
                choice = rememberShareChoice(sharer, log)
            }
        }
        return restoration
    }

    @After fun cleanup() {
        release.countDown()
        file.delete()
    }

    @Test fun switchingOffDuringTheFirstWriteSurvivesLeavingThePage() {
        val serving = FoodServing("roti", "Roti", FoodKind.RECIPE, "", Nutrients(List(Nutrient.entries.size) { 10.0 }), 80.0, null)
        display(NutritionLog(entries = listOf(FoodEntry("id", LocalDate.now(), Meal.LUNCH, serving, System.currentTimeMillis()))))
        compose.runOnIdle { choice.choose(true) }
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        compose.runOnIdle {
            assertTrue(choice.on)
            choice.choose(false)
            visible = false
        }
        compose.waitForIdle()
        release.countDown()
        compose.waitUntil(5_000) { !sharer.status.value.ledger.enabled }
        assertFalse(ShareStore(file).load().enabled)
    }

    private fun refusedTwice(): StateRestorationTester {
        grants = emptySet()
        val restoration = display()
        repeat(2) { compose.runOnIdle { choice.allow() } }
        compose.runOnIdle { assertTrue(choice.refused) }
        return restoration
    }

    private fun checkEnabled() {
        compose.waitUntil(5_000) { sharer.status.value.ledger.cleared }
        compose.runOnIdle { assertTrue(choice.on) }
        assertTrue(ShareStore(file).load().enabled)
    }

    @Test fun accessGrantedElsewhereDoesNotReopenSettingsAfterTwoRefusals() {
        refusedTwice()
        grants = HealthConnectAction.SHARE_FOOD.permissions
        compose.runOnIdle { choice.choose(true) }
        checkEnabled()
        assertFalse(settingsOpened)
    }

    @Test fun aSettingsGrantIsCheckedAfterRecreationOnAnAlreadyResumedScreen() {
        val restoration = refusedTwice()
        compose.runOnIdle { choice.allow() }
        compose.waitUntil(5_000) { settingsOpened }
        grants = HealthConnectAction.SHARE_FOOD.permissions
        restoration.emulateSavedInstanceStateRestore()
        checkEnabled()
    }

    @Test fun anInterruptedSettingsCheckRestartsAfterRecreation() {
        val restoration = refusedTwice()
        compose.runOnIdle { choice.allow() }
        compose.waitUntil(5_000) { settingsOpened }
        grants = HealthConnectAction.SHARE_FOOD.permissions
        blockNextCheck = true
        restoration.emulateSavedInstanceStateRestore()
        assertTrue(entered.await(5, TimeUnit.SECONDS))
        restoration.emulateSavedInstanceStateRestore()
        checkEnabled()
        release.countDown()
    }
}
