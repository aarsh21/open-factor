package org.openfactor.app

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import java.time.LocalDate

private val BodyPages = listOf("Weight", "Measurements", "Photos")

@Composable
fun BodyDataScreen(
    data: AppData,
    tab: Int,
    onTab: (Int) -> Unit,
    onBack: () -> Unit,
    onWeight: (String) -> Unit,
    onMeasurements: (String) -> Unit,
    onPhotos: (String) -> Unit,
    onTakePhoto: (PhotoPosition) -> Unit,
    photoStore: ProgressPhotoStore,
    onCharts: () -> Unit,
) {
    val pages = rememberPagerState(tab) { BodyPages.size }
    LaunchedEffect(tab) { if (pages.currentPage != tab) pages.scrollToPage(tab) }
    LaunchedEffect(pages) { snapshotFlow { pages.settledPage }.drop(1).collect(onTab) }
    Column(Modifier.fillMaxSize()) {
        PageHeading("Body data", onBack) {
            val page = pages.currentPage
            if (page == 2 && data.preferences.photoPositions().isNotEmpty()) RoundAction(Icons.Rounded.AddPhotoAlternate, "Add photos from your library") { onPhotos("") }
            if (page == 0 && data.scaleWeights.isNotEmpty() || page == 1 && data.bodyMeasurements.isNotEmpty()) RoundAction(Icons.Rounded.ShowChart, "View charts", onCharts)
        }
        PageTabs(BodyPages, pages)
        HorizontalPager(pages, Modifier.weight(1f)) { page ->
            when (page) {
                2 -> ProgressPhotoHistory(data.progressPhotos, data.preferences.photoPositions(), photoStore, onTakePhoto, onPhotos)
                1 -> MeasurementHistory(data, onMeasurements)
                else -> WeightHistory(data, onWeight)
            }
        }
    }
}

@Composable
fun ScaleWeightEditor(
    record: ScaleWeightRecord?,
    pounds: Boolean,
    onBack: () -> Unit,
    onSave: (ScaleWeightRecord) -> Unit,
    onDelete: () -> Unit,
) {
    val id = rememberSaveable { record?.id ?: newId() }
    val feel = LocalFeel.current
    var date by rememberSaveable { mutableStateOf((record?.date ?: LocalDate.now()).toString()) }
    var inputPounds by rememberSaveable { mutableStateOf(pounds) }
    var weight by rememberSaveable {
        mutableStateOf(record?.weightKg?.bodyWeightNumber(inputPounds, 6) ?: "")
    }
    var fat by rememberSaveable { mutableStateOf(record?.bodyFatPercent?.bodyNumber(6) ?: "") }
    var error by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val parsedWeight = weight.bodyDecimal()?.let { if (inputPounds) it / 2.2046226218 else it }
    val weightValid = parsedWeight != null && parsedWeight > 0 && parsedWeight <= 5000
    val fatValid = fat.isBlank() || fat.bodyDecimal()?.let { it in 0.0..100.0 } == true
    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeading(
            if (record == null) "Log weight" else "Weight",
            onBack,
            actions = {
                if (record != null)
                    IconButton({ deleting = true }) {
                        Icon(Icons.Rounded.DeleteOutline, "Delete weight")
                    }
            },
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigNumberField(weight, { weight = it; error = "" }, "Weight", Modifier.weight(1f), focusNow = record == null)
                SegmentedChoice(listOf(false to "kg", true to "lb"), inputPounds, { usePounds ->
                    if (parsedWeight != null) weight = parsedWeight.bodyWeightNumber(usePounds, 6)
                    inputPounds = usePounds
                    error = ""
                }, Modifier.width(112.dp))
            }
            if (weight.isNotBlank() && !weightValid) Text("Enter a positive weight (at most 5000 kg).", color = MaterialTheme.colorScheme.error)
            BodyDateField(date, { date = it; error = "" })
            BodyNumberField(
                fat,
                {
                    fat = it
                    error = ""
                },
                "Body fat (optional)",
                "%",
                !fatValid,
                "Enter 0–100%, or leave blank.",
            )
        }
        BodySaveFooter(error) {
            runCatching {
                    require(weightValid) { "Enter a positive weight (at most 5000 kg)." }
                    require(fatValid) { "Body fat must be 0–100%, or blank." }
                    // Preserve the exact stored value when an existing entry is saved unchanged.
                    val kg =
                        if (
                            record != null &&
                                weight == record.weightKg.bodyWeightNumber(inputPounds, 6)
                        )
                            record.weightKg
                        else requireNotNull(parsedWeight)
                    val percent =
                        if (fat.isBlank()) null
                        else if (
                            record?.bodyFatPercent != null &&
                                fat == record.bodyFatPercent?.bodyNumber(6)
                        )
                            record.bodyFatPercent
                        else fat.bodyDecimal()
                    onSave(ScaleWeightRecord(id, LocalDate.parse(date), kg, percent))
                    feel.play(Touch.LOGGED)
                }
                .onFailure { error = it.message ?: "Could not save weight" }
        }
    }
    if (deleting)
        ConfirmDialog(
            "Delete weigh-in?",
            "This removes only this dated weight and its body fat value.",
            "Delete",
            { deleting = false },
            {
                runCatching(onDelete).onFailure { error = it.message ?: "Could not delete weight" }
                deleting = false
            },
        )
}
