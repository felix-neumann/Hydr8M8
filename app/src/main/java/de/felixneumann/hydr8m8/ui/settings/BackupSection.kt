package de.felixneumann.hydr8m8.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.felixneumann.hydr8m8.R
import de.felixneumann.hydr8m8.ui.components.SectionCard
import de.felixneumann.hydr8m8.ui.components.SettingRow
import java.time.LocalDate

/** Export and import of all data as a file the user chooses (no permissions needed). */
@Composable
fun BackupSection(
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
) {
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let(onExport)
        }
    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImport) }
    SectionCard(title = stringResource(R.string.section_backup)) {
        SettingRow(
            stringResource(R.string.backup_export),
            "›",
            { exportLauncher.launch("Hydr8M8-backup-${LocalDate.now()}.json") },
            supporting = stringResource(R.string.backup_export_hint),
        )
        SettingRow(
            stringResource(R.string.backup_import),
            "›",
            { importLauncher.launch(arrayOf("*/*")) },
            supporting = stringResource(R.string.backup_import_hint),
        )
    }
}
