/**
 * @file BackupViewModel.kt
 * @description Settings' backup passphrase and backup file work. It lives here rather than on the
 * screen so that turning the phone, or choosing where to save, never loses the passphrase in
 * between and leaves an empty file. Nothing here is ever written to saved state.
 */
package com.sc.biap.ui.settings

// #region Imports
import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sc.biap.data.DefaultDataRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
// #endregion

// #region State
enum class BackupSheet { CHANGE, RESET, SAVE_FILE, RESTORE_FILE }

data class BackupState(
    val sheet: BackupSheet? = null,
    val busy: Boolean = false,
    /** Why the open sheet's action failed; the sheet stays open to show it. */
    val error: String? = null,
    /** A result to say once the sheet is gone. */
    val message: String? = null
)
// #endregion

/**
 * Whether a file that could not be saved may be deleted: only one known to have been empty before.
 * Any other may be an older backup the owner chose to write over.
 */
internal fun mayRemove(sizeBefore: Long?): Boolean = sizeBefore == 0L

class BackupViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = DefaultDataRepository.getInstance(app)
    private val resolver = app.contentResolver
    private val _state = MutableStateFlow(BackupState())
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** Held only while the owner chooses where the file goes. */
    private var filePassphrase: CharArray? = null

    /** The file being restored, until its passphrase opens it. */
    private var fileContents: String? = null

    // #region Sheets
    fun open(sheet: BackupSheet) = _state.update { it.copy(sheet = sheet, error = null) }

    fun close() {
        fileContents = null
        _state.update { it.copy(sheet = null, error = null) }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun say(text: String) = _state.update { it.copy(message = text) }

    /** Runs [action] behind the open sheet: closed on success, or kept open with the reason. */
    private fun run(done: String? = null, action: suspend () -> String?) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val failure = action()
            if (failure == null) close()
            _state.update { it.copy(busy = false, error = failure, message = done.takeIf { failure == null }) }
        }
    }
    // #endregion

    // #region Passphrase
    fun change(current: CharArray, next: CharArray) = run("Backup passphrase changed") { repository.changeSyncPassphrase(current, next) }

    fun reset(next: CharArray) = run("New backup saved") { repository.resetSyncPassphrase(next) }
    // #endregion

    // #region Backup file

    /** Keeps the passphrase while the phone's file picker is open. */
    fun chooseFile(passphrase: CharArray) {
        filePassphrase = passphrase
        close()
    }

    /**
     * Fills the file the owner picked. That is a new empty file, or an older one they chose to
     * write over, so everything is ready before the first byte and only a new one is ever removed.
     */
    fun saveFile(uri: Uri?) {
        val passphrase = filePassphrase
        filePassphrase = null
        if (uri == null) {
            passphrase?.fill(' ')
            return
        }
        viewModelScope.launch {
            // Finished even if the screen is left, or half a file would stay behind.
            withContext(NonCancellable + Dispatchers.IO) {
                val sizeBefore = sizeOf(uri)
                val problem = if (passphrase == null) "Backup not saved. Try again." else write(uri, passphrase)
                passphrase?.fill(' ')
                say(
                    when {
                        problem == null -> "Backup file saved"
                        !mayRemove(sizeBefore) -> problem
                        runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false) -> problem
                        else -> "$problem Delete the empty file it left."
                    }
                )
            }
        }
    }

    /** Bytes in the file at [uri], or null when the place it is kept does not say. */
    private fun sizeOf(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { row ->
            if (row.moveToFirst() && !row.isNull(0)) row.getLong(0) else null
        }
    }.getOrNull()

    private suspend fun write(uri: Uri, passphrase: CharArray): String? = try {
        // Ready before the file is opened, because opening it empties it.
        val bytes = repository.exportBackupFile(passphrase)?.toByteArray()
        if (bytes == null) {
            "Backup not saved. Your designs are still opening, so try again in a moment."
        } else {
            resolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            null
        }
    } catch (e: Exception) {
        Log.w("Backup", "backup file not written", e)
        "Backup not saved. The file could not be written there."
    }

    fun readFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val contents = withContext(Dispatchers.IO) {
                runCatching { resolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()
            }
            if (contents == null) {
                say("Could not read that file")
            } else {
                fileContents = contents
                open(BackupSheet.RESTORE_FILE)
            }
        }
    }

    fun restoreFile(passphrase: CharArray) {
        val contents = fileContents ?: return
        run("Backup restored and merged") {
            repository.restoreBackupFile(contents, passphrase).also { passphrase.fill(' ') }
        }
    }
    // #endregion
}
