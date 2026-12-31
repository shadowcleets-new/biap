/**
 * @file SettingsScreen.kt
 * @description The app's own preferences, in the Expressive language.
 *
 * GROUPED TONAL CONTAINERS, NOT A LIST OF ROWS WITH DIVIDERS:
 *   Expressive builds lists out of grouped containers - the first item takes a large top
 *   radius, the last a large bottom one, and the middles stay tight. That shape run is what
 *   says "these belong together", so dividers are unnecessary and would only add noise.
 *
 * Every colour is a Material role. The palette comes from the wallpaper at runtime, so any
 * literal written here would be wrong on every phone but one.
 */
package com.sc.biap.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sc.biap.data.BackupFile
import com.sc.biap.data.DefaultDataRepository
import com.sc.biap.data.StockLevel
import com.sc.biap.reminders.WeeklyReminder
import com.sc.biap.security.AppLock
import com.sc.biap.security.AppLockPreference
import com.sc.biap.theme.AtelierShapes
import com.sc.biap.theme.AtelierSpacing
import com.sc.biap.theme.ThemeMode
import com.sc.biap.theme.ThemePreference
import com.sc.biap.ui.components.FormMaxWidth
import com.sc.biap.ui.components.ScreenScaffold
import com.sc.biap.ui.components.SectionHeader
import com.sc.biap.ui.components.orderAlertsAllowed
import com.sc.biap.ui.components.weeklyReminderAllowed
import com.sc.biap.util.dateTimeText
import kotlinx.coroutines.launch

