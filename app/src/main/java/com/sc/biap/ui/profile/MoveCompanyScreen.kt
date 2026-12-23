/**
 * @file MoveCompanyScreen.kt
 * @description Owner only: the one-time company move (stage 1 of buyers-and-companies).
 *   Explains it in plain words, copies with progress, shows old/new counts per collection,
 *   and only then offers Finish. Stop gives up and unfreezes the old layout.
 *
 * [TABLE OF CONTENTS]
 * 1. IMPORTS
 * 2. STATE
 * 3. SCREEN
 */
package com.sc.biap.ui.profile

// #region 1. Imports
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.company.CompanyMove
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.ui.auth.AuthErrorLine
import com.sc.biap.ui.components.DangerDialog
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.ScreenScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
// #endregion

// #region 2. State
sealed interface MoveState {
    data object Loading : MoveState
    data class Ready(val interrupted: Boolean) : MoveState
    data class Copying(val done: Int, val total: Int) : MoveState
    data class Checked(val counts: List<CompanyMove.Count>) : MoveState
    data object Finishing : MoveState
    data object Done : MoveState
    data class Failed(val message: String) : MoveState
}

class MoveCompanyViewModel : ViewModel() {
    private val _state = MutableStateFlow<MoveState>(MoveState.Loading)
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = runCatching { MoveState.Ready(CompanyMove.inProgress()) }
                .getOrElse { MoveState.Failed("Could not reach the company. Check the internet and try again.") }
        }
    }

    private fun failed(cause: Throwable, message: String): MoveState {
        android.util.Log.w("MoveCompany", message, cause)
        return MoveState.Failed(message)
    }

    fun copy() = viewModelScope.launch {
        _state.value = MoveState.Copying(0, CompanyMove.COLLECTIONS.size)
        _state.value = runCatching {
            MoveState.Checked(CompanyMove.copy { done, total -> _state.value = MoveState.Copying(done, total) })
        }.getOrElse { failed(it, "The copy stopped part-way. Nothing is lost. Check your connection and try again.") }
    }

    fun finish() = viewModelScope.launch {
        _state.value = MoveState.Finishing
        _state.value = runCatching {
            val counts = CompanyMove.check()
            if (CompanyMove.allMatch(counts)) {
                CompanyMove.finish()
                MoveState.Done
            } else {
                MoveState.Checked(counts)
            }
        }.getOrElse { failed(it, "Could not finish the move. Check your connection and try again.") }
    }

    fun stop() = viewModelScope.launch {
        _state.value = runCatching {
            CompanyMove.stop()
            MoveState.Ready(interrupted = false)
        }.getOrElse { failed(it, "Could not stop the move. Check your connection and try again.") }
    }
}
// #endregion

// #region 3. Screen
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoveCompanyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoveCompanyViewModel = viewModel { MoveCompanyViewModel() }
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmFinish by remember { mutableStateOf(false) }
    if (confirmFinish) {
        DangerDialog(
            title = "Finish the move?",
            body = "Every phone switches to the new place at once. Phones on an old version can then only look. The old copy stays as a backup.",
            verb = "Finish move",
            onDismiss = { confirmFinish = false },
            onConfirm = {
                confirmFinish = false
                viewModel.finish()
            }
        )
    }
    ScreenScaffold(
        maxContentWidth = FormMaxWidth,
        title = "Company move",
        onBack = onBack,
        modifier = modifier
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(AtelierSpacing.Base),
            verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
        ) {
            when (val s = state) {
                MoveState.Loading, MoveState.Finishing -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }

                is MoveState.Ready -> {
                    Text(
                        "This prepares your company for buyer logins. Your records are copied to a new " +
                            "place, counted, and then used from there. Nothing is deleted: the old copy " +
                            "stays as a backup.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Before you start: update the app on every phone your team uses. After the move, " +
                            "phones on the old version can still look at the catalogue, but their changes " +
                            "will not be saved. While copying (about a minute), nobody can save changes.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (s.interrupted) {
                        Text(
                            "A move was started and not finished. Continue it, or stop to go back to normal.",
                            style = MaterialTheme.typography.bodyMediumEmphasized
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                            Button(shapes = ButtonDefaults.shapes(), onClick = { viewModel.copy() }) { Text("Continue") }
                            FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { viewModel.stop() }) { Text("Stop and go back") }
                        }
                    } else {
                        Button(shapes = ButtonDefaults.shapes(), onClick = { viewModel.copy() }) { Text("Start the move") }
                    }
                }

                is MoveState.Copying -> {
                    Text("Copying part ${s.done} of ${s.total}. Keep the app open.", style = MaterialTheme.typography.bodyMedium)
                    LinearWavyProgressIndicator(progress = { s.done / s.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                }

                is MoveState.Checked -> {
                    val ok = CompanyMove.allMatch(s.counts)
                    Text(
                        if (ok) "Every record was copied. Check the numbers, then finish." else "Some records are missing from the copy. Try again.",
                        style = MaterialTheme.typography.bodyMediumEmphasized
                    )
                    Card(
                        shape = AtelierShapes.CornerLarge,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(AtelierSpacing.Base), verticalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            s.counts.forEach { c ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(c.collection, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${c.old} → ${c.new}" + if (c.ok) "" else " (different)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (c.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                        if (ok) {
                            Button(shapes = ButtonDefaults.shapes(), onClick = { confirmFinish = true }) { Text("Finish the move") }
                        } else {
                            Button(shapes = ButtonDefaults.shapes(), onClick = { viewModel.copy() }) { Text("Try again") }
                        }
                        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { viewModel.stop() }) { Text("Stop and go back") }
                    }
                }

                MoveState.Done -> {
                    Text(
                        "Done. Every phone now uses the new place. The old copy is kept, unchanged, as a backup.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(shapes = ButtonDefaults.shapes(), onClick = onBack) { Text("Close") }
                }

                is MoveState.Failed -> {
                    AuthErrorLine(s.message)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)) {
                        Button(shapes = ButtonDefaults.shapes(), onClick = { viewModel.copy() }) { Text("Try again") }
                        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { viewModel.stop() }) { Text("Stop and go back") }
                    }
                }
            }
        }
    }
}
// #endregion