private val InfoIconSize = 20.dp
private const val STOCK_ROWS = 5

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onArchived: () -> Unit = {},
    onBin: () -> Unit = {},
    onSizes: () -> Unit = {},
    onDuplicates: () -> Unit = {},
    onScannerCheck: () -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { DefaultDataRepository.getInstance(context) }
    val snackbars = remember { SnackbarHostState() }
    // Holds the backup sheets and passphrases, so neither is lost when the phone is turned.
    val backup = viewModel<BackupViewModel>()
    val backupState by backup.state.collectAsStateWithLifecycle()
    LaunchedEffect(backupState.message) {
        backupState.message?.let {
            snackbars.showSnackbar(it)
            backup.messageShown()
        }
    }
    BackupSheets(backup, backupState, repository::localDesignCount)

    val lockEnabled by AppLockPreference.enabled.collectAsState()
    // A device with no fingerprint and no PIN has nothing to authenticate against. The
    // switch is shown but disabled, with the reason stated - silently hiding it would look
    // like the feature does not exist.
    val canAuthenticate = remember { AppLock.canAuthenticate(context) }
    val themeMode by ThemePreference.mode.collectAsState()

    // Scrollable, because the content is already taller than a phone screen and grows every
    // time a setting is added. Without this the last option is simply unreachable - which is
    // exactly what happened to the Black theme.
    ScreenScaffold(maxContentWidth = FormMaxWidth, title = "Settings", onBack = onBack, modifier = modifier, snackbarHost = { SnackbarHost(snackbars) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = AtelierSpacing.Base)
        ) {
            // A shop has no Workshop tab, so what the business sets once lives here.
            if (com.sc.biap.ui.isShop() && com.sc.biap.ui.managesBusiness()) {
                SectionHeader("Your shop")
                ShopSettings(onSizes)
            }
            // A shop's Owner is its only one, so cannot leave.
            if (com.sc.biap.ui.isShop() && com.sc.biap.ui.LocalRole.current != com.sc.biap.data.AccessLevel.OWNER) {
                LeaveShop()
                Spacer(Modifier.height(AtelierSpacing.Large))
            }

            SectionHeader("Security")

            SettingsSwitchRow(
                icon = Icons.Default.Fingerprint,
                title = "Require unlock",
                supporting = when {
                    !canAuthenticate ->
                        "This phone has no screen lock. Add a PIN or fingerprint in the phone's settings to use this."

                    lockEnabled ->
                        "Your fingerprint or screen lock is needed to open BIAP"

                    else ->
                        "Anyone holding this phone can open " + if (com.sc.biap.ui.seesPrices()) "your costs and margins" else "your designs"
                },
                checked = lockEnabled && canAuthenticate,
                enabled = canAuthenticate,
                onCheckedChange = { AppLockPreference.set(context, it) },
                index = 0,
                count = 1
            )

            Spacer(Modifier.height(AtelierSpacing.Cozy))

            // Says what the lock does and does not protect. A security control that overstates
            // itself is worse than none, because it buys confidence it has not earned.
            InfoCard(
                icon = Icons.Default.Lock,
                text = "Your designs are always stored scrambled on this phone. This lock " +
                    "also stops someone holding it unlocked from opening BIAP."
            )

            SectionHeader("Online backup")

            val savedAt by repository.lastSyncAt.collectAsStateWithLifecycle()
            InfoCard(
                icon = if (savedAt == 0L) Icons.Default.CloudOff else Icons.Default.CloudDone,
                text = if (savedAt == 0L) {
                    "Nothing from this phone is saved online yet. Tap Sync now in the account menu on the home screen."
                } else {
                    "Last saved online: ${dateTimeText(context, savedAt)}"
                }
            )

            Spacer(Modifier.height(AtelierSpacing.Cozy))

            PassphraseRow(
                onChange = { backup.open(BackupSheet.CHANGE) },
                onReset = { backup.open(BackupSheet.RESET) }
            )

            SectionHeader("Backup file")

            // A copy kept outside Google Drive, wherever the owner chooses to save it.
            val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFile.MIME)) { uri ->
                AppLock.endTrustedFlow()
                backup.saveFile(uri)
            }
            val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                AppLock.endTrustedFlow()
                backup.readFile(uri)
            }

            val save = ActionSpec(Icons.Default.SaveAlt, "Save backup file", "A locked copy of your designs, kept wherever you choose", {
                backup.open(BackupSheet.SAVE_FILE)
            })
            // A shop cannot restore: a file can hold the manufacturer's catalogue.
            if (com.sc.biap.ui.isShop()) {
                ActionRow(save, 0, 1)
            } else {
                ActionPair(
                    first = save,
                    second = ActionSpec(Icons.Default.Restore, "Restore from file", "Merges a saved file into this phone", {
                        AppLock.beginTrustedFlow()
                        openFile.launch(arrayOf("*/*"))
                    })
                )
            }

            if (backupState.sheet == BackupSheet.SAVE_FILE) {
                BackupFilePassphraseDialog(
                    saving = true,
                    onDismiss = backup::close,
                    onConfirm = { passphrase ->
                        backup.chooseFile(passphrase)
                        AppLock.beginTrustedFlow()
                        createFile.launch(BackupFile.fileName())
                    }
                )
            }

            SectionHeader("Stock")

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                // Archived designs, with a way back. Opens the list; restoring happens there.
                val archivedCount = repository.biData.collectAsStateWithLifecycle().value.designs.count { it.isArchived }
                SegmentedListItem(
                    onClick = onArchived,
                    shapes = ListItemDefaults.segmentedShapes(0, STOCK_ROWS),
                    colors = settingColors(),
                    leadingContent = { Icon(Icons.Default.Archive, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    supportingContent = { Text(if (archivedCount == 0) "None" else "$archivedCount archived · see and restore them") }
                ) { Text("Archived designs", style = MaterialTheme.typography.titleMediumEmphasized) }

                val binnedCount = binItems(repository.biData.collectAsStateWithLifecycle().value).size
                SegmentedListItem(
                    onClick = onBin,
                    shapes = ListItemDefaults.segmentedShapes(1, STOCK_ROWS),
                    colors = settingColors(),
                    leadingContent = { Icon(Icons.Default.Delete, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    supportingContent = { Text(if (binnedCount == 0) "Empty" else "$binnedCount in the bin · see and restore them") }
                ) { Text("Bin", style = MaterialTheme.typography.titleMediumEmphasized) }

                SegmentedListItem(
                    onClick = onDuplicates,
                    shapes = ListItemDefaults.segmentedShapes(2, STOCK_ROWS),
                    colors = settingColors(),
                    leadingContent = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    supportingContent = { Text("Designs that may be saved twice") }
                ) { Text("Possible duplicates", style = MaterialTheme.typography.titleMediumEmphasized) }

                // What "running low" means everywhere: the banner, the size colours, the filter, the
                // widget and the Monday reminder.
                val lowAt = StockLevel.low
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(3, STOCK_ROWS),
                    colors = settingColors(),
                    leadingContent = { Icon(Icons.Default.Inventory2, contentDescription = null) },
                    supportingContent = { Text("$lowAt or fewer pieces in a size") },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Compact)) {
                            FilledTonalIconButton(
                                onClick = { StockLevel.set(context, lowAt - 1) },
                                enabled = lowAt > StockLevel.RANGE.first && com.sc.biap.ui.managesBusiness()
                            ) { Icon(Icons.Default.Remove, contentDescription = "Lower the running low level") }
                            Text(lowAt.toString(), style = MaterialTheme.typography.titleLarge)
                            FilledTonalIconButton(
                                onClick = { StockLevel.set(context, lowAt + 1) },
                                enabled = lowAt < StockLevel.RANGE.last && com.sc.biap.ui.managesBusiness()
                            ) { Icon(Icons.Default.Add, contentDescription = "Raise the running low level") }
                        }
                    }
                ) { Text("Running low at", style = MaterialTheme.typography.titleMediumEmphasized) }

                // In release builds too: photos never ask until this has set the thresholds on this phone.
                SegmentedListItem(
                    onClick = onScannerCheck,
                    shapes = ListItemDefaults.segmentedShapes(4, STOCK_ROWS),
                    colors = settingColors(),
                    leadingContent = { Icon(Icons.Default.PhotoCamera, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    supportingContent = { Text("Help BIAP tell your designs apart when you add a photo") }
                ) { Text("Scanner check", style = MaterialTheme.typography.titleMediumEmphasized) }
            }

            Spacer(Modifier.height(AtelierSpacing.Cozy))

            // Off by default: a home screen is seen by anyone near the phone, locked or not.
            var widgetNames by remember { mutableStateOf(com.sc.biap.reminders.WidgetSnapshots.showNames(context)) }
            val widgetScope = rememberCoroutineScope()
            SettingsSwitchRow(
                icon = Icons.Default.Widgets,
                title = "Show design names on widgets",
                supporting = if (widgetNames) {
                    "Anyone who sees your home screen can read which designs are low, even while BIAP is locked"
                } else {
                    "Widgets show counts only"
                },
                checked = widgetNames,
                enabled = true,
                onCheckedChange = { on ->
                    widgetNames = on
                    com.sc.biap.reminders.WidgetSnapshots.setShowNames(context, on)
                    widgetScope.launch { com.sc.biap.reminders.WidgetSnapshots.refresh(context.applicationContext) }
                },
                index = 0,
                count = 1
            )

            SectionHeader("Alerts and reminders")

            var weeklyOn by remember { mutableStateOf(WeeklyReminder.isOn(context)) }
            // Read again on every return: it is changed in Android's settings, not here.
            var alertsAllowed by remember { mutableStateOf(orderAlertsAllowed(context)) }
            var weeklyAllowed by remember { mutableStateOf(weeklyReminderAllowed(context)) }
            fun readAllowed() {
                alertsAllowed = orderAlertsAllowed(context)
                weeklyAllowed = weeklyReminderAllowed(context)
            }
            LifecycleResumeEffect(Unit) {
                readAllowed()
                onPauseOrDispose {}
            }
            val askNotifications = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { readAllowed() }
            // Only whoever is sent order alerts: those who decide a buyer's request, and a shop's people.
            val alertRows = if (com.sc.biap.ui.canShare() || com.sc.biap.ui.isShop()) 1 else 0
            val androidSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { AppLock.endTrustedFlow() }

            fun openAndroidSettings() {
                AppLock.beginTrustedFlow()
                runCatching {
                    androidSettings.launch(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }.onFailure { AppLock.endTrustedFlow() }
            }
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                if (alertRows == 1) {
                    AlertRow(
                        title = "Order alerts",
                        whenOn = "On. This phone tells you about order requests, even with BIAP closed.",
                        allowed = alertsAllowed,
                        index = 0,
                        count = alertRows + 1,
                        onOpen = ::openAndroidSettings
                    )
                }
                // Set to on here, but the phone would drop it: say so, and lead to the switch that matters.
                if (weeklyOn && !weeklyAllowed) {
                    AlertRow(
                        title = "Weekly stock check",
                        whenOn = "",
                        allowed = false,
                        index = alertRows,
                        count = alertRows + 1,
                        onOpen = ::openAndroidSettings
                    )
                } else {
                    SettingsSwitchRow(
                        icon = Icons.Default.NotificationsActive,
                        title = "Weekly stock check",
                        supporting = if (weeklyOn) {
                            "Mondays at 10 am, when designs are running low or out of stock"
                        } else {
                            "No weekly reminder"
                        },
                        checked = weeklyOn,
                        enabled = true,
                        onCheckedChange = { on ->
                            weeklyOn = on
                            WeeklyReminder.setOn(context, on)
                            if (on && Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        index = alertRows,
                        count = alertRows + 1
                    )
                }
            }

            SectionHeader("Appearance")

            ThemeSelector(
                selected = themeMode,
                onSelect = { ThemePreference.set(context, it) }
            )

            Spacer(Modifier.height(AtelierSpacing.Double))
        }
    }
}

/** Whether this phone lets one kind of alert through, and the way to Android's own switch for them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlertRow(title: String, whenOn: String, allowed: Boolean, index: Int, count: Int, onOpen: () -> Unit) {
    SegmentedListItem(
        onClick = onOpen,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = settingColors(),
        leadingContent = { Icon(if (allowed) Icons.Default.Notifications else Icons.Default.NotificationsOff, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        supportingContent = {
            Text(if (allowed) whenOn else "Off. Blocked in your phone's settings. Tap to allow it.")
        }
    ) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }
}

/** The sheet that is open, if any. Saving a file is asked beside its file picker. */
@Composable
private fun BackupSheets(backup: BackupViewModel, state: BackupState, designCount: () -> Int) {
    when (state.sheet) {
        BackupSheet.CHANGE -> ChangePassphraseDialog(onDismiss = backup::close, onConfirm = backup::change, error = state.error, busy = state.busy)

        BackupSheet.RESET -> ResetPassphraseDialog(
            designCount = designCount(),
            onDismiss = backup::close,
            onConfirm = backup::reset,
            error = state.error,
            busy = state.busy
        )

        BackupSheet.RESTORE_FILE -> BackupFilePassphraseDialog(
            saving = false,
            onDismiss = backup::close,
            onConfirm = backup::restoreFile,
            error = state.error,
            busy = state.busy
        )

        BackupSheet.SAVE_FILE, null -> Unit
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun settingColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)

/**
 * The four theme modes as a vertical group.
 *
 * A group of radio-style rows rather than a segmented control: each option carries a line
 * of explanation, and "switches to AMOLED black while battery saver is on" does not fit in
 * a segment.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeSelector(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val modes = ThemeMode.entries

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        modes.forEachIndexed { index, mode ->
            val isSelected = mode == selected
            val tick: (@Composable () -> Unit)? = if (isSelected) {
                // The selected state is already announced, so the tick is decoration.
                { Icon(Icons.Default.Check, contentDescription = null) }
            } else {
                null
            }
            SegmentedListItem(
                selected = isSelected,
                onClick = { onSelect(mode) },
                shapes = ListItemDefaults.segmentedShapes(index, modes.size),
                colors = settingColors(),
                trailingContent = tick,
                supportingContent = { Text(mode.description) }
            ) { Text(mode.label, style = MaterialTheme.typography.titleMediumEmphasized) }
        }
    }
}

/**
 * Passphrase management: change it, or start over having forgotten it.
 *
 * Both actions are offered together because the difference between them matters and is
 * easy to get wrong. Change keeps the existing backup readable; reset replaces it. Putting
 * them side by side, with reset in a quieter treatment, is what stops the destructive one
 * being tapped by reflex.
 */
@Composable
private fun PassphraseRow(onChange: () -> Unit, onReset: () -> Unit) {
    ActionPair(
        first = ActionSpec(Icons.Default.Key, "Change backup passphrase", "The secret words that open your backup. Your backup stays as it is.", onChange),
        second = ActionSpec(Icons.Default.LockReset, "Forgot backup passphrase", "Makes a new backup from this phone, with a new passphrase", onReset, muted = true)
    )
}

private data class ActionSpec(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val supporting: String,
    val onClick: () -> Unit,
    val muted: Boolean = false
)

/** Two related actions as one rounded group. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionPair(first: ActionSpec, second: ActionSpec) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        ActionRow(first, 0, 2)
        ActionRow(second, 1, 2)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActionRow(spec: ActionSpec, index: Int, count: Int) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (spec.muted) scheme.onSurfaceVariant else scheme.onSurface
    SegmentedListItem(
        onClick = spec.onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = settingColors(),
        leadingContent = { Icon(spec.icon, contentDescription = null, tint = tint) },
        supportingContent = { Text(spec.supporting) }
    ) { Text(spec.title, style = MaterialTheme.typography.titleMediumEmphasized, color = tint) }
}

@Composable
private fun InfoCard(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AtelierShapes.CornerLarge)
            .background(scheme.surfaceContainerHighest)
            .padding(AtelierSpacing.Base),
        horizontalArrangement = Arrangement.spacedBy(AtelierSpacing.Cozy)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(InfoIconSize)
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
    }
}

/**
 * One setting: an icon, a title, a plain-English consequence, and a switch.
 *
 * The whole row is the target, not just the switch. A 52dp switch is a small thing to hit
 * accurately, and there is nothing else the row could mean.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    supporting: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = settingColors(),
        modifier = Modifier.semantics { role = Role.Switch },
        leadingContent = { Icon(icon, contentDescription = null) },
        supportingContent = { Text(supporting) },
        trailingContent = {
            Switch(
                checked = checked,
                // The whole row toggles; the switch only shows the state.
                onCheckedChange = null,
                enabled = enabled,
                // Expressive switches carry an icon inside the thumb when on - the tick is the
                // state, not just the position, which is what makes it readable at a glance and
                // to anyone who cannot separate the two track colours.
                thumbContent = if (checked) {
                    {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize)
                        )
                    }
                } else {
                    null
                }
            )
        }
    ) { Text(title, style = MaterialTheme.typography.titleMediumEmphasized) }
}
